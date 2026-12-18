package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.sync.QuoteMirrorService;
import com.airconcepts.dashboard.xero.*;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * DEF-096: creates a draft Xero quote from a service request, with or without an appointment. The reservation is committed
 * before the write, the write is made at most once, and an unknown outcome needs a person to check Xero before another.
 * Deliberately not transactional, so no database transaction is held open while Xero is called.
 */
@Service
public class ServiceRequestQuoteService {
  private static final Logger log = LoggerFactory.getLogger(ServiceRequestQuoteService.class);
  private static final int MAX_EXPIRY_DAYS = 365;

  private final ServiceRequestRepository requests;
  private final ServiceRequestQuoteRepository operations;
  private final DraftQuoteOperationRepository finance;
  private final EntityService entities;
  private final ModulePermissionService permissions;
  private final XeroConnectionService connections;
  private final XeroDraftQuoteClient writer;
  private final XeroQuoteClient quotes;
  private final QuoteMirrorService mirror;
  private final ServiceRequestRefresher refresher;
  private final TransactionTemplate tx;
  private final Clock clock;
  /** The rate of dashboard.xero.quote-sales-tax-type, for the on-screen estimate only; Xero calculates the real tax. */
  @org.springframework.beans.factory.annotation.Value("${dashboard.xero.quote-sales-tax-rate:15}")
  private java.math.BigDecimal salesTaxRate = java.math.BigDecimal.valueOf(15);
  @org.springframework.beans.factory.annotation.Autowired
  private com.airconcepts.dashboard.scheduling.QuotePreparationRepository preparations;

  public ServiceRequestQuoteService(ServiceRequestRepository requests, ServiceRequestQuoteRepository operations,
      DraftQuoteOperationRepository finance, EntityService entities, ModulePermissionService permissions,
      XeroConnectionService connections, XeroDraftQuoteClient writer, XeroQuoteClient quotes, QuoteMirrorService mirror,
      ServiceRequestRefresher refresher, TransactionTemplate tx, Clock clock) {
    this.requests = requests;
    this.operations = operations;
    this.finance = finance;
    this.entities = entities;
    this.permissions = permissions;
    this.connections = connections;
    this.writer = writer;
    this.quotes = quotes;
    this.mirror = mirror;
    this.refresher = refresher;
    this.tx = tx;
    this.clock = clock;
  }

  /** What the request page offers. The caller has already checked that the person may read quotes. */
  public ServiceRequestDraftQuote state(CurrentUser user, UUID id) {
    var row = require(user, id);
    var progress = ServiceRequestDraftQuoteProgress.NONE;
    String code = null;
    boolean live = operations.hasLiveQuote(row.entityId(), id);
    if (!live) {
      var attempts = operations.attempts(row.entityId(), id);
      var unconfirmed = attempts.stream().filter(ServiceRequestQuoteService::unconfirmed).findFirst();
      if (attempts.stream().anyMatch(ServiceRequestQuoteService::inFlight)) {
        progress = ServiceRequestDraftQuoteProgress.IN_PROGRESS;
      } else if (unconfirmed.isPresent()) {
        progress = ServiceRequestDraftQuoteProgress.UNCONFIRMED;
        code = unconfirmed.get().errorCode();
      } else if (!attempts.isEmpty() && "FAILED".equals(attempts.getFirst().status())
          && !String.valueOf(attempts.getFirst().errorCode()).startsWith("MANUAL_")) {
        progress = ServiceRequestDraftQuoteProgress.FAILED;
        code = attempts.getFirst().errorCode();
      }
    }
    String blocked = null;
    if (row.xeroContactId() == null) blocked = "Link a Xero contact to this request before creating a quote.";
    else if (!operations.connectedTenant(row.entityId()).map(t -> t.equals(row.contactTenantId())).orElse(false))
      blocked = "The linked contact is not from the connected Xero organisation. Link a current contact.";
    else if (!operations.enabled(row.entityId())) blocked = "Quotes are not set up for this organisation.";
    boolean offered = permissions.effective(user, "quotes").allowsWrite() && !row.closed() && !live
        && progress != ServiceRequestDraftQuoteProgress.IN_PROGRESS;
    return new ServiceRequestDraftQuote(offered, blocked, progress, code,
        progress == ServiceRequestDraftQuoteProgress.UNCONFIRMED,
        today().plusDays(requests.quoteExpiryDays(row.entityId())), salesTaxRate,
        operations.visitTemplate(row.entityId(), id).orElse(null), jobReadiness(row));
  }

  /** DEF-097: what the automatic vWork job will need from the request itself. A phone may still come from the Xero contact. */
  private static List<String> jobReadiness(ServiceRequestRepository.Row row) {
    var missing = new ArrayList<String>();
    if (!com.airconcepts.dashboard.vwork.SiteAddress.valid(row.siteAddress())) missing.add("SITE_ADDRESS");
    var fields = row.contactFields();
    if (fields == null || (blank(fields.phone()) && blank(fields.mobile()))) missing.add("PHONE");
    return missing;
  }

  private static boolean blank(String value) { return value == null || value.isBlank(); }

  public void create(CurrentUser user, UUID id, ServiceRequestDraftQuoteCreate body) {
    permissions.require(user, "quotes", true);
    var row = require(user, id);
    var earlier = operations.find(body.operationId());
    if (earlier.isPresent()) {
      replay(earlier.get(), id);
      return;
    }
    if (row.closed()) throw conflict("SERVICE_REQUEST_CLOSED", "This request is closed. Reopen it before making changes.");
    if (row.version() != body.version()) throw changed();
    var today = today();
    if (body.expiryDate().isBefore(today) || body.expiryDate().isAfter(today.plusDays(MAX_EXPIRY_DAYS)))
      throw invalid("Choose an expiry date from today to one year ahead.");
    var lines = body.lines().stream()
        .map(l -> new XeroDraftQuoteClient.Line(l.description().strip(), l.quantity(), l.unitAmount())).toList();
    if (row.xeroContactId() == null)
      throw conflict("QUOTE_CONTACT_REQUIRED", "Link a Xero contact to this request before creating a quote.");
    if (!operations.enabled(row.entityId()))
      throw conflict("QUOTE_NOT_ENABLED", "Quotes are not set up for this organisation.");

    var access = connections.authorisedAccess(user, row.entityId());
    if (!access.entityId().equals(row.entityId()) || !access.tenantId().equals(row.contactTenantId()))
      throw conflict("XERO_CONNECTION_CHANGED",
          "The linked contact is not from the connected Xero organisation. Link a current contact.");
    XeroScopes.require(access.grantedScopes(), XeroScopes.INVOICES_WRITE);

    var operation = new ServiceRequestQuoteRepository.Operation(body.operationId(), row.entityId(), id,
        ServiceRequestService.actor(user), "PENDING", access.tenantId(), row.xeroContactId(), row.reference(), null);
    var visits = body.preparationEntryIds() == null ? List.<UUID>of() : body.preparationEntryIds().stream().distinct().toList();
    if (!visits.isEmpty() && !preparations.forRequest(row.entityId(), id).stream().map(p -> p.entryId()).toList().containsAll(visits))
      throw invalid("Reload the request; a visit's quote details are no longer available.");
    String template = body.vworkTemplateRef() == null || body.vworkTemplateRef().isBlank() ? null : body.vworkTemplateRef().strip();
    if (template != null && !template.matches("[0-9]{1,32}")) throw invalid("Choose an available vWork job template.");
    reserve(operation, body, visits, template);

    UUID quote = write(access, operation, body.expiryDate(), lines);
    // Recorded on its own first, so the new ID is kept even if linking fails.
    try {
      tx.executeWithoutResult(s -> operations.confirmed(operation.operationId(), quote));
    } catch (RuntimeException saveFailure) {
      log.error("Confirmed Xero quote {} could not be recorded for operation {}", quote, operation.operationId());
      return;
    }
    link(new ServiceRequestQuoteRepository.Operation(operation.operationId(), operation.entityId(), id,
        operation.actorId(), "CONFIRMED", operation.tenantId(), operation.contactId(), operation.reference(), quote));
  }

  @Scheduled(fixedDelay = 15000, initialDelay = 25000)
  public void recover() {
    XeroCallBudget.inBackground(() -> {
      tx.executeWithoutResult(s -> operations.stalePending());
      operations.awaitingLink().forEach(this::link);
    });
  }

  private void reserve(ServiceRequestQuoteRepository.Operation operation, ServiceRequestDraftQuoteCreate body,
      List<UUID> visits, String template) {
    try {
      tx.executeWithoutResult(s -> {
        // The automatic path claims its work under the same lock, so only one of the two can write.
        requests.lockScheduling();
        var current = requests.find(operation.requestId()).orElseThrow(ServiceRequestQuoteService::unavailable);
        if (current.closed() || current.version() != body.version()) throw changed();
        if (operations.hasLiveQuote(operation.entityId(), operation.requestId()))
          throw conflict("SERVICE_REQUEST_HAS_QUOTE", "This request already has a quote. Reload to see it.");
        var attempts = operations.attempts(operation.entityId(), operation.requestId());
        if (attempts.stream().anyMatch(ServiceRequestQuoteService::inFlight)) throw inProgress();
        if (attempts.stream().anyMatch(ServiceRequestQuoteService::unconfirmed)) {
          if (!body.confirmNoQuoteInXero())
            throw conflict("XERO_QUOTE_UNCONFIRMED",
                "An earlier attempt may have created a quote. Check Xero, then confirm that no quote exists.");
          operations.supersedeUnconfirmed(operation.entityId(), operation.requestId());
        }
        operations.cancelQueuedAutomatic(operation.entityId(), operation.requestId());
        operations.reserve(operation);
        if (template != null) operations.vworkTemplate(operation.operationId(), template);
        if (!visits.isEmpty()) operations.preparationVisits(operation.operationId(), visits);
      });
    } catch (DuplicateKeyException concurrent) {
      throw inProgress();
    }
  }

  private UUID write(TenantAccess access, ServiceRequestQuoteRepository.Operation operation, LocalDate expiry,
      List<XeroDraftQuoteClient.Line> lines) {
    try {
      return writer.create(access, operation.contactId(), operation.reference(), operation.operationId(), expiry, lines);
    } catch (XeroDraftQuoteClient.Rejected rejected) {
      throw rejected(operation);
    } catch (ProviderFailure failure) {
      switch (failure.upstreamStatus()) {
        case 400 -> throw rejected(operation);
        case 401, 403 -> throw refused(operation, "XERO_ACCESS_REJECTED", HttpStatus.CONFLICT,
            "Xero refused access. Ask a Director to reconnect Xero.");
        case 429 -> throw refused(operation, "XERO_RATE_LIMITED", HttpStatus.TOO_MANY_REQUESTS,
            "Xero is busy. Try again in a few minutes.");
        default -> throw unknown(operation);
      }
    } catch (RuntimeException uncertain) {
      // A lost or malformed response can still mean Xero created the quote. Never repeat the write here.
      throw unknown(operation);
    }
  }

  private ApiFailure rejected(ServiceRequestQuoteRepository.Operation op) {
    return refused(op, "XERO_QUOTE_REJECTED", HttpStatus.CONFLICT, "Xero rejected the quote. Check the lines, then try again.");
  }

  private ApiFailure refused(ServiceRequestQuoteRepository.Operation op, String code, HttpStatus status, String detail) {
    tx.executeWithoutResult(s -> operations.fail(op.operationId(), code, false));
    return new ApiFailure(status, code, detail);
  }

  private ApiFailure unknown(ServiceRequestQuoteRepository.Operation op) {
    tx.executeWithoutResult(s -> operations.fail(op.operationId(), "XERO_OUTCOME_UNKNOWN", true));
    return new ApiFailure(HttpStatus.BAD_GATEWAY, "XERO_QUOTE_UNKNOWN",
        "Xero did not confirm whether the quote was created. Check Xero before trying again.");
  }

  /** Mirrors the confirmed quote and joins it to its request. Only ever reads Xero, so it is safe to repeat. */
  private void link(ServiceRequestQuoteRepository.Operation op) {
    try {
      var access = connections.systemAccess(op.entityId());
      if (!access.tenantId().equals(op.tenantId())) {
        tx.executeWithoutResult(s -> operations.needsReview(op.operationId()));
        return;
      }
      var quote = quotes.detail(access, op.externalId());
      if (!Objects.equals(quote.contactId(), op.contactId()) || !Objects.equals(quote.reference(), op.reference())
          || quote.status() == XeroQuoteClient.Status.DELETED) {
        tx.executeWithoutResult(s -> operations.needsReview(op.operationId()));
        return;
      }
      mirror.apply(new QuoteMirrorService.Mapping(access.entityId(), access.tenantId(), access.grantId()), quote,
          QuoteMirrorService.InvoiceMatch.UNCHECKED);
      tx.executeWithoutResult(s -> attach(op));
    } catch (RuntimeException transientFailure) {
      if (transientFailure instanceof ApiFailure failure && "XERO_DAILY_BUDGET_RESERVED".equals(failure.code()))
        tx.executeWithoutResult(s -> operations.linkBudgetPause(op.operationId()));
      else tx.executeWithoutResult(s -> operations.linkRetry(op.operationId()));
    }
  }

  private void attach(ServiceRequestQuoteRepository.Operation op) {
    requests.lockScheduling();
    var item = operations.linkableItem(op);
    var row = requests.find(op.requestId()).filter(r -> !r.closed() && r.entityId().equals(op.entityId()));
    if (item.isEmpty() || row.isEmpty()) {
      operations.needsReview(op.operationId());
      return;
    }
    requests.setLink(ServiceRequestRecordType.QUOTE, op.entityId(), item.get(), op.requestId());
    // QP-05: visits whose lines are on the quote are identified. Otherwise link only when exactly one is waiting.
    var visits = operations.preparationVisits(op.operationId());
    if (visits.isEmpty()) requests.matchOnlyAwaitingVisit(op.entityId(), op.requestId(), item.get(), op.actorId());
    else requests.matchAwaitingVisits(op.entityId(), op.requestId(), item.get(), op.actorId(), visits);
    requests.bump(op.requestId(), row.get().version());
    requests.event(op.entityId(), op.requestId(), op.actorId(), "LINKED", Map.of(),
        Map.of("type", "QUOTE", "recordId", item.get().toString()));
    finance.assignFinance(op.entityId(), item.get());
    operations.linked(op.operationId());
    refresher.refresh(List.of(op.requestId()));
  }

  /** A repeated submit reports what the first one did and never writes again. */
  private void replay(ServiceRequestQuoteRepository.Operation op, UUID request) {
    if (!op.requestId().equals(request)) throw conflict("IDEMPOTENCY_KEY_REUSED", "Reload the request and try again.");
    switch (op.status()) {
      case "CONFIRMED", "LINKED", "RESOLVED" -> { }
      case "PENDING" -> throw inProgress();
      case "UNKNOWN" -> throw conflict("XERO_QUOTE_UNCONFIRMED", "Check Xero before trying again.");
      default -> throw conflict("XERO_QUOTE_ATTEMPT_FAILED", "That attempt failed. Close the form and try again.");
    }
  }

  private ServiceRequestRepository.Row require(CurrentUser user, UUID id) {
    ServiceRequestPolicy.view(user);
    var row = requests.find(id).orElseThrow(ServiceRequestQuoteService::unavailable);
    entities.get(user, row.entityId());
    return row;
  }

  private static boolean inFlight(ServiceRequestQuoteRepository.Attempt a) {
    return "PENDING".equals(a.status()) || ("CONFIRMED".equals(a.status())
        && (a.errorCode() == null || a.errorCode().equals("QUOTE_LINK_RETRY") || a.errorCode().equals("QUOTE_LINK_BUDGET_PAUSED")));
  }

  private static boolean unconfirmed(ServiceRequestQuoteRepository.Attempt a) {
    return "UNKNOWN".equals(a.status())
        || ("CONFIRMED".equals(a.status()) && "QUOTE_LINK_REVIEW_REQUIRED".equals(a.errorCode()));
  }

  private LocalDate today() { return BusinessTime.today(clock); }

  private static ApiFailure unavailable() {
    return new ApiFailure(HttpStatus.NOT_FOUND, "RECORD_UNAVAILABLE", "Service request unavailable.");
  }

  private static ApiFailure changed() { return conflict("SERVICE_REQUEST_CHANGED", "This request changed. Reload it before continuing."); }

  private static ApiFailure inProgress() {
    return conflict("DRAFT_QUOTE_IN_PROGRESS", "A quote is already being created for this request. Reload in a moment.");
  }

  private static ApiFailure invalid(String detail) { return new ApiFailure(HttpStatus.BAD_REQUEST, "SERVICE_REQUEST_INVALID", detail); }

  private static ApiFailure conflict(String code, String detail) { return new ApiFailure(HttpStatus.CONFLICT, code, detail); }
}
