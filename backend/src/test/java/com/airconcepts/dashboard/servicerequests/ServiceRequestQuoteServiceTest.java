package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.sync.QuoteMirrorService;
import com.airconcepts.dashboard.xero.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;
import org.springframework.web.server.ResponseStatusException;

class ServiceRequestQuoteServiceTest {
  static final Instant NOW = Instant.parse("2026-12-18T00:00:00Z");
  static final LocalDate TODAY = LocalDate.parse("2026-12-18");

  final ServiceRequestRepository requests = mock(ServiceRequestRepository.class);
  final ServiceRequestQuoteRepository operations = mock(ServiceRequestQuoteRepository.class);
  final DraftQuoteOperationRepository finance = mock(DraftQuoteOperationRepository.class);
  final EntityService entities = mock(EntityService.class);
  final ModulePermissionService permissions = mock(ModulePermissionService.class);
  final XeroConnectionService connections = mock(XeroConnectionService.class);
  final XeroDraftQuoteClient writer = mock(XeroDraftQuoteClient.class);
  final XeroQuoteClient quotes = mock(XeroQuoteClient.class);
  final QuoteMirrorService mirror = mock(QuoteMirrorService.class);
  final ServiceRequestRefresher refresher = mock(ServiceRequestRefresher.class);
  final TransactionTemplate tx = new TransactionTemplate(new AbstractPlatformTransactionManager() {
    protected Object doGetTransaction() { return new Object(); }
    protected void doBegin(Object transaction, TransactionDefinition definition) {}
    protected void doCommit(DefaultTransactionStatus status) {}
    protected void doRollback(DefaultTransactionStatus status) {}
  });
  final ServiceRequestQuoteService service = new ServiceRequestQuoteService(requests, operations, finance, entities,
      permissions, connections, writer, quotes, mirror, refresher, tx,
      Clock.fixed(NOW, ZoneId.of("Pacific/Auckland")));

  final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID(), contact = UUID.randomUUID(), id = UUID.randomUUID(),
      operationId = UUID.randomUUID(), quoteId = UUID.randomUUID(), item = UUID.randomUUID();
  final CurrentUser user = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);
  final TenantAccess access = new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic-token",
      Set.of(XeroScopes.INVOICES_WRITE));
  final XeroDraftQuoteClient.Line line = new XeroDraftQuoteClient.Line("Heat pump", new BigDecimal("1"), new BigDecimal("2500.00"));

  final com.airconcepts.dashboard.scheduling.QuotePreparationRepository preparations =
      mock(com.airconcepts.dashboard.scheduling.QuotePreparationRepository.class);

  @BeforeEach void ready() {
    org.springframework.test.util.ReflectionTestUtils.setField(service, "preparations", preparations);
    stored(contact, tenant, "NEW");
    when(permissions.effective(user, "quotes")).thenReturn(ModulePermission.READ_WRITE);
    when(connections.authorisedAccess(user, entity)).thenReturn(access);
    when(connections.systemAccess(entity)).thenReturn(access);
    when(operations.enabled(entity)).thenReturn(true);
    when(operations.connectedTenant(entity)).thenReturn(Optional.of(tenant));
    when(operations.linkableItem(any())).thenReturn(Optional.of(item));
    when(writer.create(any(), any(), any(), any(), any(), any())).thenReturn(quoteId);
    when(quotes.detail(access, quoteId)).thenReturn(new XeroQuoteClient.Quote(quoteId, "QU-0001", "SR-0007",
        XeroQuoteClient.Status.DRAFT, contact, "Synthetic", TODAY, TODAY.plusDays(14), NOW, BigDecimal.TEN, "NZD",
        "EXCLUSIVE", List.of()));
    when(requests.quoteExpiryDays(entity)).thenReturn(14);
  }

  void stored(UUID contactId, UUID contactTenant, String status) {
    when(requests.find(id)).thenReturn(Optional.of(new ServiceRequestRepository.Row(id, entity, "Services", "SR-0007",
        "Synthetic", "021", "1 Queen Street", "No cooling", "", "PHONE", "", null, contactId, contactTenant, null, null,
        null, null, status, "ARRANGE_ASSESSMENT", Set.of(), 0, 0, NOW, null, null, null, null, NOW, 2,
        ServiceRequestContactFields.EMPTY)));
  }

  ServiceRequestDraftQuoteCreate body(boolean confirm) {
    return new ServiceRequestDraftQuoteCreate(operationId, 2, TODAY.plusDays(14),
        List.of(new ServiceRequestDraftQuoteLine(" Heat pump ", line.quantity(), line.unitAmount())), confirm);
  }

  void create() { service.create(user, id, body(false)); }

  void attempts(String status, String error) {
    when(operations.attempts(entity, id)).thenReturn(List.of(new ServiceRequestQuoteRepository.Attempt(status, error)));
  }

  static void failsWith(String code, ThrowingCallable call) {
    assertThatThrownBy(call).isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.code()).isEqualTo(code));
  }

  @Test void def096_anyoneWithQuotesWriteCreatesAPricedDraftWithoutAnAppointmentAndLinksIt() {
    create();
    var order = inOrder(operations, writer, mirror, requests);
    order.verify(operations).reserve(argThat(o -> o.operationId().equals(operationId) && o.tenantId().equals(tenant)));
    order.verify(writer).create(access, contact, "SR-0007", operationId, TODAY.plusDays(14), List.of(line));
    order.verify(operations).confirmed(operationId, quoteId);
    order.verify(mirror).apply(any(), any(), eq(QuoteMirrorService.InvoiceMatch.UNCHECKED));
    order.verify(requests).setLink(ServiceRequestRecordType.QUOTE, entity, item, id);
    order.verify(requests).matchOnlyAwaitingVisit(entity, id, item, UUID.fromString(user.subject()));
    verify(finance).assignFinance(entity, item);
    verify(operations).linked(operationId);
  }

  @Test void def096_withoutQuotesWriteNothingIsReservedOrSent() {
    doThrow(new AccessDeniedException("denied")).when(permissions).require(user, "quotes", true);
    assertThatThrownBy(this::create).isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(writer, operations, connections);
  }

  @Test void def096_anUnavailableEntityCannotBeWrittenTo() {
    when(entities.get(user, entity)).thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
    assertThatThrownBy(this::create).isInstanceOf(ResponseStatusException.class);
    verifyNoInteractions(writer, connections);
  }

  @Test void def096_aContactFromAnotherXeroOrganisationStopsBeforeTheWrite() {
    stored(contact, UUID.randomUUID(), "NEW");
    failsWith("XERO_CONNECTION_CHANGED", this::create);
    verifyNoInteractions(writer);
  }

  @Test void def096_aLinkedContactAndAnOpenRequestAreRequired() {
    stored(null, null, "NEW");
    failsWith("QUOTE_CONTACT_REQUIRED", this::create);
    stored(contact, tenant, "CLOSED");
    failsWith("SERVICE_REQUEST_CLOSED", this::create);
    verifyNoInteractions(writer);
  }

  @Test void def096_anExistingQuoteOrOneStillBeingCreatedIsNeverDuplicated() {
    when(operations.hasLiveQuote(entity, id)).thenReturn(true);
    failsWith("SERVICE_REQUEST_HAS_QUOTE", this::create);
    when(operations.hasLiveQuote(entity, id)).thenReturn(false);
    attempts("PENDING", null);
    failsWith("DRAFT_QUOTE_IN_PROGRESS", this::create);
    verifyNoInteractions(writer);
  }

  @Test void def096_aFailedAutomaticDraftCanBeCreatedByHandAndAQueuedOneIsCancelled() {
    attempts("FAILED", "XERO_QUOTE_REJECTED");
    create();
    var order = inOrder(operations, writer);
    order.verify(operations).cancelQueuedAutomatic(entity, id);
    order.verify(writer).create(any(), any(), any(), any(), any(), any());
  }

  @Test void def096_anUnconfirmedEarlierAttemptNeedsTheUserToConfirmXeroWasChecked() {
    attempts("UNKNOWN", "XERO_OUTCOME_UNKNOWN");
    failsWith("XERO_QUOTE_UNCONFIRMED", this::create);
    verifyNoInteractions(writer);
    service.create(user, id, body(true));
    verify(operations).supersedeUnconfirmed(entity, id);
    verify(writer).create(any(), any(), any(), any(), any(), any());
  }

  @Test void def096_aRepeatedSubmitNeverWritesTwice() {
    when(operations.find(operationId)).thenReturn(Optional.of(new ServiceRequestQuoteRepository.Operation(operationId,
        entity, id, UUID.randomUUID(), "LINKED", tenant, contact, "SR-0007", quoteId)));
    create();
    verifyNoInteractions(writer);
  }

  @Test void def096_anExpiryInThePastIsRejected() {
    failsWith("SERVICE_REQUEST_INVALID", () -> service.create(user, id, new ServiceRequestDraftQuoteCreate(operationId, 2,
        TODAY.minusDays(1), List.of(new ServiceRequestDraftQuoteLine("x", BigDecimal.ONE, BigDecimal.ONE)), false)));
    verifyNoInteractions(writer);
  }

  @Test void def096_rejectionsAreFailuresAndLostResponsesStayUnknown() {
    when(writer.create(any(), any(), any(), any(), any(), any()))
        .thenThrow(new XeroDraftQuoteClient.Rejected())
        .thenThrow(new ProviderFailure("XERO_PROVIDER_FAILED", "limited", 429))
        .thenThrow(new IllegalStateException("timeout"));
    failsWith("XERO_QUOTE_REJECTED", this::create);
    verify(operations).fail(operationId, "XERO_QUOTE_REJECTED", false);
    failsWith("XERO_RATE_LIMITED", this::create);
    verify(operations).fail(operationId, "XERO_RATE_LIMITED", false);
    failsWith("XERO_QUOTE_UNKNOWN", this::create);
    verify(operations).fail(operationId, "XERO_OUTCOME_UNKNOWN", true);
    verifyNoInteractions(mirror);
  }

  @Test void def096_afterALinkingFailureOnlyTheLinkIsRetried() {
    when(quotes.detail(access, quoteId)).thenThrow(new IllegalStateException("read failed"));
    create();
    verify(operations).linkRetry(operationId);
    reset(quotes);
    when(operations.awaitingLink()).thenReturn(List.of(new ServiceRequestQuoteRepository.Operation(operationId, entity, id,
        UUID.fromString(user.subject()), "CONFIRMED", tenant, contact, "SR-0007", quoteId)));
    when(quotes.detail(access, quoteId)).thenReturn(new XeroQuoteClient.Quote(quoteId, "QU-0001", "SR-0007",
        XeroQuoteClient.Status.DRAFT, contact, "Synthetic", TODAY, null, NOW, BigDecimal.TEN, "NZD", null, List.of()));
    service.recover();
    verify(operations).linked(operationId);
    verify(writer, times(1)).create(any(), any(), any(), any(), any(), any());
  }

  @Test void def096_theDailyCallBudgetPausesLinkingWithoutUsingUpRetries() {
    when(quotes.detail(access, quoteId)).thenThrow(new ApiFailure(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
        "XERO_DAILY_BUDGET_RESERVED", "Paused"));
    create();
    verify(operations).linkBudgetPause(operationId);
    verify(operations, never()).linkRetry(operationId);
  }

  @Test void def096_theRequestPageReportsWhatCanBeDone() {
    attempts("FAILED", "XERO_QUOTE_REJECTED");
    var failed = service.state(user, id);
    assertThat(failed.canCreate()).isTrue();
    assertThat(failed.progress()).isEqualTo(ServiceRequestDraftQuoteProgress.FAILED);
    assertThat(failed.errorCode()).isEqualTo("XERO_QUOTE_REJECTED");
    assertThat(failed.defaultExpiryDate()).isEqualTo(TODAY.plusDays(14));

    stored(null, null, "NEW");
    assertThat(service.state(user, id).blockedReason()).contains("Link a Xero contact");

    stored(contact, tenant, "NEW");
    when(permissions.effective(user, "quotes")).thenReturn(ModulePermission.READ_ONLY);
    assertThat(service.state(user, id).canCreate()).isFalse();
  }

  ServiceRequestDraftQuoteCreate withVisits(List<UUID> visits) {
    return new ServiceRequestDraftQuoteCreate(operationId, 2, TODAY.plusDays(14),
        List.of(new ServiceRequestDraftQuoteLine("Heat pump", line.quantity(), line.unitAmount())), false, visits);
  }

  @Test void qp05_visitsWhoseLinesAreOnTheQuoteAreRecordedAndLinked() {
    UUID visit = UUID.randomUUID();
    when(preparations.forRequest(entity, id)).thenReturn(List.of(
        new com.airconcepts.dashboard.scheduling.ScheduleViews.QuotePreparation(visit, NOW, List.of(), 0, NOW)));
    when(operations.preparationVisits(operationId)).thenReturn(List.of(visit));
    service.create(user, id, withVisits(List.of(visit)));
    verify(operations).preparationVisits(operationId, List.of(visit));
    verify(requests).matchAwaitingVisits(entity, id, item, UUID.fromString(user.subject()), List.of(visit));
    verify(requests, never()).matchOnlyAwaitingVisit(any(), any(), any(), any());
  }

  @Test void qp05_aVisitOfAnotherRequestIsRefusedBeforeAnythingIsSent() {
    failsWith("SERVICE_REQUEST_INVALID", () -> service.create(user, id, withVisits(List.of(UUID.randomUUID()))));
    verifyNoInteractions(writer);
    verify(operations, never()).reserve(any());
  }

  ServiceRequestDraftQuoteCreate bodyWithTemplate(String template) {
    return new ServiceRequestDraftQuoteCreate(operationId, 2, TODAY.plusDays(14),
        List.of(new ServiceRequestDraftQuoteLine("Heat pump", line.quantity(), line.unitAmount())), false, List.of(), template);
  }

  @Test void def097_theChosenVworkTemplateIsKeptWithTheQuoteButNeverSentToXero() {
    service.create(user, id, bodyWithTemplate(" 4821 "));
    var order = inOrder(operations, writer);
    order.verify(operations).reserve(any());
    order.verify(operations).vworkTemplate(operationId, "4821");
    order.verify(writer).create(access, contact, "SR-0007", operationId, TODAY.plusDays(14), List.of(line));
  }

  @Test void def097_noTemplateLeavesTheVisitChoiceOrEntityDefaultInForce() {
    create();
    verify(operations, never()).vworkTemplate(any(), any());
    service.create(user, id, bodyWithTemplate("  "));
    verify(operations, never()).vworkTemplate(any(), any());
  }

  @Test void def097_aMalformedTemplateStopsBeforeAnyReservationOrXeroWrite() {
    assertThatThrownBy(() -> service.create(user, id, bodyWithTemplate("12;drop")))
        .isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.code()).isEqualTo("SERVICE_REQUEST_INVALID"));
    verify(operations, never()).reserve(any());
    verifyNoInteractions(writer);
  }

  @Test void def097_theFormOffersTheTemplateFromTheLatestQuotingVisit() {
    when(operations.visitTemplate(entity, id)).thenReturn(Optional.of("4821"));
    assertThat(service.state(user, id).suggestedVworkTemplateRef()).isEqualTo("4821");
  }

  @Test void def097_theFormWarnsWhatTheAutomaticJobWillLackFromTheRequest() {
    // The fixture has a street address but no contact phone or mobile on the request.
    assertThat(service.state(user, id).jobReadiness()).containsExactly("PHONE");
    when(requests.find(id)).thenReturn(Optional.of(new ServiceRequestRepository.Row(id, entity, "Services", "SR-0007",
        "Synthetic", "021", "PO Box 12", "No cooling", "", "PHONE", "", null, contact, tenant, null, null,
        null, null, "NEW", "ARRANGE_ASSESSMENT", Set.of(), 0, 0, NOW, null, null, null, null, NOW, 2,
        new ServiceRequestContactFields("A", "", "", "021 555 0100"))));
    assertThat(service.state(user, id).jobReadiness()).containsExactly("SITE_ADDRESS");
  }
}
