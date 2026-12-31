package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.WorkItemRepository;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.xero.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;

/** GL-VJ-05: a user creates, or links, the draft invoice; Xero is searched first and nothing is created blindly. */
class VworkJobInvoiceServiceTest {
  private final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID(), actor = UUID.randomUUID(), operation = UUID.randomUUID();
  private final UUID quoteId = UUID.randomUUID(), contact = UUID.randomUUID();
  private final VworkJobRepository repository = mock(VworkJobRepository.class);
  private final VworkJobOperationRepository operations = mock(VworkJobOperationRepository.class);
  private final WorkItemRepository staff = mock(WorkItemRepository.class);
  private final InvoiceGateway gateway = mock(InvoiceGateway.class);
  private final XeroConnectionService xero = mock(XeroConnectionService.class);
  private final XeroQuoteClient quotes = mock(XeroQuoteClient.class);
  private final XeroContactClient contacts = mock(XeroContactClient.class);
  private final CompletedJobWorkflow workflow = mock(CompletedJobWorkflow.class);
  private final VworkJobNoteService notes = mock(VworkJobNoteService.class);
  private final JobSheetRepository sheets = mock(JobSheetRepository.class);
  private final com.airconcepts.dashboard.security.ModulePermissionService permissions = mock(com.airconcepts.dashboard.security.ModulePermissionService.class);
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-02T01:00:00Z"), ZoneOffset.UTC);
  private final TenantAccess access = new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic",
      Set.of("accounting.invoices.read", "accounting.invoices", "accounting.contacts.read"));
  private final CurrentUser user = new CurrentUser(actor.toString(), Role.FINANCIAL_ADMIN);
  private final VworkJobInvoiceService service = new VworkJobInvoiceService(repository, operations, staff, gateway, xero, quotes, contacts,
      workflow, notes, sheets, Tx.template(), clock, permissions);
  private VworkJobRepository.Row job;

  private void job(InvoicingStatus status, boolean quote) {
    job = JobRows.completed(entity, "55", status, null, null, 3);
    when(repository.find(entity, "55")).thenReturn(Optional.of(job));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(job));
    when(repository.quoteFor(entity, "55")).thenReturn(quote ? Optional.of(new VworkJobRepository.QuoteLink(UUID.randomUUID(), quoteId, "Q-1",
        "ACCEPTED", "JOB_CREATED", contact, "Customer", "J-55")) : Optional.empty());
    when(xero.authorisedAccess(user, entity)).thenReturn(access);
    when(gateway.available()).thenReturn(true);
    when(staff.lockActor(actor)).thenReturn(Optional.of(Role.FINANCIAL_ADMIN));
    when(operations.latest(job.id())).thenReturn(Optional.empty());
    when(operations.complete(any(), anyString(), any())).thenReturn(1);
    lenient().when(operations.markCreateConfirmed(any(), any())).thenReturn(1);
    when(workflow.apply(eq(entity), eq("55"), eq(3), any())).thenReturn(new CompletedJobWorkflow.Applied(InvoicingStatus.INVOICE_CREATED, null, List.of()));
    when(notes.enqueue(any(), any(), any(), any(), any(), any())).thenReturn(UUID.randomUUID());
    if (quote) {
      var line = new XeroQuoteClient.Line("Install", BigDecimal.ONE, BigDecimal.TEN, null, null, null, "200", "OUTPUT2", null, List.of());
      when(quotes.detail(any(), eq(quoteId))).thenReturn(new XeroQuoteClient.Quote(quoteId, "Q-1", "J-55", XeroQuoteClient.Status.ACCEPTED, contact,
          "Customer", LocalDate.of(2026, 12, 1), null, clock.instant(), BigDecimal.TEN, "NZD", "Exclusive", List.of(line)));
    }
  }
  private XeroInvoiceClient.WorkflowInvoice created(InvoiceStatus status) {
    return new XeroInvoiceClient.WorkflowInvoice(UUID.randomUUID(), "INV-001234", status, BigDecimal.TEN, BigDecimal.TEN, null, false, "J-55 / Q-1", contact,
        LocalDate.of(2026, 12, 2));
  }
  private String fingerprint() { return service.review(user, entity, "55", null).fingerprint(); }
  private void search(InvoiceGateway.Search result) { when(gateway.find(eq(access), any(), any())).thenReturn(result); }
  private VworkJobInvoiceService.Billing billing(String account) {
    return new VworkJobInvoiceService.Billing(contact, "NZD", "Exclusive",
        List.of(new VworkJobInvoiceService.BillingLine("Callout", "2", "50.00", account, "OUTPUT2")));
  }

  @Test void glvj05_reviewOfAQuoteLinkedJobBuildsTheDraftFromTheAcceptedQuote() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var review = service.review(user, entity, "55", null);
    assertThat(review.source()).isEqualTo("QUOTE");
    assertThat(review.billingRequired()).isFalse();
    assertThat(review.quoteNumber()).isEqualTo("Q-1");
    assertThat(review.reference()).isEqualTo("Q-1");
    assertThat(review.lineCount()).isEqualTo(1);
    assertThat(review.fingerprint()).matches("[0-9a-f]{64}");
    verifyNoInteractions(operations);
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj05_aJobWithoutAQuoteAsksForBillingDetailsAndInventsNothing() {
    job(InvoicingStatus.READY_TO_INVOICE, false);
    var review = service.review(user, entity, "55", null);
    assertThat(review.billingRequired()).isTrue();
    assertThat(review.fingerprint()).isNull();
    assertThat(review.total()).isNull();
    verifyNoInteractions(contacts, quotes, gateway);
  }

  @Test void glvj05_billingDetailsForAQuotelessJobAreReviewedUsingTheContactXeroConfirms() {
    job(InvoicingStatus.READY_TO_INVOICE, false);
    when(contacts.detail(access, contact)).thenReturn(new XeroContactClient.Contact(contact, "Acme Ltd", null, null, null, null, null, null));
    var review = service.review(user, entity, "55", billing("200"));
    assertThat(review.source()).isEqualTo("BILLING");
    assertThat(review.customer()).isEqualTo("Acme Ltd");
    assertThat(review.total()).isEqualTo("100.00");
    assertThat(review.reference()).isEqualTo("J-55");
  }

  @Test void glvj05_missingAccountCodeOrAmountIsRejectedNotDefaulted() {
    job(InvoicingStatus.READY_TO_INVOICE, false);
    when(contacts.detail(access, contact)).thenReturn(new XeroContactClient.Contact(contact, "Acme Ltd", null, null, null, null, null, null));
    assertThatThrownBy(() -> service.review(user, entity, "55", billing(" "))).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("INVOICE_BILLING_INCOMPLETE"));
    var noAmount = new VworkJobInvoiceService.Billing(contact, "NZD", "Exclusive", List.of(new VworkJobInvoiceService.BillingLine("x", "1", null, "200", "OUTPUT2")));
    assertThatThrownBy(() -> service.review(user, entity, "55", noAmount)).isInstanceOf(ApiFailure.class);
    var badNumber = new VworkJobInvoiceService.Billing(contact, "NZD", "Exclusive", List.of(new VworkJobInvoiceService.BillingLine("x", "one", "5", "200", "OUTPUT2")));
    assertThatThrownBy(() -> service.review(user, entity, "55", badNumber)).isInstanceOf(ApiFailure.class);
    var noLines = new VworkJobInvoiceService.Billing(contact, "NZD", "Exclusive", List.of());
    assertThatThrownBy(() -> service.review(user, entity, "55", noLines)).isInstanceOf(ApiFailure.class);
    var badBasis = new VworkJobInvoiceService.Billing(contact, "NZD", "Whatever", billing("200").lines());
    assertThatThrownBy(() -> service.review(user, entity, "55", badBasis)).isInstanceOf(ApiFailure.class);
  }

  @Test void glvj05_creatingSearchesXeroFirstThenCreatesAOneDraftAndQueuesTheDraftNote() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    search(new InvoiceGateway.Search(List.of(), true));
    var invoice = created(InvoiceStatus.DRAFT);
    when(gateway.create(eq(access), any(), any())).thenReturn(invoice);
    var result = service.create(user, entity, "55", 3, fingerprint, null);
    assertThat(result.outcome()).isEqualTo("CREATED");
    InOrder order = inOrder(operations, gateway, workflow, notes, sheets);
    order.verify(operations).reserve(any(), eq(entity), eq(job.id()), eq(1), eq("J-55"), eq(fingerprint), eq(actor));
    order.verify(gateway).find(access, "J-55", "Q-1");
    order.verify(gateway).create(eq(access), any(), any());
    order.verify(operations).complete(any(), eq("CREATED"), eq(invoice.id()));
    order.verify(workflow).apply(eq(entity), eq("55"), eq(3), any());
    order.verify(sheets).enqueue(entity, job.id(), tenant, invoice.id());
    order.verify(notes).enqueue(entity, job.id(), VworkJobNoteService.Kind.DRAFT_CREATED, invoice.id(),
        "invoice - INV-001234", actor);
    verify(notes).deliver(any());
    verify(repository).event(entity, job.id(), actor, "USER", "INVOICE_CREATED", "CREATED", null, invoice.id().toString());
  }

  @Test void aSavedXeroInvoiceIdIsRecoveredDirectlyWithoutSearchingOrCreatingAnotherInvoice() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    var invoice = created(InvoiceStatus.DRAFT);
    when(operations.latest(job.id())).thenReturn(Optional.of(
        new VworkJobOperationRepository.Op(operation, "UNKNOWN", 1, clock.instant(), invoice.id())));
    when(gateway.read(access, invoice.id())).thenReturn(invoice);
    assertThat(service.create(user, entity, "55", 3, fingerprint, null).outcome()).isEqualTo("CREATED");
    verify(sheets).enqueue(entity, job.id(), tenant, invoice.id());
    verify(gateway, never()).find(any(), any(), any());
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj05_aFailedVworkNoteDeliveryDoesNotTurnAConfirmedXeroDraftIntoAnUnknownInvoiceOutcome() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    search(new InvoiceGateway.Search(List.of(), true));
    var invoice = created(InvoiceStatus.DRAFT);
    when(gateway.create(eq(access), any(), any())).thenReturn(invoice);
    doThrow(new IllegalStateException("simulated vWork note transport failure")).when(notes).deliver(any());

    var result = service.create(user, entity, "55", 3, fingerprint, null);

    assertThat(result.outcome()).isEqualTo("CREATED");
    verify(operations).complete(any(), eq("CREATED"), eq(invoice.id()));
    verify(operations, never()).unknown(any(), any(), any());
  }

  @Test void glvj05_anExistingInvoiceIsLinkedInsteadOfCreatingAnother() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    var existing = created(InvoiceStatus.DRAFT);
    search(new InvoiceGateway.Search(List.of(existing), true));
    var result = service.create(user, entity, "55", 3, fingerprint, null);
    assertThat(result.outcome()).isEqualTo("LINKED_EXISTING");
    verify(gateway, never()).create(any(), any(), any());
    verify(operations).complete(any(), eq("LINKED_EXISTING"), eq(existing.id()));
  }

  @Test void glvj05_anInvoiceAlreadyHeldByAnotherJobIsNotReportedAsLinked() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    var existing = created(InvoiceStatus.DRAFT);
    search(new InvoiceGateway.Search(List.of(existing), true));
    when(workflow.apply(eq(entity), eq("55"), eq(3), any())).thenReturn(
        new CompletedJobWorkflow.Applied(InvoicingStatus.NEEDS_REVIEW, "INVOICE_LINKED_ELSEWHERE", List.of()));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null))
        .isInstanceOfSatisfying(ApiFailure.class, failure -> assertThat(failure.code()).isEqualTo("INVOICE_LINKED_ELSEWHERE"));
    verify(gateway, never()).create(any(), any(), any());
    verify(notes, never()).enqueue(any(), any(), any(), any(), any(), any());
  }

  @Test void glvj05_anIncompleteOrAmbiguousSearchNeverCreatesAnInvoice() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    search(new InvoiceGateway.Search(List.of(), false));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("INVOICE_LOOKUP_UNAVAILABLE"));
    search(new InvoiceGateway.Search(List.of(created(InvoiceStatus.DRAFT), created(InvoiceStatus.AUTHORISED)), true));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOf(ApiFailure.class);
    when(gateway.find(eq(access), any(), any())).thenThrow(new IllegalStateException("xero down"));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOf(ApiFailure.class);
    verify(gateway, never()).create(any(), any(), any());
    verify(operations, times(3)).fail(any(), eq("LOOKUP_UNAVAILABLE"));
  }

  @Test void glvj05_aLostResponseLeavesTheOutcomeUnknownAndNeverRetriesBlindly() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    search(new InvoiceGateway.Search(List.of(), true));
    when(gateway.create(eq(access), any(), any())).thenThrow(new com.airconcepts.dashboard.web.ProviderFailure("XERO_UNAVAILABLE", "timeout", 0, null));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("EXTERNAL_OUTCOME_UNKNOWN"));
    verify(operations).unknown(any(), eq("XERO_UNAVAILABLE"), eq(0));
    verify(operations, never()).fail(any(), any());
    verify(gateway, times(1)).create(any(), any(), any());
  }

  @Test void glvj05_aConfirmedXeroRejectionIsFailedRatherThanReportedAsAnUnknownOutcome() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    search(new InvoiceGateway.Search(List.of(), true));
    when(gateway.create(eq(access), any(), any())).thenThrow(
        new com.airconcepts.dashboard.web.ProviderFailure("XERO_INVOICE_REJECTED", "Xero rejected the invoice.", 400));

    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null))
        .isInstanceOfSatisfying(com.airconcepts.dashboard.web.ProviderFailure.class, failure -> {
          assertThat(failure.code()).isEqualTo("XERO_INVOICE_REJECTED");
          assertThat(failure.upstreamStatus()).isEqualTo(400);
        });

    verify(operations).fail(any(), eq("XERO_INVOICE_REJECTED"), eq(400));
    verify(operations, never()).unknown(any());
  }

  @Test void glvj05_aXeroValidationResponseIsVisibleAndDoesNotLeaveTheOperationUnknown() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    search(new InvoiceGateway.Search(List.of(), true));
    var rejection = new XeroInvoiceValidationFailure(List.of("EXCLUSIVE is not a valid value for LineAmountTypes"));
    when(gateway.create(eq(access), any(), any())).thenThrow(rejection);

    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null))
        .isSameAs(rejection);

    verify(operations).fail(any(), eq("XERO_INVOICE_VALIDATION_FAILED"), isNull());
    verify(operations, never()).unknown(any(), any(), any());
  }

  @Test void glvj05_anInvoiceCreatedButNotRecordedIsLeftUnknownSoTheNextAttemptLinksIt() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    search(new InvoiceGateway.Search(List.of(), true));
    when(gateway.create(eq(access), any(), any())).thenReturn(created(InvoiceStatus.DRAFT));
    when(workflow.apply(eq(entity), eq("55"), anyInt(), any())).thenReturn(null);
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("EXTERNAL_OUTCOME_UNKNOWN"));
    verify(operations).unknown(any(), eq("INVOICE_LINK_FAILED"), isNull());
  }

  @Test void glvj05_aRetryAfterAnUnknownOutcomeLinksTheInvoiceXeroAlreadyHasWithoutCreatingAgain() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    var unknown = new VworkJobOperationRepository.Op(operation, "UNKNOWN", 1, clock.instant().minusSeconds(30));
    when(operations.latest(job.id())).thenReturn(Optional.of(unknown));
    var existing = created(InvoiceStatus.DRAFT);
    search(new InvoiceGateway.Search(List.of(existing), true));
    var result = service.create(user, entity, "55", 3, fingerprint, null);
    assertThat(result.outcome()).isEqualTo("LINKED_EXISTING");
    verify(operations).complete(operation, "LINKED_EXISTING", existing.id());
    verify(operations, never()).reserve(any(), any(), any(), anyInt(), any(), any(), any());
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj05_aRetryAfterAnUnknownOutcomeThatXeroNeverSawCreatesANewAttempt() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    var unknown = new VworkJobOperationRepository.Op(operation, "UNKNOWN", 1, clock.instant().minusSeconds(30));
    var failed = new VworkJobOperationRepository.Op(operation, "FAILED", 1, clock.instant().minusSeconds(30));
    when(operations.latest(job.id())).thenReturn(Optional.of(unknown), Optional.of(failed));
    search(new InvoiceGateway.Search(List.of(), true));
    when(gateway.create(eq(access), any(), any())).thenReturn(created(InvoiceStatus.DRAFT));
    var result = service.create(user, entity, "55", 3, fingerprint, null);
    assertThat(result.outcome()).isEqualTo("CREATED");
    verify(operations).fail(operation, "NOT_FOUND_AFTER_UNKNOWN");
    verify(operations).reserve(any(), eq(entity), eq(job.id()), eq(2), anyString(), anyString(), eq(actor));
  }

  @Test void glvj05_anUnknownOutcomeCannotBeSettledWhileXeroLookupIsIncomplete() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    when(operations.latest(job.id())).thenReturn(Optional.of(new VworkJobOperationRepository.Op(operation, "UNKNOWN", 1, clock.instant())));
    search(new InvoiceGateway.Search(List.of(), false));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOf(ApiFailure.class);
    verify(gateway, never()).create(any(), any(), any());
    verify(operations, never()).fail(any(), any());
  }

  @Test void glvj05_aSecondClickWhileOneIsInProgressOrAlreadyDoneCreatesNothing() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    when(operations.latest(job.id())).thenReturn(Optional.of(new VworkJobOperationRepository.Op(operation, "PENDING", 1, clock.instant())));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("OPERATION_IN_PROGRESS"));
    when(operations.latest(job.id())).thenReturn(Optional.of(new VworkJobOperationRepository.Op(operation, "SUCCEEDED", 1, clock.instant())));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOf(ApiFailure.class);
    when(operations.latest(job.id())).thenReturn(Optional.empty());
    doThrow(new DuplicateKeyException("one active")).when(operations).reserve(any(), any(), any(), anyInt(), any(), any(), any());
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOf(ApiFailure.class);
    verify(gateway, never()).find(any(), any(), any());
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj05_aChangedJobOrAlteredReviewStopsTheCreation() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    assertThatThrownBy(() -> service.create(user, entity, "55", 2, fingerprint, null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_JOB_CHANGED"));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, "b".repeat(64), null)).isInstanceOf(ApiFailure.class);
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, "not-a-fingerprint", null)).isInstanceOf(ApiFailure.class);
    verifyNoInteractions(operations);
  }

  @Test void glvj05_creationNeedsTheInvoiceWriteScopeAndAnAvailableProvider() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    when(xero.authorisedAccess(user, entity)).thenReturn(new TenantAccess(entity, tenant, UUID.randomUUID(), "t", Set.of("accounting.invoices.read")));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOf(ApiFailure.class);
    when(gateway.available()).thenReturn(false);
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("INVOICE_CREATE_UNAVAILABLE"));
    verifyNoInteractions(operations);
  }

  @Test void glvj05_onlyDirectorsAndFinancialAdminsMayReviewOrCreate() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    for (var role : new Role[]{Role.STANDARD_USER, null}) {
      var other = new CurrentUser(actor.toString(), role);
      assertThatThrownBy(() -> service.review(other, entity, "55", null)).isInstanceOf(AccessDeniedException.class);
      assertThatThrownBy(() -> service.create(other, entity, "55", 3, "a".repeat(64), null)).isInstanceOf(AccessDeniedException.class);
      assertThatThrownBy(() -> service.contacts(other, entity, "Acme")).isInstanceOf(AccessDeniedException.class);
    }
    verifyNoInteractions(operations, gateway);
  }

  @Test void glvj05_aStaleActorIsRecheckedUnderTheLockBeforeReserving() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var fingerprint = fingerprint();
    when(staff.lockActor(actor)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOf(AccessDeniedException.class);
    when(staff.lockActor(actor)).thenReturn(Optional.of(Role.STANDARD_USER));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, fingerprint, null)).isInstanceOf(AccessDeniedException.class);
    verify(operations, never()).reserve(any(), any(), any(), anyInt(), any(), any(), any());
  }

  @Test void glvj05_onlyACompletedJobWithoutAnInvoiceThatNeedsOneCanBeInvoiced() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    when(repository.find(entity, "55")).thenReturn(Optional.of(JobRows.withStatus(job, "STARTED")));
    assertThatThrownBy(() -> service.review(user, entity, "55", null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("JOB_NOT_COMPLETED"));
    var held = JobRows.completed(entity, "55", InvoicingStatus.INVOICE_CREATED, actor, JobRows.invoice(UUID.randomUUID(), tenant, "DRAFT", false, "MANUAL"), 3);
    when(repository.find(entity, "55")).thenReturn(Optional.of(held));
    assertThatThrownBy(() -> service.review(user, entity, "55", null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("INVOICE_ALREADY_LINKED"));
    when(repository.find(entity, "55")).thenReturn(Optional.of(JobRows.completed(entity, "55", InvoicingStatus.NO_INVOICE_NEEDED, null, null, 3)));
    assertThatThrownBy(() -> service.review(user, entity, "55", null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("NO_INVOICE_NEEDED"));
    when(repository.find(entity, "55")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.review(user, entity, "55", null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_JOB_NOT_FOUND"));
  }

  @Test void glvj05_aQuoteThatIsNotAcceptedIsNotInvoiced() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.of(new VworkJobRepository.QuoteLink(UUID.randomUUID(), quoteId, "Q-1", "SENT",
        "JOB_CREATED", contact, "Customer", "J-55")));
    assertThatThrownBy(() -> service.review(user, entity, "55", null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("QUOTE_NOT_ACCEPTED"));
  }

  @Test void glvj05_aQuoteChangedInXeroSinceItWasLinkedStopsTheDraft() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    var line = new XeroQuoteClient.Line("Install", BigDecimal.ONE, BigDecimal.TEN, null, null, null, "200", "OUTPUT2", null, List.of());
    when(quotes.detail(access, quoteId)).thenReturn(new XeroQuoteClient.Quote(quoteId, "Q-99", "J-55", XeroQuoteClient.Status.ACCEPTED, contact,
        "Customer", LocalDate.of(2026, 12, 1), null, clock.instant(), BigDecimal.TEN, "NZD", "Exclusive", List.of(line)));
    assertThatThrownBy(() -> service.review(user, entity, "55", null)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_JOB_CHANGED"));
  }

  @Test void glvj05_aQuotelessJobIsCreatedFromTheConfirmedBillingDetails() {
    job(InvoicingStatus.READY_TO_INVOICE, false);
    when(contacts.detail(access, contact)).thenReturn(new XeroContactClient.Contact(contact, "Acme Ltd", null, null, null, null, null, null));
    var fingerprint = service.review(user, entity, "55", billing("200")).fingerprint();
    search(new InvoiceGateway.Search(List.of(), true));
    when(gateway.create(eq(access), argThat(draft -> draft.contactId().equals(contact) && draft.quoteNumber() == null
        && draft.lines().getFirst().accountCode().equals("200") && draft.reference().equals("J-55")), any())).thenReturn(created(InvoiceStatus.DRAFT));
    assertThat(service.create(user, entity, "55", 3, fingerprint, billing("200")).outcome()).isEqualTo("CREATED");
    verify(gateway).find(access, "J-55", null);
  }

  @Test void glvj05_contactSearchValidatesTheTermAndReturnsOnlyIdsAndNames() {
    job(InvoicingStatus.READY_TO_INVOICE, false);
    when(contacts.search(access, "Acme")).thenReturn(List.of(new XeroContactClient.Contact(contact, "Acme Ltd", null, null, "secret@example.invalid", null, null, null)));
    assertThat(service.contacts(user, entity, "Acme")).singleElement().satisfies(option -> {
      assertThat(option.id()).isEqualTo(contact);
      assertThat(option.name()).isEqualTo("Acme Ltd");
    });
    when(contacts.search(access, "A")).thenThrow(new IllegalArgumentException("short"));
    assertThatThrownBy(() -> service.contacts(user, entity, "A")).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("CONTACT_SEARCH_INVALID"));
  }

  // GL-VJ-12: the same create flow runs automatically, with system Xero access and no acting user.

  private void automaticJob(boolean quote) {
    job(InvoicingStatus.READY_TO_INVOICE, quote);
    when(xero.systemAccess(entity)).thenReturn(access);
  }

  @Test void glvj12_ac1_ac4_aQuoteLinkedReadyJobGetsItsDraftAutomaticallyAsTheSystem() {
    automaticJob(true);
    search(new InvoiceGateway.Search(List.of(), true));
    var invoice = created(InvoiceStatus.DRAFT);
    when(gateway.create(eq(access), any(), any())).thenReturn(invoice);

    var result = service.createAutomatically(entity, "55");

    assertThat(result).hasValueSatisfying(r -> assertThat(r.outcome()).isEqualTo("CREATED"));
    InOrder order = inOrder(operations, gateway, workflow, notes, sheets);
    order.verify(operations).reserve(any(), eq(entity), eq(job.id()), eq(1), eq("J-55"), matches("[0-9a-f]{64}"), isNull());
    order.verify(gateway).find(access, "J-55", "Q-1");
    order.verify(gateway).create(eq(access), any(), any());
    order.verify(operations).complete(any(), eq("CREATED"), eq(invoice.id()));
    order.verify(workflow).apply(eq(entity), eq("55"), eq(3), any());
    order.verify(sheets).enqueue(entity, job.id(), tenant, invoice.id());
    order.verify(notes).enqueue(entity, job.id(), VworkJobNoteService.Kind.DRAFT_CREATED, invoice.id(), "invoice - INV-001234", null);
    verify(repository).event(eq(entity), eq(job.id()), isNull(), eq("SYSTEM"), eq("INVOICE_REQUESTED"), isNull(), isNull(), anyString());
    verify(repository).event(entity, job.id(), null, "SYSTEM", "INVOICE_CREATED", "CREATED", null, invoice.id().toString());
    verify(staff, never()).lockActor(any());
    verify(xero, never()).authorisedAccess(any(), any());
  }

  @Test void glvj12_ac1_anExistingSingleXeroInvoiceIsLinkedNotCreated() {
    automaticJob(true);
    var existing = created(InvoiceStatus.DRAFT);
    search(new InvoiceGateway.Search(List.of(existing), true));
    assertThat(service.createAutomatically(entity, "55")).hasValueSatisfying(r -> assertThat(r.outcome()).isEqualTo("LINKED_EXISTING"));
    verify(gateway, never()).create(any(), any(), any());
    verify(repository).event(entity, job.id(), null, "SYSTEM", "INVOICE_LINKED", "LINKED_EXISTING", null, existing.id().toString());
  }

  @Test void glvj12_ac2_aJobWithoutAQuoteIsLeftForTheManualButton() {
    automaticJob(false);
    assertThat(service.createAutomatically(entity, "55")).isEmpty();
    verifyNoInteractions(operations, contacts);
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj12_ac2_aQuoteThatIsNotAcceptedIsNotInvoicedAutomatically() {
    automaticJob(true);
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.of(new VworkJobRepository.QuoteLink(UUID.randomUUID(), quoteId, "Q-1",
        "SENT", "JOB_CREATED", contact, "Customer", "J-55")));
    assertThat(service.createAutomatically(entity, "55")).isEmpty();
    verify(operations, never()).reserve(any(), any(), any(), anyInt(), any(), any(), any());
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj12_ac2_historicManualNoInvoiceAndAlreadyInvoicedJobsAreSkipped() {
    automaticJob(true);
    for (var row : List.of(JobRows.historic(job), JobRows.manuallyInvoiced(job),
        JobRows.completed(entity, "55", InvoicingStatus.NO_INVOICE_NEEDED, null, null, 3),
        JobRows.completed(entity, "55", InvoicingStatus.INVOICE_CREATED, null, JobRows.invoice(UUID.randomUUID(), tenant, "DRAFT", false, "MANUAL"), 3),
        JobRows.withStatus(job, "ASSIGNED"))) {
      when(repository.find(entity, "55")).thenReturn(Optional.of(row));
      assertThat(service.createAutomatically(entity, "55")).isEmpty();
    }
    verify(operations, never()).reserve(any(), any(), any(), anyInt(), any(), any(), any());
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj12_ac3_anyEarlierOperationMeansNoSecondAutomaticAttempt() {
    automaticJob(true);
    for (var status : List.of("FAILED", "UNKNOWN", "PENDING", "SUCCEEDED")) {
      when(operations.latest(job.id())).thenReturn(Optional.of(new VworkJobOperationRepository.Op(operation, status, 1, clock.instant())));
      assertThat(service.createAutomatically(entity, "55")).isEmpty();
    }
    verify(gateway, never()).find(any(), any(), any());
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj12_ac2_missingWriteScopeUnavailableGatewayOrNoConnectionCreateNothing() {
    automaticJob(true);
    when(xero.systemAccess(entity)).thenReturn(new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic",
        Set.of("accounting.invoices.read", "accounting.contacts.read")));
    assertThat(service.createAutomatically(entity, "55")).isEmpty();
    when(xero.systemAccess(entity)).thenReturn(access);
    when(gateway.available()).thenReturn(false);
    assertThat(service.createAutomatically(entity, "55")).isEmpty();
    when(gateway.available()).thenReturn(true);
    when(xero.systemAccess(entity)).thenThrow(new ApiFailure(org.springframework.http.HttpStatus.CONFLICT, "XERO_NOT_CONNECTED", "Not connected."));
    assertThat(service.createAutomatically(entity, "55")).isEmpty();
    verify(operations, never()).reserve(any(), any(), any(), anyInt(), any(), any(), any());
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj12_ac3_anUnknownOutcomeIsRecordedOnceAndNeverRetriedAutomatically() {
    automaticJob(true);
    search(new InvoiceGateway.Search(List.of(), true));
    when(gateway.create(eq(access), any(), any())).thenThrow(new IllegalStateException("simulated timeout"));

    assertThat(service.createAutomatically(entity, "55")).isEmpty();

    verify(operations).unknown(any(), eq("XERO_CREATE_UNCONFIRMED"), isNull());
    verify(workflow, never()).apply(any(), any(), anyInt(), any());
    when(operations.latest(job.id())).thenReturn(Optional.of(new VworkJobOperationRepository.Op(operation, "UNKNOWN", 1, clock.instant())));
    assertThat(service.createAutomatically(entity, "55")).isEmpty();
    verify(gateway, times(1)).create(any(), any(), any());
  }

  @Test void glvj12_ac3_anInconclusiveLookupFailsTheAttemptWithoutCreating() {
    automaticJob(true);
    search(new InvoiceGateway.Search(List.of(created(InvoiceStatus.DRAFT), created(InvoiceStatus.DRAFT)), true));
    assertThat(service.createAutomatically(entity, "55")).isEmpty();
    verify(operations).fail(any(), eq("LOOKUP_UNAVAILABLE"));
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void glvj12_ac6_automaticCreationUsesOnlyTheJobsOwnOrganisationConnection() {
    automaticJob(true);
    search(new InvoiceGateway.Search(List.of(), true));
    when(gateway.create(eq(access), any(), any())).thenReturn(created(InvoiceStatus.DRAFT));
    service.createAutomatically(entity, "55");
    verify(xero).systemAccess(entity);
    verify(xero, never()).systemAccess(argThat(other -> !entity.equals(other)));
  }
  @Test void def087_quoteBasedInvoiceRequiresQuoteReadAccessBeforeProviderCalls() {
    job(InvoicingStatus.READY_TO_INVOICE, true);
    doThrow(new AccessDeniedException("denied")).when(permissions).require(user, "quotes", false);
    assertThatThrownBy(() -> service.review(user, entity, "55", null)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, "a".repeat(64), null)).isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(quotes, contacts);
    verify(gateway, never()).create(any(), any(), any());
  }

  private void booked(UUID contactTenant) {
    automaticJob(false);
    when(repository.bookedWork(entity, job.id())).thenReturn(Optional.of(
        new VworkJobRepository.BookedWork("J-55", contact, contactTenant, "No cooling", "12 Queen Street")));
    when(contacts.detail(access, contact)).thenReturn(new XeroContactClient.Contact(contact, "Acme Ltd", null, null, null, null, null, null));
    search(new InvoiceGateway.Search(List.of(), true));
  }

  @Test void fr02_bookingShowsTheRequestButKeepsTheUniqueKeyAndBlocksUncertainRetries() {
    booked(tenant);
    String internal = "SR-0020-abc6c892";
    var generated = spy(job);
    doReturn(internal).when(generated).reference();
    when(repository.find(entity, "55")).thenReturn(Optional.of(generated));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(generated));
    when(repository.bookedWork(entity, job.id())).thenReturn(Optional.of(
        new VworkJobRepository.BookedWork(internal, contact, tenant, "No cooling", "12 Queen Street")));
    var review = service.review(user, entity, "55", null);
    assertThat(review.reference()).isEqualTo("SR-0020");
    when(operations.latest(job.id())).thenReturn(Optional.of(
        new VworkJobOperationRepository.Op(operation, "UNKNOWN", 1, clock.instant())));
    assertThatThrownBy(() -> service.create(user, entity, "55", 3, review.fingerprint(), null))
        .isInstanceOfSatisfying(ApiFailure.class, failure -> assertThat(failure.code()).isEqualTo("INVOICE_LOOKUP_UNAVAILABLE"));
    verify(gateway).find(access, internal, null);
    verify(gateway, never()).create(any(), any(), any());
  }

  @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings = {"SR-0021", "SR-0021-2"})
  void fr02_aReadableBookingReferenceNeverIdentifiesTheInvoice(String reference) {
    booked(tenant);
    var named = spy(job);
    doReturn(reference).when(named).reference();
    when(repository.find(entity, "55")).thenReturn(Optional.of(named));
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(named));
    when(repository.bookedWork(entity, job.id())).thenReturn(Optional.of(
        new VworkJobRepository.BookedWork(reference, contact, tenant, "No cooling", "12 Queen Street")));
    when(gateway.create(eq(access), any(), any())).thenReturn(created(InvoiceStatus.DRAFT));
    service.createAutomatically(entity, "55");
    // A visit's or a quote's invoice on the same request also reads SR-0021, so it must not be searched for.
    verify(gateway, atLeastOnce()).find(access, "vWork job 55", null);
    verify(gateway, never()).find(any(), eq(reference), any());
    verify(gateway).create(eq(access), argThat(draft -> "SR-0021".equals(draft.reference())), any());
  }

  @Test void fr02_onlyTheBookingPartOfAReferenceIsRemoved() {
    java.util.function.Function<String, VworkJobRepository.BookedWork> work =
        reference -> new VworkJobRepository.BookedWork(reference, contact, tenant, "No cooling", "12 Queen Street");
    assertThat(work.apply("SR-12345678").requestReference()).isEqualTo("SR-12345678");
    assertThat(work.apply("SR-12345678-12").requestReference()).isEqualTo("SR-12345678");
    assertThat(work.apply("SR-0020-abc6c892").requestReference()).isEqualTo("SR-0020");
    assertThat(work.apply("SR-0020-12345678").sharedReference()).isFalse();
    assertThat(work.apply("SR-0020-12").sharedReference()).isTrue();
    assertThat(work.apply("J-55").requestReference()).isEqualTo("J-55");
  }

  @Test void fr02_aManualJobReferenceIsPreservedWhenTheInternalBookingKeyDiffers() {
    booked(tenant);
    when(repository.bookedWork(entity, job.id())).thenReturn(Optional.of(
        new VworkJobRepository.BookedWork("SR-0020-abc6c892", contact, tenant, "No cooling", "12 Queen Street")));
    when(gateway.create(eq(access), any(), any())).thenReturn(created(InvoiceStatus.DRAFT));
    service.createAutomatically(entity, "55");
    verify(gateway).create(eq(access), argThat(draft -> "J-55".equals(draft.reference())), any());
  }

  @Test void fr02_aCompletedBookingMakesOneUnpricedDraftWithItsJobSheet() {
    booked(tenant);
    var invoice = created(InvoiceStatus.DRAFT);
    when(gateway.create(eq(access), any(), any())).thenReturn(invoice);
    assertThat(service.createAutomatically(entity, "55")).hasValueSatisfying(r -> assertThat(r.outcome()).isEqualTo("CREATED"));
    var draft = org.mockito.ArgumentCaptor.forClass(DraftInvoice.class);
    verify(gateway).create(eq(access), draft.capture(), any());
    assertThat(draft.getValue().reference()).isEqualTo("J-55");
    assertThat(draft.getValue().lines()).singleElement().satisfies(line -> {
      assertThat(line.description()).isEqualTo("No cooling\nSite: 12 Queen Street\nCompleted: 2 December 2026");
      assertThat(line.quantity()).isNull();
      assertThat(line.unitAmount()).isNull();
      assertThat(line.accountCode()).isNull();
    });
    verify(sheets).enqueue(entity, job.id(), tenant, invoice.id());
    verifyNoInteractions(quotes);

    when(operations.latest(job.id())).thenReturn(Optional.of(new VworkJobOperationRepository.Op(operation, "SUCCEEDED", 1, clock.instant())));
    assertThat(service.createAutomatically(entity, "55")).isEmpty();
    verify(gateway, times(1)).create(any(), any(), any());
  }

  @Test void fr02_aBookingsContactIsNeverUsedInAnotherXeroOrganisation() {
    booked(UUID.randomUUID());
    assertThat(service.createAutomatically(entity, "55")).isEmpty();
    verify(gateway, never()).create(any(), any(), any());
  }

  @Test void fr02_financeCanCreateABookingsDraftByHandWithoutTypingBillingDetails() {
    booked(tenant);
    when(xero.authorisedAccess(user, entity)).thenReturn(access);
    var review = service.review(user, entity, "55", null);
    assertThat(review.source()).isEqualTo("BOOKING");
    assertThat(review.billingRequired()).isFalse();
    assertThat(review.total()).isNull();
    assertThat(review.customer()).isEqualTo("Acme Ltd");
    when(staff.lockActor(actor)).thenReturn(Optional.of(Role.FINANCIAL_ADMIN));
    when(gateway.create(eq(access), any(), any())).thenReturn(created(InvoiceStatus.DRAFT));
    assertThat(service.create(user, entity, "55", 3, review.fingerprint(), null).outcome()).isEqualTo("CREATED");
  }
}
