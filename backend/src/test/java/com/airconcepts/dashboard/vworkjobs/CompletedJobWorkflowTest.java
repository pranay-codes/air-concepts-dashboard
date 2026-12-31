package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import com.airconcepts.dashboard.xero.XeroInvoiceClient;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

/** GL-VJ-04, GL-VJ-05 and GL-VJ-07: what the workflow decides for a completed job, with or without a quote. */
class CompletedJobWorkflowTest {
  private final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID(), admin = UUID.randomUUID(), noteId = UUID.randomUUID();
  private final VworkJobRepository repository = mock(VworkJobRepository.class);
  private final InvoiceGateway gateway = mock(InvoiceGateway.class);
  private final XeroConnectionService xero = mock(XeroConnectionService.class);
  private final VworkJobNoteService notes = mock(VworkJobNoteService.class);
  private final TenantAccess access = new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic", Set.of("accounting.invoices.read"));
  private final CompletedJobWorkflow workflow = new CompletedJobWorkflow(repository, gateway, xero, notes, Tx.template(),
      Clock.fixed(JobRows.NOW, ZoneOffset.UTC));

  private VworkJobRepository.Row row(InvoicingStatus status, UUID owner, VworkJobRepository.InvoiceFields invoice) {
    var row = JobRows.completed(entity, "55", status, owner, invoice, 3);
    when(repository.find(entity, "55")).thenReturn(Optional.of(row));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(row));
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.unlinkedInvoiceIds(row.id())).thenReturn(Set.of());
    when(repository.activeFinancialAdmin(entity)).thenReturn(Optional.of(admin));
    when(repository.apply(eq(row.id()), eq(3), any())).thenReturn(1);
    when(xero.systemAccess(entity)).thenReturn(access);
    when(gateway.available()).thenReturn(true);
    when(notes.enqueue(any(), any(), any(), any(), any(), any())).thenReturn(noteId);
    return row;
  }
  private XeroInvoiceClient.WorkflowInvoice invoice(InvoiceStatus status, boolean sent) {
    return new XeroInvoiceClient.WorkflowInvoice(UUID.randomUUID(), "INV-001234", status, BigDecimal.TEN, BigDecimal.TEN, null, sent, "J-55",
        UUID.randomUUID(), LocalDate.of(2026, 12, 2));
  }
  private VworkJobRepository.Change change(VworkJobRepository.Row row) {
    var captor = ArgumentCaptor.forClass(VworkJobRepository.Change.class);
    verify(repository).apply(eq(row.id()), eq(3), captor.capture());
    return captor.getValue();
  }
  private void found(XeroInvoiceClient.WorkflowInvoice... matches) {
    when(gateway.find(eq(access), any(), any())).thenReturn(new InvoiceGateway.Search(List.of(matches), true));
  }

  @Test void fr02_aBookingNamedAfterItsRequestIsNotMatchedToTheRequestsOtherInvoices() {
    var row = spy(row(InvoicingStatus.NOT_COMPLETED, null, null));
    doReturn("SR-0021").when(row).reference();
    when(repository.find(entity, "55")).thenReturn(Optional.of(row));
    when(repository.bookedWork(entity, row.id())).thenReturn(Optional.of(
        new VworkJobRepository.BookedWork("SR-0021", UUID.randomUUID(), UUID.randomUUID(), "No cooling", "12 Queen Street")));
    found();
    workflow.evaluate(entity, "55");
    verify(gateway).find(access, "vWork job 55", null);
  }

  @Test void glvj06_aJobMarkedInvoicedManuallyIsNeverRevertedByALaterCheck() {
    var manual = JobRows.manuallyInvoiced(row(InvoicingStatus.READY_TO_INVOICE, admin, null));
    when(repository.find(entity, "55")).thenReturn(Optional.of(manual));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(manual));
    found();
    assertThat(workflow.evaluate(entity, "55")).isEmpty();
    verify(repository, never()).apply(any(), anyInt(), any());
    verify(repository, never()).touchInvoiceCheck(any(), any());
    verifyNoInteractions(gateway, notes);
  }

  @Test void glvj04_aCompletedJobWithNoInvoiceIsReadyToInvoiceAssignedToTheFinancialAdminWithOneEmail() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    found();
    var applied = workflow.evaluate(entity, "55").orElseThrow();
    assertThat(applied.status()).isEqualTo(InvoicingStatus.READY_TO_INVOICE);
    var change = change(row);
    assertThat(change.status()).isEqualTo(InvoicingStatus.READY_TO_INVOICE);
    assertThat(change.ownerId()).isEqualTo(admin);
    assertThat(change.invoice()).isNull();
    verify(repository).enqueueNotification(entity, row.id(), admin);
    verify(repository).event(entity, row.id(), null, "SYSTEM", "OWNER_ASSIGNED", "ASSIGNED", null, admin.toString());
  }

  @Test void glvj12_ac1_theDetailedEvaluationReportsThatAJobHasJustBecomeReadyToInvoice() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    found();
    var evaluation = workflow.evaluateDetailed(entity, "55").orElseThrow();
    assertThat(evaluation.before()).isEqualTo(row);
    assertThat(evaluation.applied().status()).isEqualTo(InvoicingStatus.READY_TO_INVOICE);
    assertThat(CompletedJobWorkflow.becameReady(evaluation)).isTrue();
  }

  @Test void glvj12_ac1_aJobAlreadyReadyOrOneXeroCouldNotCheckHasNotJustBecomeReady() {
    row(InvoicingStatus.READY_TO_INVOICE, admin, null);
    found();
    assertThat(CompletedJobWorkflow.becameReady(workflow.evaluateDetailed(entity, "55").orElseThrow())).isFalse();
    var fresh = row(InvoicingStatus.NOT_COMPLETED, null, null);
    when(gateway.available()).thenReturn(false);
    var unavailable = workflow.evaluateDetailed(entity, "55").orElseThrow();
    assertThat(unavailable.applied().status()).isEqualTo(InvoicingStatus.READY_TO_INVOICE);
    assertThat(CompletedJobWorkflow.becameReady(unavailable)).isFalse();
    var historic = new CompletedJobWorkflow.Evaluation(JobRows.historic(fresh),
        new CompletedJobWorkflow.Discovery(CompletedJobWorkflow.Kind.NONE, null, null),
        new CompletedJobWorkflow.Applied(InvoicingStatus.READY_TO_INVOICE, null, List.of()));
    assertThat(CompletedJobWorkflow.becameReady(historic)).isFalse();
    assertThat(CompletedJobWorkflow.becameReady(null)).isFalse();
  }

  @Test void glvj04_aRepeatedEvaluationAssignsNobodyAndQueuesNoSecondEmail() {
    var row = row(InvoicingStatus.READY_TO_INVOICE, admin, null);
    found();
    workflow.evaluate(entity, "55");
    verify(repository, never()).enqueueNotification(any(), any(), any());
    verify(repository, never()).event(any(), any(), any(), any(), eq("OWNER_ASSIGNED"), any(), any(), any());
    verify(repository, never()).event(any(), any(), any(), any(), eq("INVOICING_STATUS_CHANGED"), any(), any(), any());
    assertThat(change(row).ownerId()).isEqualTo(admin);
  }

  @Test void glvj04_aJobWithoutAQuoteStillSearchesXeroByItsVworkReference() {
    row(InvoicingStatus.NOT_COMPLETED, null, null);
    found();
    workflow.evaluate(entity, "55");
    verify(gateway).find(access, "J-55", null);
  }

  @Test void glvj04_aJobWithNeitherAReferenceNorAQuoteIsSearchedByAStableVworkPhrase() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    var noReference = new VworkJobRepository.Row(row.id(), entity, "55", null, null, null, "COMPLETED", null, null, row.completedAt(), false,
        null, InvoicingStatus.NOT_COMPLETED, null, null, null, false, row.firstCompletedSeenAt(), null, row.fetchedAt(), null, 3, false);
    when(repository.find(entity, "55")).thenReturn(Optional.of(noReference));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(noReference));
    found();
    workflow.evaluate(entity, "55");
    verify(gateway).find(access, "vWork job 55", null);
  }

  @Test void glvj04_aLinkedQuotesNumberIsSearchedToo() {
    row(InvoicingStatus.NOT_COMPLETED, null, null);
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.of(new VworkJobRepository.QuoteLink(UUID.randomUUID(), UUID.randomUUID(), "Q-77",
        "ACCEPTED", "JOB_CREATED", null, "Customer", "J-55")));
    found();
    workflow.evaluate(entity, "55");
    verify(gateway).find(access, "J-55", "Q-77");
  }

  @Test void glvj04_historicJobsAreAssignedWithoutAnEmail() {
    var row = JobRows.historic(row(InvoicingStatus.NOT_COMPLETED, null, null));
    when(repository.find(entity, "55")).thenReturn(Optional.of(row));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(row));
    when(repository.apply(eq(row.id()), eq(3), any())).thenReturn(1);
    found();
    workflow.evaluate(entity, "55");
    assertThat(change(row).ownerId()).isEqualTo(admin);
    verify(repository, never()).enqueueNotification(any(), any(), any());
  }

  @Test void glvj04_withNoActiveFinancialAdminTheJobIsUnassignedAndFlaggedWithoutAnEmail() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    when(repository.activeFinancialAdmin(entity)).thenReturn(Optional.empty());
    found();
    workflow.evaluate(entity, "55");
    var change = change(row);
    assertThat(change.ownerId()).isNull();
    assertThat(change.reviewReason()).isEqualTo("NO_FINANCIAL_ADMIN");
    verify(repository, never()).enqueueNotification(any(), any(), any());
  }

  @Test void glvj04_anExistingDraftInvoiceIsLinkedAndTheActionBecomesReviewAndSend() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    var draft = invoice(InvoiceStatus.DRAFT, false);
    found(draft);
    var applied = workflow.evaluate(entity, "55").orElseThrow();
    assertThat(applied.status()).isEqualTo(InvoicingStatus.INVOICE_CREATED);
    var change = change(row);
    assertThat(change.invoice().id()).isEqualTo(draft.id());
    assertThat(change.invoice().origin()).isEqualTo("REFERENCE_MATCH");
    assertThat(change.invoice().tenantId()).isEqualTo(tenant);
    assertThat(change.ownerId()).isEqualTo(admin);
    verify(repository, never()).enqueueNotification(any(), any(), any());
    verifyNoInteractions(notes);
  }

  @Test void glvj04_anAuthorisedButUnsentInvoiceIsStillWaitingToBeSent() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    found(invoice(InvoiceStatus.AUTHORISED, false));
    assertThat(workflow.evaluate(entity, "55").orElseThrow().status()).isEqualTo(InvoicingStatus.INVOICE_CREATED);
    assertThat(change(row).ownerId()).isEqualTo(admin);
  }

  @Test void glvj07_aSentInvoiceInvoicesTheJobClearsTheActionAndQueuesTheInvoicedNote() {
    var row = row(InvoicingStatus.INVOICE_CREATED, admin, null);
    var sent = invoice(InvoiceStatus.AUTHORISED, true);
    found(sent);
    var applied = workflow.evaluate(entity, "55").orElseThrow();
    assertThat(applied.status()).isEqualTo(InvoicingStatus.INVOICED);
    var change = change(row);
    assertThat(change.ownerId()).isNull();
    assertThat(change.invoicedAt()).isEqualTo(JobRows.NOW);
    verify(notes).enqueue(entity, row.id(), VworkJobNoteService.Kind.INVOICED, sent.id(), "invoice - INV-001234", null);
    verify(notes).deliver(noteId);
  }

  @Test void glvj07_aPaidInvoiceCountsAsInvoiced() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    found(invoice(InvoiceStatus.PAID, false));
    assertThat(workflow.evaluate(entity, "55").orElseThrow().status()).isEqualTo(InvoicingStatus.INVOICED);
    assertThat(change(row).invoicedAt()).isNotNull();
  }

  @Test void glvj07_aLinkedInvoiceIsReadByIdAndItsSentStateMovesTheJob() {
    var held = JobRows.invoice(UUID.randomUUID(), tenant, "AUTHORISED", false, "REFERENCE_MATCH");
    var row = row(InvoicingStatus.INVOICE_CREATED, admin, held);
    when(gateway.read(access, held.id())).thenReturn(new XeroInvoiceClient.WorkflowInvoice(held.id(), "INV-9", InvoiceStatus.AUTHORISED,
        BigDecimal.TEN, BigDecimal.ZERO, null, true, "J-55", UUID.randomUUID(), LocalDate.of(2026, 12, 2)));
    assertThat(workflow.evaluate(entity, "55").orElseThrow().status()).isEqualTo(InvoicingStatus.INVOICED);
    verify(gateway, never()).find(any(), any(), any());
    assertThat(change(row).invoice().sent()).isTrue();
  }

  @Test void glvj07_aVoidedInvoiceFlagsTheJobForReviewAndKeepsTheLink() {
    var held = JobRows.invoice(UUID.randomUUID(), tenant, "AUTHORISED", true, "REFERENCE_MATCH");
    var row = row(InvoicingStatus.INVOICED, null, held);
    when(gateway.read(access, held.id())).thenReturn(new XeroInvoiceClient.WorkflowInvoice(held.id(), "INV-9", InvoiceStatus.VOIDED,
        BigDecimal.TEN, BigDecimal.ZERO, null, true, "J-55", null, null));
    var applied = workflow.evaluate(entity, "55").orElseThrow();
    assertThat(applied.status()).isEqualTo(InvoicingStatus.NEEDS_REVIEW);
    assertThat(applied.reviewReason()).isEqualTo("INVOICE_VOIDED");
    var change = change(row);
    assertThat(change.invoice().id()).isEqualTo(held.id());
    assertThat(change.ownerId()).isEqualTo(admin);
    verify(repository).event(entity, row.id(), null, "SYSTEM", "INVOICING_STATUS_CHANGED", "NEEDS_REVIEW", "INVOICED", "NEEDS_REVIEW");
  }

  @Test void glvj07_anInvoiceDeletedInXeroFlagsTheJobForReview() {
    var held = JobRows.invoice(UUID.randomUUID(), tenant, "DRAFT", false, "DASHBOARD_DRAFT");
    var row = row(InvoicingStatus.INVOICE_CREATED, admin, held);
    when(gateway.read(access, held.id())).thenThrow(new ProviderFailure("XERO_DOCUMENT_UNAVAILABLE", "gone", 404, null));
    var applied = workflow.evaluate(entity, "55").orElseThrow();
    assertThat(applied.status()).isEqualTo(InvoicingStatus.NEEDS_REVIEW);
    assertThat(applied.reviewReason()).isEqualTo("INVOICE_DELETED");
    assertThat(change(row).invoice().id()).isEqualTo(held.id());
  }

  @Test void glvj07_aXeroOutageDuringARecheckLeavesAnInvoicedJobUnchanged() {
    var held = JobRows.invoice(UUID.randomUUID(), tenant, "AUTHORISED", true, "REFERENCE_MATCH");
    var row = row(InvoicingStatus.INVOICED, null, held);
    when(gateway.read(access, held.id())).thenThrow(new ProviderFailure("XERO_UNAVAILABLE", "down", 503, null));
    workflow.evaluate(entity, "55");
    verify(repository, never()).apply(eq(row.id()), anyInt(), any());
  }

  @Test void glvj04_twoMatchingInvoicesAreNeverLinkedAndNeedReview() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    found(invoice(InvoiceStatus.DRAFT, false), invoice(InvoiceStatus.AUTHORISED, true));
    var applied = workflow.evaluate(entity, "55").orElseThrow();
    assertThat(applied.status()).isEqualTo(InvoicingStatus.NEEDS_REVIEW);
    assertThat(applied.reviewReason()).isEqualTo("INVOICE_MULTIPLE_MATCHES");
    assertThat(change(row).invoice()).isNull();
  }

  @Test void glvj04_anInvoiceForADifferentContactThanTheQuoteIsIgnored() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    var quoteContact = UUID.randomUUID();
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.of(new VworkJobRepository.QuoteLink(UUID.randomUUID(), UUID.randomUUID(), "Q-77",
        "ACCEPTED", "JOB_CREATED", quoteContact, "Customer", "J-55")));
    found(invoice(InvoiceStatus.DRAFT, false));
    assertThat(workflow.evaluate(entity, "55").orElseThrow().status()).isEqualTo(InvoicingStatus.READY_TO_INVOICE);
    assertThat(change(row).invoice()).isNull();
  }

  @Test void glvj07_anInvoiceAPersonUnlinkedAsWrongIsNotOfferedAgain() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    var wrong = invoice(InvoiceStatus.DRAFT, false);
    when(repository.unlinkedInvoiceIds(row.id())).thenReturn(Set.of(wrong.id()));
    found(wrong);
    assertThat(workflow.evaluate(entity, "55").orElseThrow().status()).isEqualTo(InvoicingStatus.READY_TO_INVOICE);
  }

  @Test void glvj01_anInvoiceAnotherJobAlreadyHoldsIsNotLinkedAndNeedsReview() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    var taken = invoice(InvoiceStatus.DRAFT, false);
    when(repository.jobHoldingInvoice(entity, taken.id(), row.id())).thenReturn(Optional.of("99"));
    found(taken);
    var applied = workflow.evaluate(entity, "55").orElseThrow();
    assertThat(applied.reviewReason()).isEqualTo("INVOICE_LINKED_ELSEWHERE");
    assertThat(change(row).invoice()).isNull();
  }

  @Test void glvj01_aUniqueKeyViolationOnLinkingChangesNothing() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    found(invoice(InvoiceStatus.DRAFT, false));
    when(repository.apply(eq(row.id()), eq(3), any())).thenThrow(new DuplicateKeyException("duplicate"));
    assertThat(workflow.evaluate(entity, "55")).isEmpty();
    verify(repository, never()).event(any(), any(), any(), any(), eq("INVOICING_STATUS_CHANGED"), any(), any(), any());
  }

  @Test void glvj05_anIncompleteSearchNeverMeansNoInvoiceButTheJobStillReachesTheQueueFlagged() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    when(gateway.find(eq(access), any(), any())).thenReturn(new InvoiceGateway.Search(List.of(), false));
    var applied = workflow.evaluate(entity, "55").orElseThrow();
    assertThat(applied.status()).isEqualTo(InvoicingStatus.READY_TO_INVOICE);
    assertThat(applied.reviewReason()).isEqualTo("INVOICE_CHECK_UNAVAILABLE");
    // Never checked, so the recheck picks it up again.
    assertThat(change(row).checkedAt()).isNull();
  }

  @Test void glvj05_aFailedSearchOnAJobAlreadyInTheQueueChangesNothing() {
    var row = row(InvoicingStatus.READY_TO_INVOICE, admin, null);
    when(gateway.find(eq(access), any(), any())).thenThrow(new ProviderFailure("XERO_RATE_LIMITED", "limited", 429, 60));
    assertThat(workflow.evaluate(entity, "55")).isEmpty();
    verify(repository, never()).apply(eq(row.id()), anyInt(), any());
  }

  @Test void glStatus09_aFailedCheckRecordsItsTimeSoTheJobCannotBlockTheQueue() {
    var row = row(InvoicingStatus.READY_TO_INVOICE, admin, null);
    when(gateway.find(eq(access), any(), any())).thenThrow(new ProviderFailure("XERO_UNAVAILABLE", "down", 503, null));
    workflow.evaluate(entity, "55");
    verify(repository).touchInvoiceCheck(row.id(), JobRows.NOW);
    verify(repository, never()).apply(eq(row.id()), anyInt(), any());
  }

  @Test void glvj04_aEntityWithoutAXeroConnectionStillQueuesTheJobWithAReason() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    when(xero.systemAccess(entity)).thenThrow(new com.airconcepts.dashboard.web.ApiFailure(org.springframework.http.HttpStatus.CONFLICT, "XERO_NOT_CONNECTED", "x"));
    assertThat(workflow.evaluate(entity, "55").orElseThrow().reviewReason()).isEqualTo("XERO_NOT_CONNECTED");
    assertThat(change(row).ownerId()).isEqualTo(admin);
  }

  @Test void glvj04_aDisabledInvoiceProviderIsReportedAsUnavailableNotAsNoInvoice() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    when(gateway.available()).thenReturn(false);
    assertThat(workflow.evaluate(entity, "55").orElseThrow().reviewReason()).isEqualTo("INVOICE_CHECK_UNAVAILABLE");
    verify(gateway, never()).find(any(), any(), any());
  }

  @Test void glvj09_aJobChangedSinceItWasReadIsLeftForTheNextPassNotOverwritten() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    var newer = JobRows.completed(entity, "55", InvoicingStatus.NOT_COMPLETED, null, null, 4);
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(newer));
    found();
    assertThat(workflow.evaluate(entity, "55")).isEmpty();
    verify(repository, never()).apply(any(), anyInt(), any());
  }

  @Test void glvj04_aJobNoLongerCompletedLeavesTheQueueWhenNoInvoiceExists() {
    var row = JobRows.withStatus(row(InvoicingStatus.READY_TO_INVOICE, admin, null), "STARTED");
    when(repository.find(entity, "55")).thenReturn(Optional.of(row));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(row));
    var applied = workflow.evaluate(entity, "55").orElseThrow();
    assertThat(applied.status()).isEqualTo(InvoicingStatus.NOT_COMPLETED);
    assertThat(change(row).ownerId()).isNull();
    verifyNoInteractions(gateway);
  }

  @Test void glvj07_aJobWithAnInvoiceIsNeverResetWhenItsVworkStatusMovesBack() {
    var held = JobRows.invoice(UUID.randomUUID(), tenant, "AUTHORISED", true, "MANUAL");
    var row = JobRows.withStatus(row(InvoicingStatus.INVOICED, null, held), "STARTED");
    when(repository.find(entity, "55")).thenReturn(Optional.of(row));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(row));
    workflow.evaluate(entity, "55");
    verify(repository, never()).apply(any(), anyInt(), any());
  }

  @Test void glvj07_aJobMarkedNoInvoiceNeededIsNeverChased() {
    row(InvoicingStatus.NO_INVOICE_NEEDED, null, null);
    assertThat(workflow.evaluate(entity, "55")).isEmpty();
    verifyNoInteractions(gateway);
    verify(repository, never()).apply(any(), anyInt(), any());
  }

  @Test void glvj03_theVworkStatusIsNeverWrittenByTheWorkflow() {
    var row = row(InvoicingStatus.NOT_COMPLETED, null, null);
    found(invoice(InvoiceStatus.AUTHORISED, true));
    workflow.evaluate(entity, "55");
    verify(repository, never()).updateObserved(any(), anyInt(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any());
    assertThat(change(row)).isNotNull();
  }

  @Test void glvj04_aDeletedJobIsIgnored() {
    var deleted = new VworkJobRepository.Row(UUID.randomUUID(), entity, "55", null, null, null, "COMPLETED", null, null, null, true, null,
        InvoicingStatus.READY_TO_INVOICE, null, null, null, false, null, null, JobRows.NOW, null, 1, false);
    when(repository.find(entity, "55")).thenReturn(Optional.of(deleted));
    assertThat(workflow.evaluate(entity, "55")).isEmpty();
  }
}
