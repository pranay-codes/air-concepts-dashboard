package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.xero.XeroConnectionService;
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
 * repeat adds no second note. It reads Xero fresh, never creates, approves or sends an invoice, and marks a job invoiced only
 * when Xero shows its invoice as sent. The same note service serves the automatic and individual updates.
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
  public MarkInvoicedService(CompletedJobWorkflow workflow, VworkJobNoteService notes, VworkJobRepository repository,
      XeroConnectionService xero, TransactionTemplate tx) {
    this.workflow = workflow; this.notes = notes; this.repository = repository; this.xero = xero; this.tx = tx;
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
    var evaluation = workflow.run(entity, jobId, () -> xero.authorisedAccess(user, entity), false).orElse(null);
    if (evaluation == null) return new VworkJobViews.MarkResult(jobId, reference, "FAILED", "JOB_NOT_FOUND");
    var discovery = evaluation.discovery();
    if (discovery.kind() == CompletedJobWorkflow.Kind.UNAVAILABLE)
      return new VworkJobViews.MarkResult(jobId, reference, "FAILED", discovery.reason() == null ? "INVOICE_CHECK_UNAVAILABLE" : discovery.reason());
    var applied = evaluation.applied();
    if (applied == null) return new VworkJobViews.MarkResult(jobId, reference, "FAILED", "VWORK_JOB_CHANGED");
    switch (applied.status()) {
      case INVOICED -> { /* continue below */ }
      case INVOICE_CREATED -> { return new VworkJobViews.MarkResult(jobId, reference, "NEEDS_REVIEW", "INVOICE_NOT_SENT"); }
      case NEEDS_REVIEW -> { return new VworkJobViews.MarkResult(jobId, reference, "NEEDS_REVIEW", applied.reviewReason() == null ? "INVOICE_NEEDS_REVIEW" : applied.reviewReason()); }
      default -> { return new VworkJobViews.MarkResult(jobId, reference, "NEEDS_REVIEW", "NO_INVOICE_FOUND"); }
    }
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

  private void record(UUID entity, String jobId, UUID actor, VworkJobViews.MarkResult result) {
    try {
      tx.executeWithoutResult(status -> repository.find(entity, jobId).ifPresent(row -> repository.event(entity, row.id(), actor, "USER",
          "MARK_INVOICED", result.outcome(), null, result.reason())));
    } catch (RuntimeException failure) { log.warn("Mark as invoiced audit failed"); }
  }
  private static String safe(String code) { return code != null && code.matches("[A-Z0-9_]{1,80}") ? code : "UNEXPECTED_ERROR"; }
}
