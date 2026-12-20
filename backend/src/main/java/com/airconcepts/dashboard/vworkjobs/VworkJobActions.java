package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.WorkItemRepository;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * GL-VJ-01, GL-VJ-05, GL-VJ-07: the Financial Admin's manual controls on a vWork job: link, unlink or correct its one Xero
 * invoice, mark that no invoice is needed, reassign it, and refresh it. The invoice is always verified through the entity's
 * own Xero organisation, and a job holds at most one invoice that no other job holds.
 */
@Service
public class VworkJobActions {
  private static final Logger log = LoggerFactory.getLogger(VworkJobActions.class);
  private final VworkJobRepository repository;
  private final WorkItemRepository staff;
  private final com.airconcepts.dashboard.workitems.operations.InvoiceGateway gateway;
  private final XeroConnectionService xero;
  private final CompletedJobWorkflow workflow;
  private final VworkJobNoteService notes;
  private final VworkJobRefresh refresh;
  private final TransactionTemplate tx;
  private final Clock clock;
  public VworkJobActions(VworkJobRepository repository, WorkItemRepository staff,
      com.airconcepts.dashboard.workitems.operations.InvoiceGateway gateway, XeroConnectionService xero, CompletedJobWorkflow workflow,
      VworkJobNoteService notes, VworkJobRefresh refresh, TransactionTemplate tx, Clock clock) {
    this.repository = repository; this.staff = staff; this.gateway = gateway; this.xero = xero; this.workflow = workflow;
    this.notes = notes; this.refresh = refresh; this.tx = tx; this.clock = clock;
  }

  /** Links an existing Xero invoice, for example one made directly in Xero that could not be matched by reference. */
  public void linkQuote(CurrentUser user, UUID entity, String jobId, int version, UUID itemId) {
    UUID actor = finance(user);
    try {
      tx.executeWithoutResult(status -> {
        repository.lockJob(jobId);
        var row = repository.lockInEntity(entity, jobId).orElseThrow(VworkJobActions::notFound);
        if (row.version() != version) throw changed();
        if (row.deleted() || repository.quoteFor(entity, jobId).isPresent())
          throw new ApiFailure(HttpStatus.CONFLICT, "QUOTE_ALREADY_LINKED", "This job already has a quote or is unavailable.");
        if (repository.attachQuote(entity, jobId, itemId) != 1)
          throw new ApiFailure(HttpStatus.CONFLICT, "QUOTE_NOT_LINKABLE", "This quote is unavailable or already linked. Refresh and try again.");
        if (repository.bumpVersion(row.id(), version) != 1) throw changed();
        repository.event(entity, row.id(), actor, "USER", "QUOTE_LINKED", "MANUAL", null, itemId.toString());
      });
    } catch (DuplicateKeyException duplicate) {
      throw new ApiFailure(HttpStatus.CONFLICT, "QUOTE_NOT_LINKABLE", "This job or quote is already linked.");
    }
  }

  public void linkInvoice(CurrentUser user, UUID entity, String jobId, int version, UUID invoiceId) {
    UUID actor = finance(user);
    var snapshot = tx.execute(status -> repository.find(entity, jobId)).orElseThrow(VworkJobActions::notFound);
    if (snapshot.version() != version) throw changed();
    if (!snapshot.completed()) throw new ApiFailure(HttpStatus.CONFLICT, "JOB_NOT_COMPLETED", "Only a completed vWork job can be linked to an invoice.");
    if (snapshot.hasInvoice()) throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_ALREADY_LINKED", "This job already has an invoice. Unlink it first.");
    TenantAccess access = xero.authorisedAccess(user, entity);
    var invoice = readInvoice(access, invoiceId);
    var quote = tx.execute(status -> repository.quoteFor(entity, jobId)).orElse(null);
    if (quote != null && quote.contactId() != null && invoice.contactId() != null && !quote.contactId().equals(invoice.contactId()))
      throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_CONTACT_MISMATCH", "This invoice is for a different Xero contact than the job's quote.");
    if (invoice.status() == com.airconcepts.dashboard.invoices.InvoiceStatus.VOIDED || invoice.status() == com.airconcepts.dashboard.invoices.InvoiceStatus.DELETED)
      throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_NOT_LINKABLE", "A voided or deleted invoice cannot be linked.");
    var found = new CompletedJobWorkflow.Discovery(CompletedJobWorkflow.Kind.FOUND,
        CompletedJobWorkflow.fields(invoice, "MANUAL", access), null);
    var applied = new CompletedJobWorkflow.Applied[1];
    try {
      tx.executeWithoutResult(status -> {
        repository.lockJob(jobId);
        var row = repository.lockInEntity(entity, jobId).orElseThrow(VworkJobActions::notFound);
        if (row.version() != version || row.hasInvoice()) throw changed();
        if (repository.jobHoldingInvoice(entity, invoiceId, row.id()).isPresent())
          throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_LINKED_ELSEWHERE", "This invoice is already linked to another vWork job.");
        applied[0] = workflow.apply(entity, jobId, row.version(), found);
        if (applied[0] == null) throw changed();
        repository.event(entity, row.id(), actor, "USER", "INVOICE_LINKED", "MANUAL", null, invoiceId.toString());
        var noteKind = CompletedJobWorkflow.isSent(invoice.sentToContact(), invoice.status())
            ? VworkJobNoteService.Kind.INVOICED : VworkJobNoteService.Kind.DRAFT_CREATED;
        applied[0] = new CompletedJobWorkflow.Applied(applied[0].status(), applied[0].reviewReason(),
            append(applied[0].notes(), notes.enqueue(entity, row.id(), noteKind, invoice.id(),
                VworkJobNoteService.body(invoice.number()), actor)));
      });
    } catch (DuplicateKeyException duplicate) {
      throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_LINKED_ELSEWHERE", "This invoice is already linked to another vWork job.");
    }
    deliver(applied[0].notes());
  }

  /** Removes the invoice link as wrong. The invoice is not offered for this job again, and the history is kept. */
  public void unlinkInvoice(CurrentUser user, UUID entity, String jobId, int version, String reason) {
    UUID actor = finance(user);
    String why = reason(reason);
    tx.executeWithoutResult(status -> {
      repository.lockJob(jobId);
      var row = repository.lockInEntity(entity, jobId).orElseThrow(VworkJobActions::notFound);
      if (row.version() != version) throw changed();
      if (!row.hasInvoice()) throw new ApiFailure(HttpStatus.CONFLICT, "NO_INVOICE_LINKED", "This job has no linked invoice.");
      UUID owner = row.ownerId() != null ? row.ownerId() : repository.activeFinancialAdmin(entity).orElse(null);
      var next = row.completed() ? InvoicingStatus.READY_TO_INVOICE : InvoicingStatus.NOT_COMPLETED;
      var change = new VworkJobRepository.Change(next, owner == null && row.completed() ? "NO_FINANCIAL_ADMIN" : null, null,
          next == InvoicingStatus.READY_TO_INVOICE ? owner : null, null, null, clock.instant());
      if (repository.apply(row.id(), row.version(), change) != 1) throw changed();
      repository.event(entity, row.id(), actor, "USER", "INVOICE_UNLINKED", "RECORDED",
          row.invoice().id().toString(), row.invoice().id().toString(), why);
      repository.event(entity, row.id(), actor, "USER", "INVOICING_STATUS_CHANGED", next.name(), row.invoicing().name(), next.name());
    });
  }

  public void markNoInvoiceNeeded(CurrentUser user, UUID entity, String jobId, int version, String reason) {
    UUID actor = finance(user);
    String why = reason(reason);
    tx.executeWithoutResult(status -> {
      repository.lockJob(jobId);
      var row = repository.lockInEntity(entity, jobId).orElseThrow(VworkJobActions::notFound);
      if (row.version() != version) throw changed();
      if (!row.completed()) throw new ApiFailure(HttpStatus.CONFLICT, "JOB_NOT_COMPLETED", "Only a completed vWork job can be closed without an invoice.");
      if (row.hasInvoice()) throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_ALREADY_LINKED", "Unlink the invoice before closing this job without one.");
      var change = new VworkJobRepository.Change(InvoicingStatus.NO_INVOICE_NEEDED, null, why, null, null, null, clock.instant());
      if (repository.apply(row.id(), row.version(), change) != 1) throw changed();
      repository.event(entity, row.id(), actor, "USER", "NO_INVOICE_NEEDED", "RECORDED", row.invoicing().name(), "NO_INVOICE_NEEDED");
    });
  }

  /** Puts a job closed as needing no invoice back into the finance queue. */
  public void reopenInvoicing(CurrentUser user, UUID entity, String jobId, int version) {
    UUID actor = finance(user);
    tx.executeWithoutResult(status -> {
      repository.lockJob(jobId);
      var row = repository.lockInEntity(entity, jobId).orElseThrow(VworkJobActions::notFound);
      if (row.version() != version) throw changed();
      if (row.invoicing() != InvoicingStatus.NO_INVOICE_NEEDED) throw new ApiFailure(HttpStatus.CONFLICT, "STATUS_ACTION_NOT_ALLOWED", "This job is not closed as needing no invoice.");
      var change = new VworkJobRepository.Change(InvoicingStatus.NOT_COMPLETED, null, null, null, null, null, null);
      if (repository.apply(row.id(), row.version(), change) != 1) throw changed();
      repository.event(entity, row.id(), actor, "USER", "INVOICING_REOPENED", "RECORDED", "NO_INVOICE_NEEDED", "NOT_COMPLETED");
    });
    workflow.evaluate(entity, jobId);
  }

  /** Reassigns the outstanding action to another active Director or Financial Admin, or leaves it unassigned. */
  public void assign(CurrentUser user, UUID entity, String jobId, int version, UUID owner) {
    UUID actor = finance(user);
    tx.executeWithoutResult(status -> {
      repository.lockJob(jobId);
      staff.lockActor(actor).orElseThrow(() -> new AccessDeniedException("Active user access is required."));
      var row = repository.lockInEntity(entity, jobId).orElseThrow(VworkJobActions::notFound);
      if (row.version() != version) throw changed();
      if (!row.invoicing().outstanding()) throw new ApiFailure(HttpStatus.CONFLICT, "STATUS_ACTION_NOT_ALLOWED", "This job has no outstanding action to assign.");
      if (owner != null && !staff.isAssignableOwner(owner)) throw new ApiFailure(HttpStatus.CONFLICT, "OWNER_UNAVAILABLE", "Choose an active Director or Financial Admin.");
      if (Objects.equals(owner, row.ownerId())) return;
      if (repository.setOwner(row.id(), row.version(), owner) != 1) throw changed();
      repository.event(entity, row.id(), actor, "USER", "OWNER_CHANGED", "RECORDED",
          row.ownerId() == null ? null : row.ownerId().toString(), owner == null ? null : owner.toString());
    });
  }

  /** Reads the job from vWork and Xero again now, so the page shows the latest of both. */
  public void refreshNow(CurrentUser user, UUID entity, String jobId) {
    finance(user);
    tx.execute(status -> repository.find(entity, jobId)).orElseThrow(VworkJobActions::notFound);
    var result = refresh.refresh(entity, jobId, VworkJobSink.Source.SYNC);
    if (result == VworkJobRefresh.Result.OTHER_ENTITY || result == VworkJobRefresh.Result.UNMAPPED)
      throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_JOB_UNMAPPED", "This job is no longer in a vWork group mapped to this entity.");
    if (result == VworkJobRefresh.Result.OTHER_ENVIRONMENT)
      throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_JOB_OTHER_ENVIRONMENT",
          "This vWork job belongs to the other environment, so it was not refreshed.");
    if (result == VworkJobRefresh.Result.REFRESHED) {
      try { workflow.evaluate(entity, jobId); } catch (RuntimeException failure) { log.warn("Refresh evaluation deferred"); }
    }
  }

  public void retryNote(CurrentUser user, UUID entity, String jobId, UUID noteId) {
    finance(user);
    var row = tx.execute(status -> repository.find(entity, jobId)).orElseThrow(VworkJobActions::notFound);
    var result = notes.retry(entity, noteId);
    if (result.outcome() == VworkJobNoteService.Outcome.NOT_FOUND || row == null)
      throw new ApiFailure(HttpStatus.NOT_FOUND, "NOTE_NOT_FOUND", "This note is unavailable.");
    if (result.outcome() == VworkJobNoteService.Outcome.FAILED || result.outcome() == VworkJobNoteService.Outcome.UNKNOWN)
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_NOTE_FAILED", "vWork did not accept the note yet. It will be retried.");
  }

  private com.airconcepts.dashboard.xero.XeroInvoiceClient.WorkflowInvoice readInvoice(TenantAccess access, UUID invoiceId) {
    try { return gateway.read(access, invoiceId); }
    catch (com.airconcepts.dashboard.web.ProviderFailure failure) {
      if ("XERO_DOCUMENT_UNAVAILABLE".equals(failure.code()))
        throw new ApiFailure(HttpStatus.NOT_FOUND, "INVOICE_NOT_FOUND", "That sales invoice was not found in this entity's Xero organisation.");
      throw failure;
    }
  }
  private void deliver(List<UUID> ids) {
    for (UUID id : new ArrayList<>(ids)) {
      try { notes.deliver(id); } catch (RuntimeException failure) { log.warn("vWork note delivery deferred"); }
    }
  }
  private static List<UUID> append(List<UUID> ids, UUID id) {
    var result = new ArrayList<>(ids);
    if (!result.contains(id)) result.add(id);
    return List.copyOf(result);
  }
  private static UUID finance(CurrentUser user) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN);
    try { return UUID.fromString(user.subject()); }
    catch (IllegalArgumentException | NullPointerException invalid) { throw new AccessDeniedException("Active user access is required."); }
  }
  private static String reason(String text) {
    if (text == null || text.isBlank() || text.strip().length() > 500)
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "REASON_REQUIRED", "Enter a reason of 1 to 500 characters.");
    return text.strip();
  }
  private static ApiFailure notFound() { return new ApiFailure(HttpStatus.NOT_FOUND, "VWORK_JOB_NOT_FOUND", "This vWork job is unavailable."); }
  private static ApiFailure changed() { return new ApiFailure(HttpStatus.CONFLICT, "VWORK_JOB_CHANGED", "This job changed. Refresh and try again."); }
}
