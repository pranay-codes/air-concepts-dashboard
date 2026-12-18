package com.airconcepts.dashboard.workitems;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.scheduling.QuotePreparationRepository;
import com.airconcepts.dashboard.scheduling.ScheduleViews.QuotePreparation;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.QuoteDocumentViews.*;
import com.airconcepts.dashboard.workitems.sync.QuoteMirrorService;
import com.airconcepts.dashboard.xero.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * QV-03 and QV-04: a quote read from Xero, and the edit of a Draft quote written back to it. Xero is the source of truth;
 * no line is stored here. Deliberately not transactional, so no database transaction is held open while Xero is called.
 */
@Service
public class QuoteDocumentService {
  private static final Logger log = LoggerFactory.getLogger(QuoteDocumentService.class);
  private static final int MAX_LINES = 50;
  private static final int MAX_DESCRIPTION = 4000;

  private final QuoteDocumentRepository records;
  private final QuotePreparationRepository preparations;
  private final EntityService entities;
  private final ModulePermissionService permissions;
  private final XeroConnectionService connections;
  private final XeroQuoteClient quotes;
  private final XeroQuoteUpdateClient writer;
  private final XeroContactClient contacts;
  private final QuoteMirrorService mirror;

  public QuoteDocumentService(QuoteDocumentRepository records, QuotePreparationRepository preparations,
      EntityService entities, ModulePermissionService permissions, XeroConnectionService connections,
      XeroQuoteClient quotes, XeroQuoteUpdateClient writer, XeroContactClient contacts, QuoteMirrorService mirror) {
    this.records = records;
    this.preparations = preparations;
    this.entities = entities;
    this.permissions = permissions;
    this.connections = connections;
    this.quotes = quotes;
    this.writer = writer;
    this.contacts = contacts;
    this.mirror = mirror;
  }

  public QuoteDocument get(CurrentUser user, UUID entity, UUID id) {
    permissions.require(user, "quotes", false);
    var item = require(user, entity, id);
    var access = access(user, item);
    return view(user, item, access, quotes.document(access, item.xeroQuoteId()));
  }

  public QuoteDocument save(CurrentUser user, UUID entity, UUID id, QuoteDocumentSave body) {
    permissions.require(user, "quotes", true);
    var item = require(user, entity, id);
    var access = access(user, item);
    XeroScopes.require(access.grantedScopes(), XeroScopes.INVOICES_WRITE);
    if (records.unresolvedOperation(entity, id))
      throw conflict("WORK_ITEM_CHANGED", "Another action on this quote is unresolved. Resolve it before editing.");
    var current = quotes.document(access, item.xeroQuoteId());
    var blocked = blocked(item, current);
    if (blocked != null) throw conflict("QUOTE_NOT_EDITABLE", blocked);
    if (!revision(current).equals(body.revision())) throw changed();
    if (current.quote().date() != null && body.expiryDate().isBefore(current.quote().date()))
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "QUOTE_INVALID", "The expiry date cannot be before the quote date.");

    var lines = merge(current, body.lines());
    try {
      writer.update(access, current, body.expiryDate(), lines, body.operationId());
    } catch (XeroQuoteUpdateClient.Rejected rejected) {
      throw conflict("XERO_QUOTE_REJECTED", "Xero rejected the changes. Check the lines, then save again.");
    } catch (ProviderFailure failure) {
      switch (failure.upstreamStatus()) {
        case 401, 403 -> throw conflict("XERO_ACCESS_REJECTED", "Xero refused access. Ask a Director to reconnect Xero.");
        case 429 -> throw new ApiFailure(HttpStatus.TOO_MANY_REQUESTS, "XERO_RATE_LIMITED",
            "Xero is busy. Try again in a few minutes.");
        default -> throw unknown();
      }
    } catch (ApiFailure refused) {
      // Raised before the request was sent, such as a reserved call budget.
      throw refused;
    } catch (RuntimeException uncertain) {
      throw unknown();
    }
    records.edited(item, UUID.fromString(user.subject()));

    var updated = quotes.document(access, item.xeroQuoteId());
    try {
      mirror.apply(new QuoteMirrorService.Mapping(access.entityId(), access.tenantId(), access.grantId()),
          updated.quote(), QuoteMirrorService.InvoiceMatch.UNCHECKED);
    } catch (RuntimeException deferred) {
      // Xero already holds the change; the next sync brings the list up to date.
      log.warn("Quote {} was updated in Xero but its list entry was not refreshed", item.id());
    }
    return view(user, item, access, updated);
  }

  /** Kept lines retain their accounting fields; a line ID that is not on this quote is refused. */
  private static List<XeroQuoteClient.DocumentLine> merge(XeroQuoteClient.Document current, List<LineSave> lines) {
    Map<UUID, XeroQuoteClient.DocumentLine> existing = current.lines().stream().filter(l -> l.lineItemId() != null)
        .collect(Collectors.toMap(XeroQuoteClient.DocumentLine::lineItemId, l -> l));
    Set<UUID> used = new HashSet<>();
    return lines.stream().map(line -> {
      XeroQuoteClient.DocumentLine old = null;
      if (line.lineItemId() != null) {
        old = existing.get(line.lineItemId());
        if (old == null || !used.add(line.lineItemId())) throw changed();
      }
      return new XeroQuoteClient.DocumentLine(line.lineItemId(), line.description().strip(), line.quantity(),
          line.unitAmount(), null, old == null ? null : old.taxType(), old == null ? null : old.accountCode(),
          old == null ? null : old.itemCode(), null, null, old == null ? null : old.tracking());
    }).toList();
  }

  /** Null when the dashboard can edit the quote; otherwise why not. */
  private static String blocked(QuoteDocumentRepository.Item item, XeroQuoteClient.Document document) {
    if (document.quote().status() != XeroQuoteClient.Status.DRAFT) return "Only draft quotes can be edited here.";
    if (item.archived()) return "Restore the quote before editing it.";
    if (document.lines().size() > MAX_LINES) return "This quote has more than 50 lines. Edit it in Xero.";
    for (var line : document.lines()) {
      if (nonZero(line.discountRate()) || nonZero(line.discountAmount()))
        return "This quote has discounts. Edit it in Xero.";
      if (line.description() != null && line.description().length() > MAX_DESCRIPTION)
        return "A description is over 4,000 characters. Edit this quote in Xero.";
      if ((line.unitAmount() == null && nonZero(line.lineAmount())) || decimals(line.quantity()) > 4
          || decimals(line.unitAmount()) > 2)
        return "This quote has amounts the dashboard cannot keep exactly. Edit it in Xero.";
    }
    return null;
  }

  private static boolean nonZero(BigDecimal value) { return value != null && value.signum() != 0; }

  private static int decimals(BigDecimal value) { return value == null ? 0 : value.stripTrailingZeros().scale(); }

  private static String revision(XeroQuoteClient.Document document) { return document.quote().updatedAt().toString(); }

  private QuoteDocument view(CurrentUser user, QuoteDocumentRepository.Item item, TenantAccess access,
      XeroQuoteClient.Document document) {
    var quote = document.quote();
    var request = permissions.effective(user, "requests").allowsRead()
        ? records.request(item.entityId(), item.requestId()).orElse(null) : null;
    var appointments = permissions.effective(user, "scheduling").allowsRead() ? records.appointments(item)
        : List.<Appointment>of();
    var job = permissions.effective(user, "vwork_jobs").allowsRead() ? records.job(item).orElse(null) : null;
    var invoice = job == null || !permissions.effective(user, "invoices").allowsRead() ? null : job.invoice();
    var visits = request == null ? List.<QuotePreparation>of()
        : preparations.forRequest(item.entityId(), request.id()).stream().filter(v -> !v.lines().isEmpty()).toList();

    XeroContactClient.Contact contact = null;
    boolean addressesUnavailable = false;
    if (quote.contactId() != null) {
      try {
        XeroScopes.require(access.grantedScopes(), XeroScopes.CONTACTS_READ);
        contact = contacts.detail(access, quote.contactId());
      } catch (RuntimeException unavailable) {
        // The quote is still useful without the contact's addresses.
        addressesUnavailable = true;
      }
    }

    var blocked = blocked(item, document);
    boolean write = permissions.effective(user, "quotes").allowsWrite();
    var lines = document.lines().stream()
        .map(l -> new Line(l.lineItemId(), l.description(), l.quantity(), l.unitAmount(), l.lineAmount())).toList();
    return new QuoteDocument(item.id(), quote.number(), quote.status().name(),
        quote.contactName() == null ? item.customerName() : quote.contactName(), address(contact, "POBOX"),
        address(contact, "STREET"), request == null ? null : request.siteAddress(), addressesUnavailable, quote.date(),
        quote.expiryDate(), item.assignedUser(),
        request == null ? null : new LinkedRequest(request.id(), request.reference()), appointments,
        job == null ? null : job.job(), invoice, quote.currency(), quote.lineAmountTypes(), lines, document.subTotal(),
        document.totalTax(), quote.total(), revision(document), write && blocked == null, write ? blocked : null, visits);
  }

  private static String address(XeroContactClient.Contact contact, String type) {
    if (contact == null || contact.addresses() == null) return null;
    return contact.addresses().stream().filter(a -> type.equals(a.type()))
        .map(a -> Stream.of(a.line1(), a.line2(), a.line3(), a.line4(), a.city(), a.region(), a.postalCode(), a.country())
            .filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(", ")))
        .filter(text -> !text.isEmpty()).findFirst().orElse(null);
  }

  private QuoteDocumentRepository.Item require(CurrentUser user, UUID entity, UUID id) {
    entities.get(user, entity);
    return records.item(entity, id).orElseThrow(
        () -> new ApiFailure(HttpStatus.NOT_FOUND, "WORK_ITEM_NOT_FOUND", "This quote is unavailable."));
  }

  /** The quote's own organisation only: never read or write it through another connection. */
  private TenantAccess access(CurrentUser user, QuoteDocumentRepository.Item item) {
    var access = connections.authorisedAccess(user, item.entityId());
    if (!access.entityId().equals(item.entityId()) || !access.tenantId().equals(item.tenantId()))
      throw conflict("XERO_CONNECTION_CHANGED", "The Xero connection changed. Reload before continuing.");
    return access;
  }

  private static ApiFailure changed() {
    return conflict("QUOTE_CHANGED_IN_XERO", "This quote changed in Xero. Reload it before saving.");
  }

  private static ApiFailure unknown() {
    return new ApiFailure(HttpStatus.BAD_GATEWAY, "XERO_QUOTE_UPDATE_UNKNOWN",
        "Xero did not confirm the change. Reload the quote and check it before saving again.");
  }

  private static ApiFailure conflict(String code, String detail) { return new ApiFailure(HttpStatus.CONFLICT, code, detail); }
}
