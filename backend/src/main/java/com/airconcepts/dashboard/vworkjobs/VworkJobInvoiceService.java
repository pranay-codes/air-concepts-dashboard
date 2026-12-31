package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.WorkItemRepository;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.xero.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * GL-VJ-05: a Financial Admin creates, or links, the draft Xero sales invoice for a completed vWork job. GL-VJ-12: the same
 * flow runs once on its own, as the system, for a quote-linked job that has just become Ready to Invoice. FR-02: a booked
 * breakdown or maintenance job has no quote, so its draft is one unpriced line for finance to complete. Xero is searched
 * first; an empty search only permits creation when it is complete; a lost response leaves the operation unknown and the
 * next attempt searches Xero before anything else. Nothing approves or sends the invoice.
 */
@Service
public class VworkJobInvoiceService {
  private static final Logger log = LoggerFactory.getLogger(VworkJobInvoiceService.class);
  private static final Duration STALE_PENDING = Duration.ofMinutes(10);

  /** One invoice line the user typed or confirmed for a job without a quote. Nothing is defaulted. */
  @Schema(name = "VworkJobBillingLine", requiredProperties = {"description", "quantity", "unitAmount", "accountCode", "taxType"})
  public record BillingLine(String description, String quantity, String unitAmount, String accountCode, String taxType) {}
  @Schema(name = "VworkJobBilling", requiredProperties = {"contactId", "currency", "lineAmountTypes", "lines"})
  public record Billing(UUID contactId, String currency, String lineAmountTypes, List<BillingLine> lines) {}
  @Schema(name = "VworkJobInvoiceReview", requiredProperties = {"jobId", "source", "billingRequired"})
  public record Review(String jobId, String source, boolean billingRequired, String quoteNumber, String customer, String reference,
      Integer lineCount, String total, String currency, String fingerprint) {}
  @Schema(name = "VworkJobInvoiceResult", requiredProperties = {"operationId", "outcome"})
  public record Result(UUID operationId, String outcome) {}
  @Schema(name = "XeroContactOption", requiredProperties = {"id", "name"})
  public record ContactOption(UUID id, String name) {}
  private record Prepared(VworkJobRepository.Row job, VworkJobRepository.QuoteLink quote, TenantAccess access, DraftInvoice draft, String key) {}

  private final VworkJobRepository repository;
  private final VworkJobOperationRepository operations;
  private final WorkItemRepository staff;
  private final InvoiceGateway gateway;
  private final XeroConnectionService xero;
  private final XeroQuoteClient quotes;
  private final XeroContactClient contacts;
  private final CompletedJobWorkflow workflow;
  private final VworkJobNoteService notes;
  private final JobSheetRepository sheets;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final ModulePermissionService permissions;
  public VworkJobInvoiceService(VworkJobRepository repository, VworkJobOperationRepository operations, WorkItemRepository staff,
      InvoiceGateway gateway, XeroConnectionService xero, XeroQuoteClient quotes, XeroContactClient contacts,
      CompletedJobWorkflow workflow, VworkJobNoteService notes, JobSheetRepository sheets, TransactionTemplate tx, Clock clock, ModulePermissionService permissions) {
    this.repository = repository; this.operations = operations; this.staff = staff; this.gateway = gateway; this.xero = xero;
    this.quotes = quotes; this.contacts = contacts; this.workflow = workflow; this.notes = notes; this.sheets = sheets; this.tx = tx; this.clock = clock; this.permissions = permissions;
  }

  public List<ContactOption> contacts(CurrentUser user, UUID entity, String term) {
    requireFinance(user);
    TenantAccess access = xero.authorisedAccess(user, entity);
    try {
      return contacts.search(access, term).stream().map(c -> new ContactOption(c.id(), c.name())).toList();
    } catch (IllegalArgumentException invalid) {
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "CONTACT_SEARCH_INVALID", "Search for 2 to 100 characters.");
    }
  }

  public Review review(CurrentUser user, UUID entity, String jobId, Billing billing) {
    requireFinance(user);
    var job = loadEligible(entity, jobId);
    var quote = tx.execute(status -> repository.quoteFor(entity, jobId)).orElse(null);
    if (quote != null) permissions.require(user, "quotes", false);
    boolean booked = quote == null && billing == null && booked(entity, job) != null;
    if (quote == null && billing == null && !booked) return new Review(jobId, "BILLING", true, null, job.customerName(),
        CompletedJobWorkflow.searchKey(job, null), null, null, null, null);
    var prepared = prepare(xero.authorisedAccess(user, entity), job, quote, billing);
    var draft = prepared.draft();
    if (booked) return new Review(jobId, "BOOKING", false, null, draft.customer(), draft.reference(), draft.lines().size(), null, null, draft.fingerprint());
    return new Review(jobId, quote == null ? "BILLING" : "QUOTE", false, draft.quoteNumber(), draft.customer(), draft.reference(),
        draft.lines().size(), draft.quoteTotal().toPlainString(), draft.currency(), draft.fingerprint());
  }

  /** Not transactional: Xero is called between the reservation and the confirmation transactions. */
  public Result create(CurrentUser user, UUID entity, String jobId, int version, String fingerprint, Billing billing) {
    requireFinance(user);
    if (!gateway.available()) throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_CREATE_UNAVAILABLE", "Invoice creation is unavailable for this connection.");
    if (fingerprint == null || !fingerprint.matches("[0-9a-f]{64}")) throw changed();
    var job = loadEligible(entity, jobId);
    var quote = tx.execute(status -> repository.quoteFor(entity, jobId)).orElse(null);
    if (quote != null) permissions.require(user, "quotes", false);
    var prepared = prepare(xero.authorisedAccess(user, entity), job, quote, billing);
    if (job.version() != version || !prepared.draft().fingerprint().equals(fingerprint)) throw changed();
    XeroScopes.require(prepared.access().grantedScopes(), XeroScopes.INVOICES_WRITE);
    return execute(entity, jobId, version, prepared, fingerprint, UUID.fromString(user.subject()));
  }

  /**
   * GL-VJ-12, FR-02: one automatic attempt for a quote-linked or booked job that has just become Ready to Invoice, as the system and with the
   * job's own organisation's Xero connection. Returns empty when the job does not qualify or the attempt failed; the
   * operation ledger records a failed or unknown attempt, so no later pass repeats it and the manual button can settle it.
   * Never throws.
   */
  Optional<Result> createAutomatically(UUID entity, String jobId) {
    try {
      var job = tx.execute(status -> repository.find(entity, jobId)).orElse(null);
      if (job == null || job.deleted() || !job.completed() || job.historic() || job.manuallyInvoiced() || job.hasInvoice()
          || job.invoicing() != InvoicingStatus.READY_TO_INVOICE) return Optional.empty();
      var quote = tx.execute(status -> repository.quoteFor(entity, jobId)).orElse(null);
      if (quote == null ? booked(entity, job) == null
          : !"ACCEPTED".equals(quote.quoteStatus()) && !"INVOICED".equals(quote.quoteStatus())) return Optional.empty();
      if (tx.execute(status -> operations.latest(job.id())).isPresent()) return Optional.empty();
      if (!gateway.available()) return Optional.empty();
      TenantAccess access = xero.systemAccess(entity);
      if (access.grantedScopes() == null || !access.grantedScopes().contains(XeroScopes.INVOICES_WRITE)) return Optional.empty();
      var prepared = prepare(access, job, quote, null);
      return Optional.of(execute(entity, jobId, job.version(), prepared, prepared.draft().fingerprint(), null));
    } catch (RuntimeException failure) {
      log.warn("Automatic draft invoice not created for a vWork job; left for the manual action");
      return Optional.empty();
    }
  }

  /** Reserve, search Xero, then link or create. The actor is null when the system acts (GL-VJ-12). */
  private Result execute(UUID entity, String jobId, int version, Prepared prepared, String fingerprint, UUID actor) {
    // An earlier attempt whose outcome is unknown is settled by searching Xero, never by creating again.
    var earlier = tx.execute(status -> operations.latest(prepared.job().id())).orElse(null);
    if (earlier != null && (earlier.status().equals("UNKNOWN")
        || (earlier.status().equals("PENDING") && earlier.requestedAt().isBefore(clock.instant().minus(STALE_PENDING))))) {
      var settled = settle(entity, prepared, earlier, actor);
      if (settled != null) return settled;
    } else if (earlier != null && (earlier.status().equals("PENDING") || earlier.status().equals("SUCCEEDED")))
      throw new ApiFailure(HttpStatus.CONFLICT, "OPERATION_IN_PROGRESS", "An invoice operation for this job is already in progress or complete.");

    UUID operation = reserve(entity, jobId, version, prepared, fingerprint, actor);
    InvoiceGateway.Search search;
    try {
      search = gateway.find(prepared.access(), prepared.key(), prepared.draft().quoteNumber());
      if (search == null || !search.complete() || search.matches().size() > 1) throw new IllegalStateException("Lookup not conclusive");
    } catch (RuntimeException failure) {
      tx.executeWithoutResult(status -> operations.fail(operation, "LOOKUP_UNAVAILABLE"));
      throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_LOOKUP_UNAVAILABLE", "Existing invoices need review before creating another.");
    }
    if (!search.matches().isEmpty()) {
      try { return finish(entity, jobId, operation, "LINKED_EXISTING", search.matches().getFirst(), prepared, actor); }
      catch (ApiFailure failure) {
        if ("INVOICE_LINKED_ELSEWHERE".equals(failure.code()))
          tx.executeWithoutResult(status -> operations.fail(operation, "INVOICE_LINKED_ELSEWHERE"));
        throw failure;
      }
    }
    XeroInvoiceClient.WorkflowInvoice created;
    try { created = gateway.create(prepared.access(), prepared.draft(), operation); }
    catch (RuntimeException failure) {
      if (failure instanceof XeroInvoiceValidationFailure validation) {
        tx.executeWithoutResult(status -> operations.fail(operation, validation.code(), null));
        throw validation;
      }
      if (failure instanceof com.airconcepts.dashboard.web.ProviderFailure provider
          && provider.upstreamStatus() >= 400 && provider.upstreamStatus() < 500
          && provider.upstreamStatus()!=408 && provider.upstreamStatus()!=409) {
        tx.executeWithoutResult(status -> operations.fail(operation, safeProviderCode(provider.code()), provider.upstreamStatus()));
        throw provider;
      }
      tx.executeWithoutResult(status -> operations.unknown(operation, diagnosticCode(failure), upstreamStatus(failure)));
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "EXTERNAL_OUTCOME_UNKNOWN", "The invoice outcome needs review before retrying.");
    }
    try {
      if (operations.markCreateConfirmed(operation, created.id()) != 1) throw changed();
      return finish(entity, jobId, operation, "CREATED", created, prepared, actor);
    }
    catch (RuntimeException failure) {
      // The invoice exists in Xero but could not be recorded: leave the operation unknown so the next attempt links it.
      tx.executeWithoutResult(status -> operations.unknown(operation, "INVOICE_LINK_FAILED", null));
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "EXTERNAL_OUTCOME_UNKNOWN", "The invoice outcome needs review before retrying.");
    }
  }

  private Result settle(UUID entity, Prepared prepared, VworkJobOperationRepository.Op earlier, UUID actor) {
    if (earlier.confirmedInvoiceId() != null) {
      XeroInvoiceClient.WorkflowInvoice confirmed;
      try { confirmed = gateway.read(prepared.access(), earlier.confirmedInvoiceId()); }
      catch (RuntimeException failure) { throw confirmedUnavailable(); }
      if (confirmed == null || !earlier.confirmedInvoiceId().equals(confirmed.id())) throw confirmedUnavailable();
      String outcome = com.airconcepts.dashboard.invoices.InvoiceStatus.DRAFT == confirmed.status() ? "CREATED" : "LINKED_EXISTING";
      return finish(entity, prepared.job().vworkJobId(), earlier.id(), outcome, confirmed, prepared, actor);
    }
    InvoiceGateway.Search search;
    try { search = gateway.find(prepared.access(), prepared.key(), prepared.draft().quoteNumber()); }
    catch (RuntimeException failure) { throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_LOOKUP_UNAVAILABLE", "Existing invoices need review before creating another."); }
    if (search == null || !search.complete() || search.matches().size() > 1)
      throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_LOOKUP_UNAVAILABLE", "Existing invoices need review before creating another.");
    if (search.matches().size() == 1)
      return finish(entity, prepared.job().vworkJobId(), earlier.id(), "LINKED_EXISTING", search.matches().getFirst(), prepared, actor);
    // A booking now displays its shared request number. An empty legacy-key search cannot rule out a lost creation.
    if (booked(entity,prepared.job()) != null)
      throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_LOOKUP_UNAVAILABLE",
          "Check Xero for the previous invoice and link it manually. Another draft has not been created.");
    tx.executeWithoutResult(status -> operations.fail(earlier.id(), "NOT_FOUND_AFTER_UNKNOWN"));
    return null;
  }

  private static ApiFailure confirmedUnavailable() {
    return new ApiFailure(HttpStatus.CONFLICT, "INVOICE_LOOKUP_UNAVAILABLE", "The confirmed Xero invoice could not be loaded. Retry the lookup.");
  }

  private UUID reserve(UUID entity, String jobId, int version, Prepared prepared, String fingerprint, UUID actor) {
    return tx.execute(status -> {
      repository.lockJob(jobId);
      if (actor != null) {
        Role role = staff.lockActor(actor).orElseThrow(() -> new AccessDeniedException("Active user access is required."));
        if (!role.fullAccess() && role != Role.FINANCIAL_ADMIN) throw new AccessDeniedException("Finance access is required.");
      }
      var row = repository.lockInEntity(entity, jobId).orElseThrow(VworkJobInvoiceService::notFound);
      if (row.version() != version || row.hasInvoice() || !row.completed()) throw changed();
      var latest = operations.latest(row.id());
      int attempt = 1;
      if (latest.isPresent()) {
        if (!latest.get().status().equals("FAILED") || latest.get().attempt() >= 20)
          throw new ApiFailure(HttpStatus.CONFLICT, "OPERATION_IN_PROGRESS", "An invoice operation for this job is already in progress or complete.");
        attempt = latest.get().attempt() + 1;
      }
      UUID id = UUID.randomUUID();
      try { operations.reserve(id, entity, row.id(), attempt, prepared.key(), prepared.draft().fingerprint(), actor); }
      catch (org.springframework.dao.DuplicateKeyException conflict) {
        throw new ApiFailure(HttpStatus.CONFLICT, "OPERATION_IN_PROGRESS", "An invoice operation for this job is already in progress.");
      }
      repository.event(entity, row.id(), actor, source(actor), "INVOICE_REQUESTED", null, null, id.toString());
      return id;
    });
  }

  private Result finish(UUID entity, String jobId, UUID operation, String outcome, XeroInvoiceClient.WorkflowInvoice invoice,
      Prepared prepared, UUID actor) {
    var applied = new CompletedJobWorkflow.Applied[1];
    var noteIds = new ArrayList<UUID>();
    tx.executeWithoutResult(status -> {
      repository.lockJob(jobId);
      var row = repository.lockInEntity(entity, jobId).orElseThrow(VworkJobInvoiceService::notFound);
      if (operations.complete(operation, outcome, invoice.id()) != 1) throw changed();
      String origin = "CREATED".equals(outcome) ? "DASHBOARD_DRAFT" : "REFERENCE_MATCH";
      var found = new CompletedJobWorkflow.Discovery(CompletedJobWorkflow.Kind.FOUND,
          CompletedJobWorkflow.fields(invoice, origin, prepared.access()), null);
      applied[0] = workflow.apply(entity, jobId, row.version(), found);
      if (applied[0] == null) throw changed();
      if ("INVOICE_LINKED_ELSEWHERE".equals(applied[0].reviewReason()))
        throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_LINKED_ELSEWHERE", "This invoice is already linked to another vWork job.");
      if ("CREATED".equals(outcome) && com.airconcepts.dashboard.invoices.InvoiceStatus.DRAFT == invoice.status())
        sheets.enqueue(entity, row.id(), prepared.access().tenantId(), invoice.id());
      repository.event(entity, row.id(), actor, source(actor), "CREATED".equals(outcome) ? "INVOICE_CREATED" : "INVOICE_LINKED", outcome, null,
          invoice.id().toString());
      // A draft that now exists is reported to vWork once; an invoice already sent is reported as invoiced by the workflow.
      if (applied[0].status() == InvoicingStatus.INVOICE_CREATED) {
        noteIds.add(notes.enqueue(entity, row.id(), VworkJobNoteService.Kind.DRAFT_CREATED, invoice.id(),
            VworkJobNoteService.body(invoice.number()), actor));
      }
    });
    noteIds.addAll(applied[0].notes());
    for (UUID note : noteIds) {
      try { notes.deliver(note); } catch (RuntimeException failure) { log.warn("vWork note delivery deferred"); }
    }
    return new Result(operation, outcome);
  }

  private Prepared prepare(TenantAccess access, VworkJobRepository.Row job, VworkJobRepository.QuoteLink quote, Billing billing) {
    XeroScopes.require(access.grantedScopes(), XeroScopes.QUOTES_READ);
    var work = booked(access.entityId(), job);
    String key = CompletedJobWorkflow.searchKey(job, work);
    LocalDate today = BusinessTime.today(clock);
    DraftInvoice draft;
    if (quote != null) {
      if (!"ACCEPTED".equals(quote.quoteStatus()) && !"INVOICED".equals(quote.quoteStatus()))
        throw new ApiFailure(HttpStatus.CONFLICT, "QUOTE_NOT_ACCEPTED", "The linked quote must be accepted in Xero before it can be invoiced.");
      var detail = quotes.detail(access, quote.xeroQuoteId());
      if (!quote.xeroQuoteId().equals(detail.id()) || !quote.quoteNumber().equals(detail.number())) throw changed();
      draft = DraftInvoice.fromQuote(detail, today);
    } else if (billing == null && work != null) {
      // The contact was chosen in the organisation the job was booked under; another organisation has its own contacts.
      if (!access.tenantId().equals(work.contactTenantId())) throw changed();
      var contact = contacts.detail(access, work.contactId());
      var completed = job.completedAt() != null ? job.completedAt() : job.firstCompletedSeenAt();
      draft = DraftInvoice.unpriced(work.contactId(), contact.name(), job.reference() == null || job.reference().isBlank()
              || work.reference().equalsIgnoreCase(job.reference().strip()) ? work.requestReference() : job.reference().strip(),
          today, DraftInvoice.workDescription(work.issue(),
          work.siteAddress(), "Completed", completed == null ? today : BusinessTime.dateOf(completed)));
    } else {
      if (billing == null) throw new ApiFailure(HttpStatus.UNPROCESSABLE_ENTITY, "INVOICE_BILLING_REQUIRED", "Enter the billing details for this job.");
      if (job.reference() == null || job.reference().isBlank())
        throw new ApiFailure(HttpStatus.UNPROCESSABLE_ENTITY, "INVOICE_JOB_REFERENCE_REQUIRED", "Add a vWork job reference before creating an invoice without a linked Xero quote.");
      var contact = contacts.detail(access, billing.contactId());
      var lines = new ArrayList<DraftInvoice.Line>();
      if (billing.lines() == null) throw new ApiFailure(HttpStatus.UNPROCESSABLE_ENTITY, "INVOICE_BILLING_INCOMPLETE", "Enter at least one invoice line.");
      for (var line : billing.lines()) {
        if (line == null) throw new ApiFailure(HttpStatus.UNPROCESSABLE_ENTITY, "INVOICE_BILLING_INCOMPLETE", "Enter every invoice line.");
        lines.add(new DraftInvoice.Line(trim(line.description()), decimal(line.quantity()), decimal(line.unitAmount()), null,
            trim(line.accountCode()), trim(line.taxType()), null, List.of()));
      }
      draft = DraftInvoice.fromBilling(contact.id(), contact.name(), job.reference(), today, billing.currency(), billing.lineAmountTypes(), lines);
    }
    return new Prepared(job, quote, access, draft, key);
  }

  private VworkJobRepository.BookedWork booked(UUID entity, VworkJobRepository.Row job) {
    return tx.execute(status -> repository.bookedWork(entity, job.id())).orElse(null);
  }

  private VworkJobRepository.Row loadEligible(UUID entity, String jobId) {
    var row = tx.execute(status -> repository.find(entity, jobId)).orElseThrow(VworkJobInvoiceService::notFound);
    if (!row.completed() || row.deleted()) throw new ApiFailure(HttpStatus.CONFLICT, "JOB_NOT_COMPLETED", "Only a completed vWork job can be invoiced.");
    if (row.hasInvoice()) throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_ALREADY_LINKED", "This job already has an invoice. Unlink it first to create another.");
    if (row.invoicing() == InvoicingStatus.NO_INVOICE_NEEDED) throw new ApiFailure(HttpStatus.CONFLICT, "NO_INVOICE_NEEDED", "This job is marked as needing no invoice.");
    return row;
  }

  private static void requireFinance(CurrentUser user) { user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN); }
  private static String source(UUID actor) { return actor == null ? "SYSTEM" : "USER"; }
  private static String trim(String value) { return value == null ? null : value.strip(); }
  private static BigDecimal decimal(String value) {
    try { return value == null || value.isBlank() ? null : new BigDecimal(value.strip()); }
    catch (NumberFormatException invalid) { throw new ApiFailure(HttpStatus.UNPROCESSABLE_ENTITY, "INVOICE_BILLING_INCOMPLETE", "Enter valid quantities and amounts."); }
  }
  private static ApiFailure notFound() { return new ApiFailure(HttpStatus.NOT_FOUND, "VWORK_JOB_NOT_FOUND", "This vWork job is unavailable."); }
  private static ApiFailure changed() { return new ApiFailure(HttpStatus.CONFLICT, "VWORK_JOB_CHANGED", "The job, quote or Xero connection changed. Review the invoice again."); }
  private static String diagnosticCode(RuntimeException failure) {
    if (failure instanceof com.airconcepts.dashboard.web.ProviderFailure provider) return safeProviderCode(provider.code());
    return "XERO_CREATE_UNCONFIRMED";
  }
  private static Integer upstreamStatus(RuntimeException failure) {
    return failure instanceof com.airconcepts.dashboard.web.ProviderFailure provider ? provider.upstreamStatus() : null;
  }
  private static String safeProviderCode(String code) {
    return code != null && code.matches("[A-Z0-9_]{1,80}") ? code : "XERO_PROVIDER_FAILED";
  }
}
