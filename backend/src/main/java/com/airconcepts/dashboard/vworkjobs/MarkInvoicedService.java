package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import com.airconcepts.dashboard.invoices.InvoiceStatus;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * GL-VJ-06: Mark as Invoiced, for one job or many. Each job is processed on its own, so one failure never stops the rest, and a
 * repeat adds no second note. It reads Xero fresh and never creates, approves or sends an invoice. A job whose invoice Xero
 * shows as sent is marked from Xero; every other completed job is marked invoiced manually (AC-12, changed 8 December 2026),
 * audited, and left alone by later automatic checks. The same note service serves the automatic and individual updates.
 */
@Service
public class MarkInvoicedService {
  private static final Logger log = LoggerFactory.getLogger(MarkInvoicedService.class);
  static final int MAX_JOBS = 100;
  private final CompletedJobWorkflow workflow;
  private final VworkJobNoteService notes;
  private final VworkJobRepository repository;
  private final XeroConnectionService xero;
  private final TransactionTemplate tx;
  private final Clock clock;
  public MarkInvoicedService(CompletedJobWorkflow workflow, VworkJobNoteService notes, VworkJobRepository repository,
      XeroConnectionService xero, TransactionTemplate tx, Clock clock) {
    this.workflow = workflow; this.notes = notes; this.repository = repository; this.xero = xero; this.tx = tx; this.clock = clock;
  }

  /** Not transactional: each job runs its own short transactions around its provider calls. */
  public VworkJobViews.MarkSummary markInvoiced(CurrentUser user, UUID entity, List<String> jobIds) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN);
    UUID actor;
    try { actor = UUID.fromString(user.subject()); }
    catch (IllegalArgumentException | NullPointerException invalid) { throw new AccessDeniedException("Active user access is required."); }
    if (jobIds == null || jobIds.isEmpty() || jobIds.size() > MAX_JOBS)
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_SELECTION", "Select between 1 and " + MAX_JOBS + " jobs.");
    var ids = new LinkedHashSet<String>();
    for (String id : jobIds) {
      if (id == null || !id.matches("[A-Za-z0-9_-]{1,120}")) throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_SELECTION", "A selected job is not valid.");
      ids.add(id);
    }
    var results = new ArrayList<VworkJobViews.MarkResult>();
    int updated = 0, already = 0, review = 0, failed = 0;
    for (String id : ids) {
      VworkJobViews.MarkResult result;
      try { result = one(user, actor, entity, id); }
      catch (RuntimeException failure) {
        log.warn("Mark as invoiced failed for one job");
        result = new VworkJobViews.MarkResult(id, null, "FAILED", failure instanceof ApiFailure api ? safe(api.code()) : "UNEXPECTED_ERROR");
      }
      switch (result.outcome()) {
        case "UPDATED" -> updated++;
        case "ALREADY_INVOICED" -> already++;
        case "NEEDS_REVIEW" -> review++;
        default -> failed++;
      }
      results.add(result);
      record(entity, id, actor, result);
    }
    return new VworkJobViews.MarkSummary(ids.size(), updated, already, review, failed, List.copyOf(results));
  }

  private VworkJobViews.MarkResult one(CurrentUser user, UUID actor, UUID entity, String jobId) {
    var row = tx.execute(status -> repository.find(entity, jobId)).orElse(null);
    if (row == null) return new VworkJobViews.MarkResult(jobId, null, "FAILED", "JOB_NOT_FOUND");
    String reference = row.reference();
    if (!row.completed() || row.deleted()) return new VworkJobViews.MarkResult(jobId, reference, "FAILED", "JOB_NOT_COMPLETED");
    if (row.invoicing() == InvoicingStatus.NO_INVOICE_NEEDED) return new VworkJobViews.MarkResult(jobId, reference, "FAILED", "NO_INVOICE_NEEDED");
    if (row.manuallyInvoiced()) return new VworkJobViews.MarkResult(jobId, reference, "ALREADY_INVOICED", null);
    // Xero is still read first, so a sent invoice is found, linked and noted as before.
    var evaluation = workflow.run(entity, jobId, () -> xero.authorisedAccess(user, entity), false).orElse(null);
    var applied = evaluation == null ? null : evaluation.applied();
    if (evaluation != null && applied == null && evaluation.discovery().kind() != CompletedJobWorkflow.Kind.UNAVAILABLE)
      return new VworkJobViews.MarkResult(jobId, reference, "FAILED", "VWORK_JOB_CHANGED");
    if (applied == null || applied.status() != InvoicingStatus.INVOICED) return markManually(actor, entity, jobId, reference);
    boolean wasInvoiced = evaluation.before().invoicing() == InvoicingStatus.INVOICED;
    String reason = null;
    boolean alreadyPosted = false;
    for (UUID note : applied.notes()) {
      var delivery = notes.deliver(note);
      switch (delivery.outcome()) {
        case POSTED -> { }
        case ALREADY_POSTED -> alreadyPosted = true;
        case FAILED, UNKNOWN -> { return new VworkJobViews.MarkResult(jobId, reference, "FAILED", "NOTE_FAILED"); }
        default -> reason = "NOTE_PENDING";
      }
    }
    if (wasInvoiced && alreadyPosted && reason == null) return new VworkJobViews.MarkResult(jobId, reference, "ALREADY_INVOICED", null);
    return new VworkJobViews.MarkResult(jobId, reference, "UPDATED", reason);
  }

  /** What the manual mark did under the job lock: a failure code, an earlier mark, or the note it queued. */
  private record Manual(String failure, boolean already, UUID note) {}

  /**
   * Marks the job invoiced although Xero shows no sent invoice: none, a draft, several candidates, or Xero could not be read.
   * The job is re-read under its lock, so a job closed or changed meanwhile is reported rather than overwritten.
   */
  private VworkJobViews.MarkResult markManually(UUID actor, UUID entity, String jobId, String reference) {
    var manual = tx.execute(status -> {
      repository.lockJob(jobId);
      var row = repository.lockInEntity(entity, jobId).orElse(null);
      if (row == null || row.deleted()) return new Manual("JOB_NOT_FOUND", false, null);
      if (!row.completed()) return new Manual("JOB_NOT_COMPLETED", false, null);
      if (row.invoicing() == InvoicingStatus.NO_INVOICE_NEEDED) return new Manual("NO_INVOICE_NEEDED", false, null);
      if (row.manuallyInvoiced()) return new Manual(null, true, null);
      if (repository.markManuallyInvoiced(row.id(), row.version(), clock.instant()) != 1) return new Manual("VWORK_JOB_CHANGED", false, null);
      repository.event(entity, row.id(), actor, "USER", "INVOICING_STATUS_CHANGED", "MARKED_INVOICED_MANUALLY", row.invoicing().name(), "INVOICED");
      // A linked, live invoice is named in the note; otherwise the note says the job was marked in the dashboard.
      var invoice = row.hasInvoice() && nameable(row.invoice()) ? row.invoice() : null;
      UUID note = invoice != null
          ? notes.enqueue(entity, row.id(), VworkJobNoteService.Kind.INVOICED, invoice.id(), VworkJobNoteService.body(invoice.number()), actor)
          : notes.enqueue(entity, row.id(), VworkJobNoteService.Kind.MARKED_INVOICED, null, VworkJobNoteService.manualBody(), actor);
      return new Manual(null, false, note);
    });
    if (manual.failure() != null) return new VworkJobViews.MarkResult(jobId, reference, "FAILED", manual.failure());
    if (manual.already()) return new VworkJobViews.MarkResult(jobId, reference, "ALREADY_INVOICED", null);
    VworkJobNoteService.Delivery delivery;
    try { delivery = notes.deliver(manual.note()); }
    catch (RuntimeException failure) {
      // The note stays queued for the automatic retries; the job is already marked.
      log.warn("vWork note delivery deferred");
      return new VworkJobViews.MarkResult(jobId, reference, "UPDATED", "MARKED_MANUALLY");
    }
    if (delivery.outcome() == VworkJobNoteService.Outcome.FAILED || delivery.outcome() == VworkJobNoteService.Outcome.UNKNOWN)
      return new VworkJobViews.MarkResult(jobId, reference, "FAILED", "NOTE_FAILED");
    return new VworkJobViews.MarkResult(jobId, reference, "UPDATED", "MARKED_MANUALLY");
  }

  private static boolean nameable(VworkJobRepository.InvoiceFields invoice) {
    if (invoice.number() == null || invoice.number().isBlank()) return false;
    try {
      var status = InvoiceStatus.valueOf(invoice.status());
      return status != InvoiceStatus.VOIDED && status != InvoiceStatus.DELETED;
    } catch (IllegalArgumentException | NullPointerException unknown) { return false; }
  }

  private void record(UUID entity, String jobId, UUID actor, VworkJobViews.MarkResult result) {
    try {
      tx.executeWithoutResult(status -> repository.find(entity, jobId).ifPresent(row -> repository.event(entity, row.id(), actor, "USER",
          "MARK_INVOICED", result.outcome(), null, result.reason())));
    } catch (RuntimeException failure) { log.warn("Mark as invoiced audit failed"); }
  }
  private static String safe(String code) { return code != null && code.matches("[A-Z0-9_]{1,80}") ? code : "UNEXPECTED_ERROR"; }
}
