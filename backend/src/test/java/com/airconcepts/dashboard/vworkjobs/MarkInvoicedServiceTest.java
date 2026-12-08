package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/**
 * GL-VJ-06 (AC-12, changed 8 December 2026): Mark as Invoiced processes each job on its own, marks every completed job
 * Invoiced whatever Xero shows, and never creates, approves or sends an invoice.
 */
class MarkInvoicedServiceTest {
  private final UUID entity = UUID.randomUUID(), actor = UUID.randomUUID();
  private final CurrentUser user = new CurrentUser(actor.toString(), Role.FINANCIAL_ADMIN);
  private final CompletedJobWorkflow workflow = mock(CompletedJobWorkflow.class);
  private final VworkJobNoteService notes = mock(VworkJobNoteService.class);
  private final VworkJobRepository repository = mock(VworkJobRepository.class);
  private final XeroConnectionService xero = mock(XeroConnectionService.class);
  private final MarkInvoicedService service = new MarkInvoicedService(workflow, notes, repository, xero, Tx.template(),
      Clock.fixed(JobRows.NOW, ZoneOffset.UTC));
  private final UUID noteId = UUID.randomUUID(), manualNote = UUID.randomUUID();

  private VworkJobRepository.Row job(String id, InvoicingStatus status, String vworkStatus) {
    var row = JobRows.withStatus(JobRows.completed(entity, id, status, null, null, 1), vworkStatus);
    when(repository.find(entity, id)).thenReturn(Optional.of(row));
    when(repository.lockInEntity(entity, id)).thenReturn(Optional.of(row));
    when(repository.markManuallyInvoiced(row.id(), row.version(), JobRows.NOW)).thenReturn(1);
    return row;
  }
  /** The row as the manual mark finds it under the lock, after the workflow pass. */
  private VworkJobRepository.Row locked(VworkJobRepository.Row row, InvoicingStatus status, VworkJobRepository.InvoiceFields invoice) {
    var after = new VworkJobRepository.Row(row.id(), row.entityId(), row.vworkJobId(), row.reference(), row.customerName(), row.description(),
        row.vworkStatus(), row.workerName(), row.scheduledStart(), row.completedAt(), row.deleted(), invoice, status, null, null, null, false,
        row.firstCompletedSeenAt(), null, row.fetchedAt(), null, row.version() + 1, false);
    when(repository.lockInEntity(entity, row.vworkJobId())).thenReturn(Optional.of(after));
    when(repository.markManuallyInvoiced(after.id(), after.version(), JobRows.NOW)).thenReturn(1);
    return after;
  }
  private void manualNoteDelivers(VworkJobNoteService.Outcome outcome) {
    when(notes.enqueue(eq(entity), any(), any(), any(), any(), eq(actor))).thenReturn(manualNote);
    when(notes.deliver(manualNote)).thenReturn(delivery(outcome));
  }
  private void evaluates(String id, VworkJobRepository.Row before, CompletedJobWorkflow.Kind kind, CompletedJobWorkflow.Applied applied) {
    when(workflow.run(eq(entity), eq(id), any(), eq(false))).thenReturn(Optional.of(new CompletedJobWorkflow.Evaluation(before,
        new CompletedJobWorkflow.Discovery(kind, null, null), applied)));
  }
  private CompletedJobWorkflow.Applied invoiced() { return new CompletedJobWorkflow.Applied(InvoicingStatus.INVOICED, null, List.of(noteId)); }
  private static VworkJobNoteService.Delivery delivery(VworkJobNoteService.Outcome outcome) { return new VworkJobNoteService.Delivery(outcome, null); }

  @Test void glvj06_aSentInvoiceMarksTheJobInvoicedPostsTheNoteOnceAndIsAudited() {
    var before = job("1", InvoicingStatus.INVOICE_CREATED, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.FOUND, invoiced());
    when(notes.deliver(noteId)).thenReturn(delivery(VworkJobNoteService.Outcome.POSTED));
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.selected()).isEqualTo(1);
    assertThat(summary.updated()).isEqualTo(1);
    assertThat(summary.results()).singleElement().satisfies(result -> assertThat(result.outcome()).isEqualTo("UPDATED"));
    verify(repository).event(entity, before.id(), actor, "USER", "MARK_INVOICED", "UPDATED", null, null);
  }

  @Test void glvj06_repeatingTheActionOnAnInvoicedJobWithItsNotePostedIsReportedAsAlreadyInvoiced() {
    var before = job("1", InvoicingStatus.INVOICED, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.FOUND, invoiced());
    when(notes.deliver(noteId)).thenReturn(delivery(VworkJobNoteService.Outcome.ALREADY_POSTED));
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.alreadyInvoiced()).isEqualTo(1);
    assertThat(summary.updated()).isZero();
  }

  @Test void glvj06_aJobInvoicedInXeroWhoseNoteWasNeverPostedIsReconciledAsUpdated() {
    var before = job("1", InvoicingStatus.INVOICED, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.FOUND, invoiced());
    when(notes.deliver(noteId)).thenReturn(delivery(VworkJobNoteService.Outcome.POSTED));
    assertThat(service.markInvoiced(user, entity, List.of("1")).updated()).isEqualTo(1);
  }

  @Test void glvj06_aJobWithADraftInvoiceIsMarkedInvoicedManuallyAndItsNumberIsNotedInVwork() {
    var before = job("1", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.FOUND, new CompletedJobWorkflow.Applied(InvoicingStatus.INVOICE_CREATED, null, List.of()));
    var draft = JobRows.invoice(UUID.randomUUID(), UUID.randomUUID(), "DRAFT", false, "REFERENCE_MATCH");
    var after = locked(before, InvoicingStatus.INVOICE_CREATED, draft);
    manualNoteDelivers(VworkJobNoteService.Outcome.POSTED);
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.updated()).isEqualTo(1);
    assertThat(summary.results().getFirst().reason()).isEqualTo("MARKED_MANUALLY");
    verify(repository).markManuallyInvoiced(after.id(), after.version(), JobRows.NOW);
    verify(repository).event(entity, after.id(), actor, "USER", "INVOICING_STATUS_CHANGED", "MARKED_INVOICED_MANUALLY", "INVOICE_CREATED", "INVOICED");
    verify(notes).enqueue(entity, after.id(), VworkJobNoteService.Kind.INVOICED, draft.id(), VworkJobNoteService.body(draft.number()), actor);
    verify(notes).deliver(manualNote);
  }

  @Test void glvj06_noInvoiceAmbiguousOrVoidedJobsAreMarkedInvoicedManuallyWithTheGenericVworkNote() {
    var none = job("1", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    evaluates("1", none, CompletedJobWorkflow.Kind.NONE, new CompletedJobWorkflow.Applied(InvoicingStatus.READY_TO_INVOICE, null, List.of()));
    var ambiguous = job("2", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    evaluates("2", ambiguous, CompletedJobWorkflow.Kind.AMBIGUOUS, new CompletedJobWorkflow.Applied(InvoicingStatus.NEEDS_REVIEW, "INVOICE_MULTIPLE_MATCHES", List.of()));
    var voided = job("3", InvoicingStatus.INVOICED, "COMPLETED");
    evaluates("3", voided, CompletedJobWorkflow.Kind.FOUND, new CompletedJobWorkflow.Applied(InvoicingStatus.NEEDS_REVIEW, "INVOICE_VOIDED", List.of()));
    locked(voided, InvoicingStatus.NEEDS_REVIEW, JobRows.invoice(UUID.randomUUID(), UUID.randomUUID(), "VOIDED", true, "MANUAL"));
    manualNoteDelivers(VworkJobNoteService.Outcome.POSTED);
    var summary = service.markInvoiced(user, entity, List.of("1", "2", "3"));
    assertThat(summary.updated()).isEqualTo(3);
    assertThat(summary.needsReview()).isZero();
    assertThat(summary.results()).extracting(VworkJobViews.MarkResult::reason).containsOnly("MARKED_MANUALLY");
    // No invoice, or only a voided one: the note names no invoice.
    verify(notes, times(3)).enqueue(eq(entity), any(), eq(VworkJobNoteService.Kind.MARKED_INVOICED), isNull(),
        eq(VworkJobNoteService.manualBody()), eq(actor));
    verify(repository, times(3)).markManuallyInvoiced(any(), anyInt(), eq(JobRows.NOW));
  }

  @Test void glvj06_aJobXeroCannotCheckIsStillMarkedInvoicedManually() {
    var before = job("1", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    when(workflow.run(eq(entity), eq("1"), any(), eq(false))).thenReturn(Optional.of(new CompletedJobWorkflow.Evaluation(before,
        new CompletedJobWorkflow.Discovery(CompletedJobWorkflow.Kind.UNAVAILABLE, null, "XERO_NOT_CONNECTED"), null)));
    manualNoteDelivers(VworkJobNoteService.Outcome.POSTED);
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.updated()).isEqualTo(1);
    assertThat(summary.results().getFirst().reason()).isEqualTo("MARKED_MANUALLY");
  }

  @Test void glvj06_repeatingTheActionOnAManuallyMarkedJobIsAlreadyInvoicedWithoutXeroOrASecondNote() {
    var manual = JobRows.manuallyInvoiced(JobRows.completed(entity, "1", InvoicingStatus.READY_TO_INVOICE, null, null, 1));
    when(repository.find(entity, "1")).thenReturn(Optional.of(manual));
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.alreadyInvoiced()).isEqualTo(1);
    verifyNoInteractions(workflow, notes, xero);
    verify(repository, never()).markManuallyInvoiced(any(), anyInt(), any());
  }

  @Test void glvj06_aManualMarkWhoseNoteFailsKeepsTheInvoicedStatusAndReportsTheNote() {
    var before = job("1", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.NONE, new CompletedJobWorkflow.Applied(InvoicingStatus.READY_TO_INVOICE, null, List.of()));
    manualNoteDelivers(VworkJobNoteService.Outcome.FAILED);
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.failed()).isEqualTo(1);
    assertThat(summary.results().getFirst().reason()).isEqualTo("NOTE_FAILED");
    verify(repository).markManuallyInvoiced(before.id(), before.version(), JobRows.NOW);
  }

  @Test void glvj06_aManualMarkThatLosesARaceIsReportedAsChangedAndQueuesNoNote() {
    var before = job("1", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.NONE, new CompletedJobWorkflow.Applied(InvoicingStatus.READY_TO_INVOICE, null, List.of()));
    when(repository.markManuallyInvoiced(before.id(), before.version(), JobRows.NOW)).thenReturn(0);
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.failed()).isEqualTo(1);
    assertThat(summary.results().getFirst().reason()).isEqualTo("VWORK_JOB_CHANGED");
    verifyNoInteractions(notes);
  }

  @Test void glvj06_aConcurrentChangeDuringInvoiceDiscoveryIsNotOverwrittenByManualMarking() {
    var before = job("1", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.FOUND, null);
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.results().getFirst().reason()).isEqualTo("VWORK_JOB_CHANGED");
    verify(repository, never()).markManuallyInvoiced(any(), anyInt(), any());
    verifyNoInteractions(notes);
  }

  @Test void glvj06_aJobClosedAsNoInvoiceNeededAfterTheCheckIsNotMarkedManually() {
    var before = job("1", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    when(workflow.run(eq(entity), eq("1"), any(), eq(false))).thenReturn(Optional.empty());
    locked(before, InvoicingStatus.NO_INVOICE_NEEDED, null);
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.results().getFirst().reason()).isEqualTo("NO_INVOICE_NEEDED");
    verify(repository, never()).markManuallyInvoiced(any(), anyInt(), any());
  }

  @Test void glvj06_aJobThatIsNotCompletedNoInvoiceNeededOrMissingFailsWithItsReason() {
    job("1", InvoicingStatus.NOT_COMPLETED, "STARTED");
    job("2", InvoicingStatus.NO_INVOICE_NEEDED, "COMPLETED");
    when(repository.find(entity, "3")).thenReturn(Optional.empty());
    var summary = service.markInvoiced(user, entity, List.of("1", "2", "3"));
    assertThat(summary.failed()).isEqualTo(3);
    assertThat(summary.results()).extracting(VworkJobViews.MarkResult::reason).containsExactly("JOB_NOT_COMPLETED", "NO_INVOICE_NEEDED", "JOB_NOT_FOUND");
    verifyNoInteractions(workflow, notes);
  }

  @Test void glvj06_aFailedNoteKeepsTheInvoicedStatusButReportsTheFailureForRetry() {
    var before = job("1", InvoicingStatus.INVOICE_CREATED, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.FOUND, invoiced());
    when(notes.deliver(noteId)).thenReturn(new VworkJobNoteService.Delivery(VworkJobNoteService.Outcome.FAILED, "VWORK_PROVIDER_FAILED"));
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.failed()).isEqualTo(1);
    assertThat(summary.results().getFirst().reason()).isEqualTo("NOTE_FAILED");
  }

  @Test void glvj06_anUnknownNoteOutcomeIsAlsoReportedForRetryAndNeverAsSuccess() {
    var before = job("1", InvoicingStatus.INVOICE_CREATED, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.FOUND, invoiced());
    when(notes.deliver(noteId)).thenReturn(new VworkJobNoteService.Delivery(VworkJobNoteService.Outcome.UNKNOWN, "VWORK_UNAVAILABLE"));
    assertThat(service.markInvoiced(user, entity, List.of("1")).failed()).isEqualTo(1);
  }

  @Test void glvj06_aNoteWaitingForAnotherDeliveryWorkerStillMarksTheJobInvoiced() {
    var before = job("1", InvoicingStatus.INVOICE_CREATED, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.FOUND, invoiced());
    when(notes.deliver(noteId)).thenReturn(delivery(VworkJobNoteService.Outcome.WAITING));
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.updated()).isEqualTo(1);
    assertThat(summary.results().getFirst().reason()).isEqualTo("NOTE_PENDING");
  }

  @Test void glvj06_oneJobFailingNeverStopsTheOthersAndTheSummaryCountsEveryOutcome() {
    var ok = job("1", InvoicingStatus.INVOICE_CREATED, "COMPLETED");
    evaluates("1", ok, CompletedJobWorkflow.Kind.FOUND, invoiced());
    job("2", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    when(workflow.run(eq(entity), eq("2"), any(), eq(false))).thenThrow(new IllegalStateException("database down"));
    var draft = job("3", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    evaluates("3", draft, CompletedJobWorkflow.Kind.FOUND, new CompletedJobWorkflow.Applied(InvoicingStatus.INVOICE_CREATED, null, List.of()));
    manualNoteDelivers(VworkJobNoteService.Outcome.POSTED);
    var already = job("4", InvoicingStatus.INVOICED, "COMPLETED");
    var second = UUID.randomUUID();
    when(workflow.run(eq(entity), eq("4"), any(), eq(false))).thenReturn(Optional.of(new CompletedJobWorkflow.Evaluation(already,
        new CompletedJobWorkflow.Discovery(CompletedJobWorkflow.Kind.FOUND, null, null), new CompletedJobWorkflow.Applied(InvoicingStatus.INVOICED, null, List.of(second)))));
    when(notes.deliver(noteId)).thenReturn(delivery(VworkJobNoteService.Outcome.POSTED));
    when(notes.deliver(second)).thenReturn(delivery(VworkJobNoteService.Outcome.ALREADY_POSTED));
    var summary = service.markInvoiced(user, entity, List.of("1", "2", "3", "4"));
    assertThat(summary.selected()).isEqualTo(4);
    assertThat(summary.updated()).isEqualTo(2);
    assertThat(summary.failed()).isEqualTo(1);
    assertThat(summary.needsReview()).isZero();
    assertThat(summary.alreadyInvoiced()).isEqualTo(1);
    assertThat(summary.results()).extracting(VworkJobViews.MarkResult::outcome).containsExactly("UPDATED", "FAILED", "UPDATED", "ALREADY_INVOICED");
    assertThat(summary.results().get(1).reason()).isEqualTo("UNEXPECTED_ERROR");
    verify(repository, times(4)).event(eq(entity), any(), eq(actor), eq("USER"), eq("MARK_INVOICED"), anyString(), any(), any());
  }

  @Test void glvj06_aProviderFailureReasonIsReportedWithoutExposingItsMessage() {
    job("1", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    when(workflow.run(eq(entity), eq("1"), any(), eq(false))).thenThrow(new ApiFailure(org.springframework.http.HttpStatus.CONFLICT, "XERO_RECONNECT_REQUIRED", "secret detail"));
    var summary = service.markInvoiced(user, entity, List.of("1"));
    assertThat(summary.results().getFirst().reason()).isEqualTo("XERO_RECONNECT_REQUIRED");
  }

  @Test void glvj06_duplicateSelectionsAreProcessedOnce() {
    var before = job("1", InvoicingStatus.INVOICE_CREATED, "COMPLETED");
    evaluates("1", before, CompletedJobWorkflow.Kind.FOUND, invoiced());
    when(notes.deliver(noteId)).thenReturn(delivery(VworkJobNoteService.Outcome.POSTED));
    var summary = service.markInvoiced(user, entity, List.of("1", "1", "1"));
    assertThat(summary.selected()).isEqualTo(1);
    verify(workflow, times(1)).run(eq(entity), eq("1"), any(), eq(false));
  }

  @Test void glvj06_xeroAccessIsResolvedForTheActingUserAndEntityOnly() {
    var before = job("1", InvoicingStatus.READY_TO_INVOICE, "COMPLETED");
    var access = new TenantAccess(entity, UUID.randomUUID(), UUID.randomUUID(), "t", Set.of());
    when(xero.authorisedAccess(user, entity)).thenReturn(access);
    when(workflow.run(eq(entity), eq("1"), any(), eq(false))).thenAnswer(call -> {
      Supplier<TenantAccess> supplier = call.getArgument(2);
      assertThat(supplier.get()).isSameAs(access);
      return Optional.of(new CompletedJobWorkflow.Evaluation(before, new CompletedJobWorkflow.Discovery(CompletedJobWorkflow.Kind.NONE, null, null),
          new CompletedJobWorkflow.Applied(InvoicingStatus.READY_TO_INVOICE, null, List.of())));
    });
    service.markInvoiced(user, entity, List.of("1"));
    verify(xero).authorisedAccess(user, entity);
  }

  @Test void glvj06_onlyAuthorisedUsersMayMarkAndTheSelectionIsBounded() {
    for (var role : new Role[]{Role.STANDARD_USER, null})
      assertThatThrownBy(() -> service.markInvoiced(new CurrentUser(actor.toString(), role), entity, List.of("1"))).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.markInvoiced(new CurrentUser("not-a-uuid", Role.DIRECTOR), entity, List.of("1"))).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.markInvoiced(user, entity, List.of())).isInstanceOf(ApiFailure.class);
    assertThatThrownBy(() -> service.markInvoiced(user, entity, null)).isInstanceOf(ApiFailure.class);
    var many = new ArrayList<String>();
    for (int i = 0; i < 101; i++) many.add(Integer.toString(i));
    assertThatThrownBy(() -> service.markInvoiced(user, entity, many)).isInstanceOf(ApiFailure.class);
    assertThatThrownBy(() -> service.markInvoiced(user, entity, List.of("1; drop table"))).isInstanceOf(ApiFailure.class);
    verifyNoInteractions(workflow, notes);
  }

  @Test void glvj06_aJobInAnotherEntityIsNeverTouched() {
    when(repository.find(entity, "99")).thenReturn(Optional.empty());
    var summary = service.markInvoiced(user, entity, List.of("99"));
    assertThat(summary.results().getFirst().reason()).isEqualTo("JOB_NOT_FOUND");
    verify(repository, never()).find(argThat(other -> !other.equals(entity)), any());
  }
}
