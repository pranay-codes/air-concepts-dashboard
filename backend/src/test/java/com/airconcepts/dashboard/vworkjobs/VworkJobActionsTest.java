package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.WorkItemRepository;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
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
import org.springframework.security.access.AccessDeniedException;

/** GL-VJ-01, GL-VJ-07: link, correct or remove the one invoice, record why, and keep every relationship in the audit trail. */
class VworkJobActionsTest {
  private final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID(), actor = UUID.randomUUID(), admin = UUID.randomUUID(), invoiceId = UUID.randomUUID();
  private final VworkJobRepository repository = mock(VworkJobRepository.class);
  private final WorkItemRepository staff = mock(WorkItemRepository.class);
  private final InvoiceGateway gateway = mock(InvoiceGateway.class);
  private final XeroConnectionService xero = mock(XeroConnectionService.class);
  private final CompletedJobWorkflow workflow = mock(CompletedJobWorkflow.class);
  private final VworkJobNoteService notes = mock(VworkJobNoteService.class);
  private final VworkJobRefresh refresh = mock(VworkJobRefresh.class);
  private final CurrentUser user = new CurrentUser(actor.toString(), Role.FINANCIAL_ADMIN);
  private final TenantAccess access = new TenantAccess(entity, tenant, UUID.randomUUID(), "t", Set.of("accounting.invoices.read"));
  private final VworkJobActions actions = new VworkJobActions(repository, staff, gateway, xero, workflow, notes, refresh, Tx.template(),
      Clock.fixed(JobRows.NOW, ZoneOffset.UTC));
  private VworkJobRepository.Row row;

  private void job(InvoicingStatus status, VworkJobRepository.InvoiceFields invoice) {
    row = JobRows.completed(entity, "55", status, null, invoice, 3);
    when(repository.find(entity, "55")).thenReturn(Optional.of(row));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(row));
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.activeFinancialAdmin(entity)).thenReturn(Optional.of(admin));
    when(repository.apply(eq(row.id()), eq(3), any())).thenReturn(1);
    when(repository.setOwner(eq(row.id()), eq(3), any())).thenReturn(1);
    when(xero.authorisedAccess(user, entity)).thenReturn(access);
    when(staff.lockActor(actor)).thenReturn(Optional.of(Role.FINANCIAL_ADMIN));
    when(workflow.apply(eq(entity), eq("55"), eq(3), any())).thenReturn(new CompletedJobWorkflow.Applied(InvoicingStatus.INVOICE_CREATED, null, List.of()));
    lenient().when(notes.enqueue(any(), any(), any(), any(), anyString(), any())).thenAnswer(call -> UUID.randomUUID());
  }
  private XeroInvoiceClient.WorkflowInvoice xeroInvoice(InvoiceStatus status, UUID contact) {
    return xeroInvoice(status, contact, false);
  }

  @Test void glvj13_linkingAQuoteRequiresAnUnlinkedJobAndRecordsTheActor() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    var item = UUID.randomUUID();
    when(repository.attachQuote(entity, "55", item)).thenReturn(1);
    when(repository.bumpVersion(row.id(), 3)).thenReturn(1);
    actions.linkQuote(user, entity, "55", 3, item);
    verify(repository).event(entity, row.id(), actor, "USER", "QUOTE_LINKED", "MANUAL", null, item.toString());
  }

  @Test void glvj13_rejectsUnavailableQuoteAndStaleJob() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    var item = UUID.randomUUID();
    assertThatThrownBy(() -> actions.linkQuote(user, entity, "55", 3, item))
        .isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.code()).isEqualTo("QUOTE_NOT_LINKABLE"));
    assertThatThrownBy(() -> actions.linkQuote(user, entity, "55", 2, item))
        .isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.code()).isEqualTo("VWORK_JOB_CHANGED"));
    verify(repository, never()).event(eq(entity), eq(row.id()), eq(actor), eq("USER"), eq("QUOTE_LINKED"), any(), any(), any());
  }

  @Test void glvj13_rejectsNonFinanceUsersAndJobsWithExistingQuotes() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    var item = UUID.randomUUID();
    assertThatThrownBy(() -> actions.linkQuote(new CurrentUser(actor.toString(), Role.STANDARD_USER), entity, "55", 3, item))
        .isInstanceOf(AccessDeniedException.class);
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.of(new VworkJobRepository.QuoteLink(
        UUID.randomUUID(), UUID.randomUUID(), "QU-1", "ACCEPTED", "JOB_CREATED", null, "Customer", "55")));
    assertThatThrownBy(() -> actions.linkQuote(user, entity, "55", 3, item))
        .isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.code()).isEqualTo("QUOTE_ALREADY_LINKED"));
    verify(repository, never()).attachQuote(any(), any(), any());
  }
  private XeroInvoiceClient.WorkflowInvoice xeroInvoice(InvoiceStatus status, UUID contact, boolean sent) {
    return new XeroInvoiceClient.WorkflowInvoice(invoiceId, "INV-5", status, BigDecimal.TEN, BigDecimal.TEN, null, sent, "J-55", contact, LocalDate.of(2026, 12, 2));
  }

  @Test void glvj07_aSalesInvoiceFromTheEntitysOwnXeroOrganisationIsLinkedAndAudited() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    var note = UUID.randomUUID();
    when(gateway.read(access, invoiceId)).thenReturn(xeroInvoice(InvoiceStatus.DRAFT, null));
    when(notes.enqueue(entity, row.id(), VworkJobNoteService.Kind.DRAFT_CREATED, invoiceId, "invoice - INV-5", actor)).thenReturn(note);
    actions.linkInvoice(user, entity, "55", 3, invoiceId);
    var captor = ArgumentCaptor.forClass(CompletedJobWorkflow.Discovery.class);
    verify(workflow).apply(eq(entity), eq("55"), eq(3), captor.capture());
    assertThat(captor.getValue().invoice().origin()).isEqualTo("MANUAL");
    assertThat(captor.getValue().invoice().tenantId()).isEqualTo(tenant);
    verify(repository).event(entity, row.id(), actor, "USER", "INVOICE_LINKED", "MANUAL", null, invoiceId.toString());
    verify(notes).enqueue(entity, row.id(), VworkJobNoteService.Kind.DRAFT_CREATED, invoiceId, "invoice - INV-5", actor);
    verify(notes).deliver(note);
  }

  @Test void glvj07_aSentInvoiceLinkedByHandQueuesTheInvoicedNoteThroughTheSameService() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    var note = UUID.randomUUID();
    when(gateway.read(access, invoiceId)).thenReturn(xeroInvoice(InvoiceStatus.AUTHORISED, null, true));
    when(workflow.apply(eq(entity), eq("55"), eq(3), any())).thenReturn(new CompletedJobWorkflow.Applied(InvoicingStatus.INVOICED, null, List.of(note)));
    when(notes.enqueue(entity, row.id(), VworkJobNoteService.Kind.INVOICED, invoiceId, "invoice - INV-5", actor)).thenReturn(note);
    actions.linkInvoice(user, entity, "55", 3, invoiceId);
    verify(notes).enqueue(entity, row.id(), VworkJobNoteService.Kind.INVOICED, invoiceId, "invoice - INV-5", actor);
    verify(notes).deliver(note);
  }

  @Test void glvj01_anInvoiceThatBelongsToAnotherJobOrAnotherEntityCannotBeLinked() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    when(gateway.read(access, invoiceId)).thenReturn(xeroInvoice(InvoiceStatus.DRAFT, null));
    when(repository.jobHoldingInvoice(entity, invoiceId, row.id())).thenReturn(Optional.of("99"));
    assertThatThrownBy(() -> actions.linkInvoice(user, entity, "55", 3, invoiceId)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("INVOICE_LINKED_ELSEWHERE"));
    when(gateway.read(access, invoiceId)).thenThrow(new ProviderFailure("XERO_DOCUMENT_UNAVAILABLE", "x", 404, null));
    assertThatThrownBy(() -> actions.linkInvoice(user, entity, "55", 3, invoiceId)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("INVOICE_NOT_FOUND"));
    verify(workflow, never()).apply(any(), any(), anyInt(), any());
    verifyNoInteractions(notes);
  }

  @Test void glvj01_aJobHoldsOnlyOneInvoiceSoALinkNeedsTheOldOneUnlinkedFirst() {
    job(InvoicingStatus.INVOICE_CREATED, JobRows.invoice(UUID.randomUUID(), tenant, "DRAFT", false, "MANUAL"));
    assertThatThrownBy(() -> actions.linkInvoice(user, entity, "55", 3, invoiceId)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("INVOICE_ALREADY_LINKED"));
    verifyNoInteractions(gateway);
  }

  @Test void glvj07_voidedDeletedOrWrongContactInvoicesAndStaleVersionsAreRefused() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    for (var status : new InvoiceStatus[]{InvoiceStatus.VOIDED, InvoiceStatus.DELETED}) {
      when(gateway.read(access, invoiceId)).thenReturn(xeroInvoice(status, null));
      assertThatThrownBy(() -> actions.linkInvoice(user, entity, "55", 3, invoiceId)).isInstanceOfSatisfying(ApiFailure.class,
          failure -> assertThat(failure.code()).isEqualTo("INVOICE_NOT_LINKABLE"));
    }
    var quoteContact = UUID.randomUUID();
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.of(new VworkJobRepository.QuoteLink(UUID.randomUUID(), UUID.randomUUID(), "Q-1",
        "ACCEPTED", "JOB_CREATED", quoteContact, "Customer", "J-55")));
    when(gateway.read(access, invoiceId)).thenReturn(xeroInvoice(InvoiceStatus.DRAFT, UUID.randomUUID()));
    assertThatThrownBy(() -> actions.linkInvoice(user, entity, "55", 3, invoiceId)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("INVOICE_CONTACT_MISMATCH"));
    assertThatThrownBy(() -> actions.linkInvoice(user, entity, "55", 2, invoiceId)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_JOB_CHANGED"));
  }

  @Test void glvj07_onlyACompletedJobCanBeLinked() {
    job(InvoicingStatus.NOT_COMPLETED, null);
    when(repository.find(entity, "55")).thenReturn(Optional.of(JobRows.withStatus(row, "STARTED")));
    assertThatThrownBy(() -> actions.linkInvoice(user, entity, "55", 3, invoiceId)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("JOB_NOT_COMPLETED"));
  }

  @Test void glvj07_removingAWrongLinkReturnsTheJobToReadyToInvoiceKeepsTheNoteAndRecordsWhy() {
    var held = JobRows.invoice(invoiceId, tenant, "DRAFT", false, "REFERENCE_MATCH");
    job(InvoicingStatus.INVOICE_CREATED, held);
    actions.unlinkInvoice(user, entity, "55", 3, "  Linked to the wrong customer  ");
    var captor = ArgumentCaptor.forClass(VworkJobRepository.Change.class);
    verify(repository).apply(eq(row.id()), eq(3), captor.capture());
    assertThat(captor.getValue().status()).isEqualTo(InvoicingStatus.READY_TO_INVOICE);
    assertThat(captor.getValue().invoice()).isNull();
    assertThat(captor.getValue().ownerId()).isEqualTo(admin);
    verify(repository).event(entity, row.id(), actor, "USER", "INVOICE_UNLINKED", "RECORDED", invoiceId.toString(), invoiceId.toString(),
        "Linked to the wrong customer");
    verifyNoInteractions(notes);
  }

  @Test void glvj07_unlinkNeedsAReasonAnInvoiceAndTheCurrentVersion() {
    job(InvoicingStatus.INVOICE_CREATED, JobRows.invoice(invoiceId, tenant, "DRAFT", false, "MANUAL"));
    for (var reason : new String[]{null, " ", "x".repeat(501)})
      assertThatThrownBy(() -> actions.unlinkInvoice(user, entity, "55", 3, reason)).isInstanceOfSatisfying(ApiFailure.class,
          failure -> assertThat(failure.code()).isEqualTo("REASON_REQUIRED"));
    assertThatThrownBy(() -> actions.unlinkInvoice(user, entity, "55", 2, "Wrong")).isInstanceOf(ApiFailure.class);
    job(InvoicingStatus.READY_TO_INVOICE, null);
    assertThatThrownBy(() -> actions.unlinkInvoice(user, entity, "55", 3, "Wrong")).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("NO_INVOICE_LINKED"));
    verify(repository, never()).apply(any(), anyInt(), any());
  }

  @Test void glvj07_correctingALinkIsAnUnlinkFollowedByALink() {
    var held = JobRows.invoice(UUID.randomUUID(), tenant, "DRAFT", false, "REFERENCE_MATCH");
    job(InvoicingStatus.INVOICE_CREATED, held);
    actions.unlinkInvoice(user, entity, "55", 3, "Wrong invoice");
    job(InvoicingStatus.READY_TO_INVOICE, null);
    when(gateway.read(access, invoiceId)).thenReturn(xeroInvoice(InvoiceStatus.DRAFT, null));
    actions.linkInvoice(user, entity, "55", 3, invoiceId);
    verify(workflow).apply(eq(entity), eq("55"), eq(3), any());
  }

  @Test void glvj07_closingAJobWithNoInvoiceNeededRecordsTheReasonAndClearsTheAssignee() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    actions.markNoInvoiceNeeded(user, entity, "55", 3, "Warranty work");
    var captor = ArgumentCaptor.forClass(VworkJobRepository.Change.class);
    verify(repository).apply(eq(row.id()), eq(3), captor.capture());
    assertThat(captor.getValue().status()).isEqualTo(InvoicingStatus.NO_INVOICE_NEEDED);
    assertThat(captor.getValue().noInvoiceReason()).isEqualTo("Warranty work");
    assertThat(captor.getValue().ownerId()).isNull();
  }

  @Test void glvj07_aJobWithAnInvoiceOrNotCompletedCannotBeClosedWithoutOne() {
    job(InvoicingStatus.INVOICE_CREATED, JobRows.invoice(invoiceId, tenant, "DRAFT", false, "MANUAL"));
    assertThatThrownBy(() -> actions.markNoInvoiceNeeded(user, entity, "55", 3, "x")).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("INVOICE_ALREADY_LINKED"));
    job(InvoicingStatus.NOT_COMPLETED, null);
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(JobRows.withStatus(row, "STARTED")));
    assertThatThrownBy(() -> actions.markNoInvoiceNeeded(user, entity, "55", 3, "x")).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("JOB_NOT_COMPLETED"));
  }

  @Test void glvj07_aJobClosedAsNoInvoiceNeededCanBeReopenedIntoTheQueue() {
    job(InvoicingStatus.NO_INVOICE_NEEDED, null);
    actions.reopenInvoicing(user, entity, "55", 3);
    var captor = ArgumentCaptor.forClass(VworkJobRepository.Change.class);
    verify(repository).apply(eq(row.id()), eq(3), captor.capture());
    assertThat(captor.getValue().status()).isEqualTo(InvoicingStatus.NOT_COMPLETED);
    verify(workflow).evaluate(entity, "55");
    job(InvoicingStatus.READY_TO_INVOICE, null);
    assertThatThrownBy(() -> actions.reopenInvoicing(user, entity, "55", 3)).isInstanceOf(ApiFailure.class);
  }

  @Test void glvj08_theActionCanBeReassignedOnlyToAnActiveDirectorOrFinancialAdmin() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    var other = UUID.randomUUID();
    when(staff.isAssignableOwner(other)).thenReturn(true);
    actions.assign(user, entity, "55", 3, other);
    verify(repository).setOwner(row.id(), 3, other);
    verify(repository).event(entity, row.id(), actor, "USER", "OWNER_CHANGED", "RECORDED", null, other.toString());
    var inactive = UUID.randomUUID();
    when(staff.isAssignableOwner(inactive)).thenReturn(false);
    assertThatThrownBy(() -> actions.assign(user, entity, "55", 3, inactive)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("OWNER_UNAVAILABLE"));
    actions.assign(user, entity, "55", 3, null);
  }

  @Test void glvj08_aJobWithNothingOutstandingHasNoAssigneeToChange() {
    job(InvoicingStatus.INVOICED, JobRows.invoice(invoiceId, tenant, "AUTHORISED", true, "MANUAL"));
    assertThatThrownBy(() -> actions.assign(user, entity, "55", 3, admin)).isInstanceOf(ApiFailure.class);
  }

  @Test void glvj07_everyManualActionNeedsAFinanceRoleAndNeverReachesOtherEntitiesJobs() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    var standard = new CurrentUser(actor.toString(), Role.STANDARD_USER);
    assertThatThrownBy(() -> actions.linkInvoice(standard, entity, "55", 3, invoiceId)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> actions.unlinkInvoice(standard, entity, "55", 3, "x")).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> actions.markNoInvoiceNeeded(standard, entity, "55", 3, "x")).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> actions.assign(standard, entity, "55", 3, null)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> actions.refreshNow(standard, entity, "55")).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> actions.retryNote(standard, entity, "55", UUID.randomUUID())).isInstanceOf(AccessDeniedException.class);
    var otherEntity = UUID.randomUUID();
    when(repository.find(otherEntity, "55")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> actions.linkInvoice(user, otherEntity, "55", 3, invoiceId)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_JOB_NOT_FOUND"));
    verifyNoInteractions(gateway);
  }

  @Test void glvj03_refreshReadsVworkAgainAndThenRunsTheWorkflow() {
    job(InvoicingStatus.READY_TO_INVOICE, null);
    when(refresh.refresh(entity, "55", VworkJobSink.Source.SYNC)).thenReturn(VworkJobRefresh.Result.REFRESHED);
    actions.refreshNow(user, entity, "55");
    verify(workflow).evaluate(entity, "55");
    when(refresh.refresh(entity, "55", VworkJobSink.Source.SYNC)).thenReturn(VworkJobRefresh.Result.OTHER_ENTITY);
    assertThatThrownBy(() -> actions.refreshNow(user, entity, "55")).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_JOB_UNMAPPED"));
  }

  @Test void glvj06_retryingANoteReportsEachOutcomeWithoutRecreatingAnything() {
    job(InvoicingStatus.INVOICED, JobRows.invoice(invoiceId, tenant, "AUTHORISED", true, "MANUAL"));
    var note = UUID.randomUUID();
    when(notes.retry(entity, note)).thenReturn(new VworkJobNoteService.Delivery(VworkJobNoteService.Outcome.POSTED, null));
    actions.retryNote(user, entity, "55", note);
    when(notes.retry(entity, note)).thenReturn(new VworkJobNoteService.Delivery(VworkJobNoteService.Outcome.FAILED, "X"));
    assertThatThrownBy(() -> actions.retryNote(user, entity, "55", note)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_NOTE_FAILED"));
    when(notes.retry(entity, note)).thenReturn(new VworkJobNoteService.Delivery(VworkJobNoteService.Outcome.NOT_FOUND, null));
    assertThatThrownBy(() -> actions.retryNote(user, entity, "55", note)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("NOTE_NOT_FOUND"));
    verifyNoInteractions(gateway);
  }
}
