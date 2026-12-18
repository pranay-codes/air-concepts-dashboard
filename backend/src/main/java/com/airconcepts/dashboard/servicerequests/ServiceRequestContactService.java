package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.scheduling.ScheduleContactRepository;
import com.airconcepts.dashboard.scheduling.ScheduleContactService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.xero.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Xero contact find-or-create (SR-FR-27, SR-INT-05, DEF-095): automatic after a request is created and on demand. Every attempt
 * searches Xero first; the reservation is committed before the write; an unknown outcome is never repeated without a search.
 * Deliberately not transactional, so no database transaction is held open while Xero is called.
 */
@Service
public class ServiceRequestContactService {
  /** A newer unresolved attempt may still be running or not yet searchable in Xero. */
  static final Duration RETRY_AFTER = Duration.ofMinutes(10);
  private static final Pattern EMAIL = Pattern.compile("[^\\s<>,;]+@[^\\s<>,;]+\\.[^\\s<>,;]+");
  private static final Pattern PHONE = Pattern.compile("\\+?\\(?[0-9][0-9 ()-]{5,}[0-9]");

  private final ServiceRequestRepository repo;
  private final ServiceRequestOperationRepository operations;
  private final EntityService entities;
  private final XeroConnectionService connections;
  private final XeroContactClient contacts;
  private final XeroContactWriteClient writer;
  private final ScheduleContactRepository cache;
  private final TransactionTemplate tx;
  private final Clock clock;

  public ServiceRequestContactService(ServiceRequestRepository repo, ServiceRequestOperationRepository operations,
      EntityService entities, XeroConnectionService connections, XeroContactClient contacts, XeroContactWriteClient writer,
      ScheduleContactRepository cache, TransactionTemplate tx, Clock clock) {
    this.repo = repo;
    this.operations = operations;
    this.entities = entities;
    this.connections = connections;
    this.contacts = contacts;
    this.writer = writer;
    this.cache = cache;
    this.tx = tx;
    this.clock = clock;
  }

  public ServiceRequestContactResult create(CurrentUser user, UUID id, ServiceRequestContactCreate body) {
    var row = load(user, id);
    if (row.xeroContactId() != null) return result(ServiceRequestContactOutcome.LINKED_EXISTING, List.of(), row.xeroContactId());
    if (row.closed()) throw conflict("SERVICE_REQUEST_CLOSED", "This request is closed. Reopen it before making changes.");
    if (row.version() != body.version()) throw conflict("SERVICE_REQUEST_CHANGED", "This request changed. Reload it before continuing.");
    String name = row.customerName().strip();
    if (name.length() < 2 || name.length() > 255)
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "SERVICE_REQUEST_INVALID", "A Xero contact name needs 2 to 255 characters.");
    return findOrCreate(user, row, access(user, row), name, body.confirmNew(), false, null);
  }

  /**
   * DEF-095: runs once after a request is created. An exact-name contact whose email and phones agree is linked; one whose
   * details differ, or several, are left for the user to choose (Xero names are unique); otherwise the contact is created.
   * The request already exists, so a Xero problem never fails the caller: it comes back as UNAVAILABLE.
   */
  public ServiceRequestContactResult resolveOnCreate(CurrentUser user, UUID id, String billingAddress) {
    var row = load(user, id);
    if (row.xeroContactId() != null) return result(ServiceRequestContactOutcome.LINKED_EXISTING, List.of(), row.xeroContactId());
    String name = row.customerName().strip();
    if (row.closed() || name.length() < 2 || name.length() > 255) return result(ServiceRequestContactOutcome.UNAVAILABLE, List.of(), null);
    try {
      return findOrCreate(user, row, access(user, row), name, true, true, bounded(billingAddress, 2000));
    } catch (RuntimeException unavailable) {
      return result(ServiceRequestContactOutcome.UNAVAILABLE, List.of(), null);
    }
  }

  private ServiceRequestRepository.Row load(CurrentUser user, UUID id) {
    ServiceRequestPolicy.view(user);
    var row = repo.find(id).orElseThrow(() -> new ApiFailure(HttpStatus.NOT_FOUND, "RECORD_UNAVAILABLE", "Service request unavailable."));
    entities.get(user, row.entityId());
    ServiceRequestPolicy.manage(user);
    return row;
  }

  private TenantAccess access(CurrentUser user, ServiceRequestRepository.Row row) {
    var access = connections.authorisedAccess(user, row.entityId());
    if (!access.entityId().equals(row.entityId()))
      throw conflict("XERO_CONNECTION_CHANGED", "The Xero connection changed. Try again.");
    XeroScopes.require(access.grantedScopes(), XeroScopes.CONTACTS_READ);
    XeroScopes.require(access.grantedScopes(), XeroScopes.CONTACTS_WRITE);
    return access;
  }

  private ServiceRequestContactResult findOrCreate(CurrentUser user, ServiceRequestRepository.Row row, TenantAccess access,
      String name, boolean confirmNew, boolean automatic, String billing) {
    UUID id = row.id();
    var active = operations.active(id);
    var matches = contacts.search(access, name.substring(0, Math.min(name.length(), 100)));
    var exact = matches.stream().filter(c -> c.name().strip().equalsIgnoreCase(name)).toList();
    if (!exact.isEmpty()) {
      if (active.isEmpty()) {
        if (automatic && exact.size() == 1 && sameDetails(contacts.detail(access, exact.getFirst().id()), newContact(name, row, billing))) {
          link(user, row, access, exact.getFirst().id(), name);
          return result(ServiceRequestContactOutcome.LINKED_EXISTING, List.of(), exact.getFirst().id());
        }
        return result(ServiceRequestContactOutcome.MATCHES_FOUND, exact, null);
      }
      // The earlier unconfirmed attempt did create it.
      var found = exact.getFirst().id();
      tx.executeWithoutResult(s -> operations.succeed(active.get().id(), found, clock.instant()));
      link(user, row, access, found, name);
      return result(ServiceRequestContactOutcome.LINKED_EXISTING, List.of(), found);
    }
    if (active.isPresent() && active.get().requestedAt().isAfter(clock.instant().minus(RETRY_AFTER)))
      throw conflict("XERO_CONTACT_UNCONFIRMED",
          "The last attempt was not confirmed by Xero. Wait ten minutes, then try again; Xero is searched first.");
    if (!matches.isEmpty() && !confirmNew) return result(ServiceRequestContactOutcome.MATCHES_FOUND, matches, null);

    UUID operation = UUID.randomUUID();
    try {
      tx.executeWithoutResult(s -> {
        // DEF-010: deleting takes the same lock, so the request cannot vanish between this check and the reservation.
        repo.lockScheduling();
        if (repo.find(id).isEmpty())
          throw new ApiFailure(HttpStatus.NOT_FOUND, "RECORD_UNAVAILABLE", "Service request unavailable.");
        active.ifPresent(earlier -> operations.fail(earlier.id(), "NOT_FOUND_IN_XERO", null, clock.instant()));
        int attempt = Math.max(operations.attempts(id), active.map(ServiceRequestOperationRepository.Operation::attempt).orElse(0)) + 1;
        if (attempt > 20) throw conflict("XERO_CONTACT_ATTEMPT_LIMIT", "Too many attempts. Create the contact in Xero, then link it.");
        operations.reserve(operation, row.entityId(), id, access.tenantId(), fingerprint(name), attempt,
            ServiceRequestService.actor(user), clock.instant());
      });
    } catch (DuplicateKeyException concurrent) {
      throw conflict("XERO_CONTACT_IN_PROGRESS", "A contact with this name is already being created. Reload in a moment.");
    }

    UUID contact;
    try {
      contact = writer.create(access, newContact(name, row, billing), operation);
    } catch (XeroContactWriteClient.Rejected refused) {
      tx.executeWithoutResult(s -> operations.fail(operation, "XERO_REJECTED", 400, clock.instant()));
      throw conflict("XERO_CONTACT_REJECTED",
          "Xero refused to create this contact. Check whether a contact with this name already exists in Xero.");
    } catch (RuntimeException unconfirmed) {
      String code = unconfirmed instanceof ApiFailure f ? f.code() : "XERO_OUTCOME_UNKNOWN";
      Integer upstream = unconfirmed instanceof ProviderFailure p && p.upstreamStatus() >= 100 ? p.upstreamStatus() : null;
      tx.executeWithoutResult(s -> operations.unknown(operation, code, upstream));
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "XERO_CONTACT_UNKNOWN",
          "Xero did not confirm whether the contact was created. Try again in ten minutes; Xero is searched first.");
    }
    // Recorded on its own first, so the new ID is kept even if linking fails.
    tx.executeWithoutResult(s -> operations.succeed(operation, contact, clock.instant()));
    link(user, row, access, contact, name);
    return result(ServiceRequestContactOutcome.CREATED, List.of(), contact);
  }

  private void link(CurrentUser user, ServiceRequestRepository.Row row, TenantAccess access, UUID contact, String name) {
    tx.executeWithoutResult(s -> {
      cache.remember(user, access, new ScheduleContactService.Details(contact, row.entityId(), name, row.contactDetails(), "", "",
          clock.instant()));
      repo.linkContact(row.id(), contact, access.tenantId());
      repo.event(row.entityId(), row.id(), ServiceRequestService.actor(user), "XERO_CONTACT_LINKED", Map.of(),
          Map.of("contactId", contact.toString()));
    });
  }

  private static ServiceRequestContactResult result(ServiceRequestContactOutcome outcome, List<XeroContactClient.Contact> matches,
      UUID contact) {
    return new ServiceRequestContactResult(outcome,
        matches.stream().map(c -> new ServiceRequestContactMatch(c.id(), c.name())).toList(), contact);
  }

  /** Older requests hold one block of text, so their email and phone are picked out of it. */
  private static XeroContactWriteClient.NewContact newContact(String name, ServiceRequestRepository.Row row, String billing) {
    var fields = row.contactFields();
    String address = bounded(row.siteAddress(), 2000);
    if (fields.empty())
      return new XeroContactWriteClient.NewContact(name, email(row.contactDetails()), phone(row.contactDetails()), null, null, address, billing);
    return new XeroContactWriteClient.NewContact(name, present(fields.email()), present(fields.phone()), present(fields.mobile()),
        present(fields.name()), address, billing);
  }

  /** Every email or phone the user entered must already be on the Xero contact; nothing entered means the name decides. */
  static boolean sameDetails(XeroContactClient.Contact existing, XeroContactWriteClient.NewContact entered) {
    if (entered.email() != null) {
      var emails = new ArrayList<String>();
      if (existing.email() != null) emails.add(existing.email());
      if (existing.persons() != null) existing.persons().forEach(p -> { if (p != null && p.email() != null) emails.add(p.email()); });
      if (emails.stream().noneMatch(e -> e.strip().equalsIgnoreCase(entered.email().strip()))) return false;
    }
    var numbers = new ArrayList<String>();
    if (existing.phones() != null) existing.phones().forEach(p -> {
      if (p == null) return;
      String digits = digits(p.countryCode()) + digits(p.areaCode()) + digits(p.number());
      if (!digits.isEmpty()) numbers.add(digits);
    });
    for (String phone : new String[] {entered.phone(), entered.mobile()}) {
      if (phone == null) continue;
      String wanted = digits(phone);
      if (wanted.isEmpty()) continue;
      String local = wanted.replaceFirst("^0+", "");
      if (numbers.stream().noneMatch(n -> n.endsWith(local) || (n.length() >= 6 && local.endsWith(n)))) return false;
    }
    return true;
  }

  private static String digits(String value) { return value == null ? "" : value.replaceAll("[^0-9]", ""); }

  private static String present(String value) { return value == null || value.isBlank() ? null : value.strip(); }

  private static String bounded(String value, int max) { return value == null || value.isBlank() ? null : value.strip().substring(0, Math.min(value.strip().length(), max)); }

  static String email(String details) {
    var found = EMAIL.matcher(details);
    return found.find() && found.group().length() <= 255 ? found.group() : null;
  }

  static String phone(String details) {
    for (var line : details.split("\\R")) {
      if (line.contains("@")) continue;
      var found = PHONE.matcher(line);
      if (found.find() && found.group().length() <= 50) return found.group().strip();
    }
    return null;
  }

  private static String fingerprint(String name) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(name.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static ApiFailure conflict(String code, String detail) { return new ApiFailure(HttpStatus.CONFLICT, code, detail); }
}
