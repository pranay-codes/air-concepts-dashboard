package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import com.airconcepts.dashboard.xero.XeroInvoiceClient;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * GL-VJ-04: what happens to a completed vWork job, with or without a quote. It finds the job's Xero invoice, then sets the
 * invoicing status and the assigned Financial Admin, and queues the one email and the invoiced note. Xero is read outside any
 * database transaction; the result is applied under the job lock and only if the job has not changed meanwhile. It never
 * creates, approves or sends an invoice, and it never changes the vWork status.
 */
@Service
public class CompletedJobWorkflow {
  private static final Logger log = LoggerFactory.getLogger(CompletedJobWorkflow.class);
  enum Kind { FOUND, NONE, AMBIGUOUS, UNAVAILABLE, REMOVED }
  record Discovery(Kind kind, VworkJobRepository.InvoiceFields invoice, String reason) {}
  /** The outcome of applying a discovery, for callers that report it. */
  public record Applied(InvoicingStatus status, String reviewReason, List<UUID> notes) {}
  private final VworkJobRepository repository;
  private final InvoiceGateway gateway;
  private final XeroConnectionService xero;
  private final VworkJobNoteService notes;
  private final TransactionTemplate tx;
  private final Clock clock;
  public CompletedJobWorkflow(VworkJobRepository repository, InvoiceGateway gateway, XeroConnectionService xero,
      VworkJobNoteService notes, TransactionTemplate tx, Clock clock) {
    this.repository = repository; this.gateway = gateway; this.xero = xero; this.notes = notes; this.tx = tx; this.clock = clock;
  }

  /** One pass over a job: what it was, what Xero said, and what was applied. */
  record Evaluation(VworkJobRepository.Row before, Discovery discovery, Applied applied) {}

  /** Where a pass reads invoices from: Xero directly, or the copy a refresh has just brought up to date. */
  interface InvoiceReads {
    InvoiceGateway.Search find(TenantAccess access, String jobKey, String quoteNumber);
    XeroInvoiceClient.WorkflowInvoice read(TenantAccess access, UUID invoiceId);
  }

  private InvoiceReads live() {
    return new InvoiceReads() {
      @Override public InvoiceGateway.Search find(TenantAccess access, String jobKey, String quoteNumber) { return gateway.find(access, jobKey, quoteNumber); }
      @Override public XeroInvoiceClient.WorkflowInvoice read(TenantAccess access, UUID invoiceId) { return gateway.read(access, invoiceId); }
    };
  }

  /** Not transactional. Safe to repeat: the same facts produce the same status, one assignment and one email. */
  public Optional<Applied> evaluate(UUID entity, String vworkJobId) {
    return evaluateDetailed(entity, vworkJobId).map(Evaluation::applied);
  }

  /** The same system pass, reporting what the job was before it, for callers that act on the transition (GL-VJ-12). */
  Optional<Evaluation> evaluateDetailed(UUID entity, String vworkJobId) {
    return run(entity, vworkJobId, () -> xero.systemAccess(entity), true);
  }

  /**
   * GL-VJ-12: the pass moved a live (not backfilled) job into Ready to Invoice after a complete Xero search found no
   * invoice. Only this transition may create a draft automatically; a job already waiting, or one Xero could not check, may not.
   */
  static boolean becameReady(Evaluation evaluation) {
    return evaluation != null && evaluation.applied() != null && evaluation.discovery() != null
        && evaluation.before().invoicing() != InvoicingStatus.READY_TO_INVOICE && !evaluation.before().historic()
        && evaluation.applied().status() == InvoicingStatus.READY_TO_INVOICE && evaluation.discovery().kind() == Kind.NONE;
  }

  /**
   * The same pass for a person acting on a job. The caller supplies Xero access, and chooses whether the workflow delivers
   * the notes it queues (the bulk action delivers them itself so it can report each result).
   */
  Optional<Evaluation> run(UUID entity, String vworkJobId, Supplier<TenantAccess> access, boolean deliverNotes) {
    return run(entity, vworkJobId, access, deliverNotes, live());
  }

  Optional<Evaluation> run(UUID entity, String vworkJobId, Supplier<TenantAccess> access, boolean deliverNotes, InvoiceReads reads) {
    var row = tx.execute(status -> repository.find(entity, vworkJobId)).orElse(null);
    if (row == null || row.deleted()) return Optional.empty();
    // GL-VJ-06: a person marked this job invoiced whatever Xero shows, so no later check may revert it. A mark made after
    // this read changes the version, and apply leaves the job alone.
    if (row.manuallyInvoiced()) return Optional.empty();
    if (!row.completed()) {
      var reset = tx.execute(status -> reset(entity, vworkJobId));
      return Optional.of(new Evaluation(row, new Discovery(Kind.NONE, null, null), reset));
    }
    if (row.invoicing() == InvoicingStatus.NO_INVOICE_NEEDED) return Optional.empty();
    var quote = tx.execute(status -> repository.quoteFor(entity, vworkJobId)).orElse(null);
    var booked = tx.execute(status -> repository.bookedWork(entity, row.id())).orElse(null);
    var excluded = tx.execute(status -> repository.unlinkedInvoiceIds(row.id()));
    var discovery = discover(row, quote, searchKey(row, booked), access, excluded, reads);
    var applied = tx.execute(status -> apply(entity, vworkJobId, row.version(), discovery));
    if (applied != null && deliverNotes) {
      for (UUID note : applied.notes()) {
        try { notes.deliver(note); } catch (RuntimeException failure) { log.warn("vWork note delivery deferred"); }
      }
    }
    return Optional.of(new Evaluation(row, discovery, applied));
  }

  /** Xero is read here, outside any transaction. */
  private Discovery discover(VworkJobRepository.Row row, VworkJobRepository.QuoteLink quote, String key, Supplier<TenantAccess> resolve,
      java.util.Set<UUID> excluded, InvoiceReads reads) {
    TenantAccess access;
    try { access = resolve.get(); }
    catch (RuntimeException notConnected) { return new Discovery(Kind.UNAVAILABLE, null, "XERO_NOT_CONNECTED"); }
    if (!gateway.available()) return new Discovery(Kind.UNAVAILABLE, null, "INVOICE_CHECK_UNAVAILABLE");
    try {
      if (row.hasInvoice()) {
        try { return new Discovery(Kind.FOUND, fields(reads.read(access, row.invoice().id()), row.invoice().origin(), access), null); }
        catch (ProviderFailure missing) {
          if ("XERO_DOCUMENT_UNAVAILABLE".equals(missing.code())) return new Discovery(Kind.REMOVED, null, "INVOICE_DELETED");
          throw missing;
        }
      }
      var search = reads.find(access, key, quote == null ? null : quote.quoteNumber());
      if (search == null || !search.complete()) return new Discovery(Kind.UNAVAILABLE, null, "INVOICE_CHECK_UNAVAILABLE");
      var candidates = new ArrayList<XeroInvoiceClient.WorkflowInvoice>();
      for (var invoice : search.matches()) {
        // An invoice a person unlinked from this job as wrong is not offered again.
        if (excluded.contains(invoice.id())) continue;
        // An invoice for a different Xero contact than the job's quote is someone else's invoice.
        if (quote != null && quote.contactId() != null && invoice.contactId() != null && !quote.contactId().equals(invoice.contactId())) continue;
        candidates.add(invoice);
      }
      if (candidates.isEmpty()) return new Discovery(Kind.NONE, null, null);
      if (candidates.size() > 1) return new Discovery(Kind.AMBIGUOUS, null, "INVOICE_MULTIPLE_MATCHES");
      return new Discovery(Kind.FOUND, fields(candidates.getFirst(), "REFERENCE_MATCH", access), null);
    } catch (RuntimeException failure) {
      return new Discovery(Kind.UNAVAILABLE, null, "INVOICE_CHECK_UNAVAILABLE");
    }
  }

  /**
   * The text Xero's reference search looks for: the job's reference, or a stable phrase naming the vWork job. A booking named
   * after its request uses the phrase, because a visit's invoice or a quote's invoice on that request carries the same number.
   */
  public static String searchKey(VworkJobRepository.Row row, VworkJobRepository.BookedWork booked) {
    boolean shared = booked != null && booked.sharedReference() && row.reference() != null && booked.reference().equalsIgnoreCase(row.reference().strip());
    return !shared && row.reference() != null && !row.reference().isBlank() ? row.reference().strip() : "vWork job " + row.vworkJobId();
  }

  static VworkJobRepository.InvoiceFields fields(XeroInvoiceClient.WorkflowInvoice i, String origin, TenantAccess access) {
    return new VworkJobRepository.InvoiceFields(i.id(), access.tenantId(), i.number(), i.status().name(), i.sentToContact(), i.total(),
        i.amountDue(), i.date(), i.dueDate(), i.reference(), i.contactId(), origin);
  }

  /** A job that is no longer completed leaves the finance queue unless an invoice already exists. */
  private Applied reset(UUID entity, String vworkJobId) {
    repository.lockJob(vworkJobId);
    var row = repository.lockInEntity(entity, vworkJobId).orElse(null);
    if (row == null || row.completed() || row.hasInvoice()) return null;
    if (row.invoicing() != InvoicingStatus.READY_TO_INVOICE && row.invoicing() != InvoicingStatus.NEEDS_REVIEW) return null;
    var change = new VworkJobRepository.Change(InvoicingStatus.NOT_COMPLETED, null, null, null, null, null, clock.instant());
    if (repository.apply(row.id(), row.version(), change) != 1) return null;
    repository.event(entity, row.id(), null, "SYSTEM", "INVOICING_STATUS_CHANGED", "NOT_COMPLETED", row.invoicing().name(), "NOT_COMPLETED");
    return new Applied(InvoicingStatus.NOT_COMPLETED, null, List.of());
  }

  /** Applied under the job lock. A job changed since it was read is left for the next pass rather than overwritten. */
  Applied apply(UUID entity, String vworkJobId, int readVersion, Discovery discovery) {
    repository.lockJob(vworkJobId);
    var row = repository.lockInEntity(entity, vworkJobId).orElse(null);
    if (row == null || row.version() != readVersion || !row.completed() || row.deleted()
        || row.invoicing() == InvoicingStatus.NO_INVOICE_NEEDED) return null;
    Instant now = clock.instant();
    var financeAdmin = repository.activeFinancialAdmin(entity);
    UUID defaultOwner = financeAdmin.orElse(null);
    UUID owner = row.ownerId() != null ? row.ownerId() : defaultOwner;
    String noOwner = owner == null ? "NO_FINANCIAL_ADMIN" : null;
    InvoicingStatus next;
    String review = null;
    VworkJobRepository.InvoiceFields invoice = row.invoice();
    Instant invoicedAt = row.invoicedAt();
    Instant checkedAt = now;
    boolean enqueueInvoicedNote = false;
    switch (discovery.kind()) {
      case UNAVAILABLE -> {
        // The check could not be made. A job already in a finance state keeps it and is checked again later; recording the
        // attempt moves it behind the others, so a job that keeps failing cannot hold up the rest.
        if (row.invoicing() != InvoicingStatus.NOT_COMPLETED) { repository.touchInvoiceCheck(row.id(), now); return null; }
        next = InvoicingStatus.READY_TO_INVOICE; review = discovery.reason(); checkedAt = null;
      }
      case NONE -> { next = InvoicingStatus.READY_TO_INVOICE; review = noOwner; invoice = null; invoicedAt = null; }
      case AMBIGUOUS -> { next = InvoicingStatus.NEEDS_REVIEW; review = discovery.reason(); }
      case REMOVED -> { next = InvoicingStatus.NEEDS_REVIEW; review = discovery.reason(); }
      case FOUND -> {
        var found = discovery.invoice();
        var holder = repository.jobHoldingInvoice(entity, found.id(), row.id());
        if (holder.isPresent()) { next = InvoicingStatus.NEEDS_REVIEW; review = "INVOICE_LINKED_ELSEWHERE"; invoice = row.hasInvoice() ? row.invoice() : null; }
        else {
          invoice = new VworkJobRepository.InvoiceFields(found.id(), found.tenantId(), found.number(), found.status(), found.sent(),
              found.total(), found.amountDue(), row.hasInvoice() && row.invoice().date() != null ? row.invoice().date() : found.date(),
              found.dueDate(), found.reference(), found.contactId(), found.origin());
          InvoiceStatus status = InvoiceStatus.valueOf(found.status());
          if (status == InvoiceStatus.VOIDED || status == InvoiceStatus.DELETED) { next = InvoicingStatus.NEEDS_REVIEW; review = "INVOICE_" + status.name(); }
          else if (isSent(found.sent(), status)) {
            next = InvoicingStatus.INVOICED;
            if (invoicedAt == null) invoicedAt = now;
            enqueueInvoicedNote = true;
          } else { next = InvoicingStatus.INVOICE_CREATED; review = noOwner; }
        }
      }
      default -> throw new IllegalStateException("Unknown discovery");
    }
    // An invoiced job no longer waits on anyone. Every other finance state keeps its assignee, so a repeat reassigns nobody.
    UUID nextOwner = next == InvoicingStatus.INVOICED ? null : owner;
    var change = new VworkJobRepository.Change(next, review, null, nextOwner, invoice, invoicedAt, checkedAt);
    try {
      if (repository.apply(row.id(), row.version(), change) != 1) return null;
    } catch (DuplicateKeyException duplicate) { return null; }
    var noteIds = new ArrayList<UUID>();
    boolean changed = next != row.invoicing() || !Objects.equals(review, row.reviewReason()) || !Objects.equals(nextOwner, row.ownerId());
    if (changed) {
      repository.event(entity, row.id(), null, "SYSTEM", "INVOICING_STATUS_CHANGED", next.name(), row.invoicing().name(), next.name());
      if (!Objects.equals(nextOwner, row.ownerId()) && nextOwner != null)
        repository.event(entity, row.id(), null, "SYSTEM", "OWNER_ASSIGNED", "ASSIGNED", row.ownerId() == null ? null : row.ownerId().toString(), nextOwner.toString());
    }
    // One email per job and Financial Admin. The table's unique key is the guard; this only avoids asking on every pass.
    boolean newlyReady = next == InvoicingStatus.READY_TO_INVOICE && (row.invoicing() != InvoicingStatus.READY_TO_INVOICE || !Objects.equals(nextOwner, row.ownerId()));
    if (newlyReady && nextOwner != null && !row.historic()) repository.enqueueNotification(entity, row.id(), nextOwner);
    if (enqueueInvoicedNote && invoice != null) {
      noteIds.add(notes.enqueue(entity, row.id(), VworkJobNoteService.Kind.INVOICED, invoice.id(),
          VworkJobNoteService.body(invoice.number()), null));
    }
    return new Applied(next, review, List.copyOf(noteIds));
  }

  /** Xero's SentToContact is the sent signal. A paid invoice was necessarily approved and delivered or settled, so it counts. */
  static boolean isSent(Boolean sentToContact, InvoiceStatus status) {
    return status == InvoiceStatus.PAID || (status == InvoiceStatus.AUTHORISED && Boolean.TRUE.equals(sentToContact));
  }
}
