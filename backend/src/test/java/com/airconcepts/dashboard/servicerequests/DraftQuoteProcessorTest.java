package com.airconcepts.dashboard.servicerequests;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.airconcepts.dashboard.workitems.sync.QuoteMirrorService;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.xero.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;

class DraftQuoteProcessorTest {
  final DraftQuoteOperationRepository operations=mock(DraftQuoteOperationRepository.class);
  final XeroConnectionService connections=mock(XeroConnectionService.class);
  final XeroDraftQuoteClient writer=mock(XeroDraftQuoteClient.class);
  final XeroQuoteClient quotes=mock(XeroQuoteClient.class);
  final QuoteMirrorService mirror=mock(QuoteMirrorService.class);
  final ServiceRequestRefresher refresher=mock(ServiceRequestRefresher.class);
  final UUID entity=UUID.randomUUID(), tenant=UUID.randomUUID(), contact=UUID.randomUUID();
  final DraftQuoteOperationRepository.Operation op=new DraftQuoteOperationRepository.Operation(UUID.randomUUID(),entity,
      UUID.randomUUID(),UUID.randomUUID(),"QUEUED",null,null,contact,tenant,"SR-0001");
  final TenantAccess access=new TenantAccess(entity,tenant,UUID.randomUUID(),"synthetic-token",Set.of(XeroScopes.INVOICES_WRITE));
  final TransactionTemplate tx=new TransactionTemplate(new AbstractPlatformTransactionManager() {
    protected Object doGetTransaction() { return new Object(); }
    protected void doBegin(Object transaction,TransactionDefinition definition) {}
    protected void doCommit(DefaultTransactionStatus status) {}
    protected void doRollback(DefaultTransactionStatus status) {}
  });
  final java.time.Clock clock=java.time.Clock.fixed(Instant.parse("2026-11-30T00:00:00Z"),java.time.ZoneId.of("Pacific/Auckland"));
  final java.time.LocalDate expiry=java.time.LocalDate.parse("2026-12-14");
  final com.airconcepts.dashboard.scheduling.QuotePreparationRepository preparations=mock(com.airconcepts.dashboard.scheduling.QuotePreparationRepository.class);
  final DraftQuoteProcessor processor=new DraftQuoteProcessor(preparations,operations,connections,writer,quotes,mirror,refresher,tx,clock);

  private void ready() {
    when(operations.expiryDays(entity)).thenReturn(14);
    when(operations.claim()).thenReturn(Optional.of(op),Optional.empty());
    when(connections.systemAccess(entity)).thenReturn(access);
    when(operations.stillEligible(op,tenant)).thenReturn(true);
    when(operations.financeAvailable(entity)).thenReturn(true);
    when(operations.setTenant(op,tenant)).thenReturn(true);
    when(operations.confirmed(eq(op),any())).thenReturn(true);
    when(operations.confirmed()).thenReturn(List.of());
  }

  @Test void def003_reservesBeforeWritingAndRecordsTheConfirmedId() {
    ready(); UUID quote=UUID.randomUUID();
    when(writer.create(access,contact,"SR-0001",op.operationId(),expiry,List.of())).thenReturn(quote);
    processor.process();
    var order=inOrder(operations,writer);
    order.verify(operations).claim();
    order.verify(operations).setTenant(op,tenant);
    order.verify(writer).create(access,contact,"SR-0001",op.operationId(),expiry,List.of());
    order.verify(operations).confirmed(op,quote);
    verify(writer,times(1)).create(any(),any(),any(),any(),any(),any());
  }

  @Test void def003_uncertainWriteIsNeverRetriedAutomatically() {
    ready(); when(writer.create(any(),any(),any(),any(),any(),any())).thenThrow(new IllegalStateException("timeout"));
    processor.process();
    verify(operations).fail(op,"XERO_OUTCOME_UNKNOWN",true);
    verify(writer,times(1)).create(any(),any(),any(),any(),any(),any());
  }

  @Test void def003_localBudgetRefusalIsSafelyRequeuedWithoutClaimingAProviderWrite() {
    ready();
    when(writer.create(any(),any(),any(),any(),any(),any())).thenThrow(new ApiFailure(HttpStatus.TOO_MANY_REQUESTS,
        "XERO_DAILY_BUDGET_RESERVED","Background updates paused"));
    processor.process();
    verify(operations).requeueBudget(op);
    verify(operations,never()).fail(eq(op),eq("XERO_OUTCOME_UNKNOWN"),anyBoolean());
  }

  @Test void def003_explicitXeroValidationRejectionIsShownAsFailure() {
    ready(); when(writer.create(any(),any(),any(),any(),any(),any())).thenThrow(new ProviderFailure("XERO_PROVIDER_FAILED","Rejected",400));
    processor.process();
    verify(operations).fail(op,"XERO_QUOTE_REJECTED",false);
    verify(operations,never()).fail(eq(op),eq("XERO_OUTCOME_UNKNOWN"),anyBoolean());
  }

  @Test void def003_wrongEntityContactPreventsAnyProviderWrite() {
    ready(); when(operations.stillEligible(op,tenant)).thenReturn(false);
    processor.process();
    verify(operations).fail(op,"QUOTE_DETAILS_REQUIRE_REVIEW",false);
    verifyNoInteractions(writer);
  }

  @Test void def003_missingFinancialAdminPreventsTheProviderWrite() {
    ready(); when(operations.financeAvailable(entity)).thenReturn(false);
    processor.process();
    verify(operations).fail(op,"FINANCIAL_ADMIN_NOT_CONFIGURED",false);
    verifyNoInteractions(writer);
  }

  @Test void def003_databaseFailureAfterConfirmationNeverRetriesTheProviderWrite() {
    ready(); UUID quote=UUID.randomUUID();
    when(writer.create(access,contact,"SR-0001",op.operationId(),expiry,List.of())).thenReturn(quote);
    when(operations.confirmed(op,quote)).thenThrow(new IllegalStateException("database unavailable"));
    processor.process();
    verify(writer,times(1)).create(access,contact,"SR-0001",op.operationId(),expiry,List.of());
    verify(operations,never()).fail(eq(op),eq("XERO_OUTCOME_UNKNOWN"),anyBoolean());
  }

  @Test void def003_confirmedDraftIsMirroredAndLinkedWithoutAnotherWrite() {
    UUID quoteId=UUID.randomUUID();
    var confirmed=new DraftQuoteOperationRepository.Operation(op.entryId(),entity,op.requestId(),op.operationId(),
        "CONFIRMED",tenant,quoteId,contact,tenant,"SR-0001");
    when(operations.claim()).thenReturn(Optional.empty());
    when(operations.confirmed()).thenReturn(List.of(confirmed));
    when(connections.systemAccess(entity)).thenReturn(access);
    var quote=new XeroQuoteClient.Quote(quoteId,"QU-1","SR-0001",XeroQuoteClient.Status.DRAFT,contact,"Customer",
        null,null,Instant.parse("2026-12-13T00:00:00Z"),null,null,null,List.of());
    when(quotes.detail(access,quoteId)).thenReturn(quote);
    when(mirror.apply(any(),eq(quote),eq(QuoteMirrorService.InvoiceMatch.UNCHECKED))).thenReturn(QuoteMirrorService.Outcome.CREATED);
    when(operations.link(confirmed)).thenReturn(true);
    processor.process();
    verify(operations).link(confirmed);
    verify(refresher).refresh(List.of(op.requestId()));
    verifyNoInteractions(writer);
  }

  @Test void def003_mismatchedConfirmedContactIsNotLinked() {
    UUID quoteId=UUID.randomUUID();
    var confirmed=new DraftQuoteOperationRepository.Operation(op.entryId(),entity,op.requestId(),op.operationId(),
        "CONFIRMED",tenant,quoteId,contact,tenant,"SR-0001");
    when(operations.claim()).thenReturn(Optional.empty());
    when(operations.confirmed()).thenReturn(List.of(confirmed));
    when(connections.systemAccess(entity)).thenReturn(access);
    when(quotes.detail(access,quoteId)).thenReturn(new XeroQuoteClient.Quote(quoteId,"QU-1","SR-0001",
        XeroQuoteClient.Status.DRAFT,UUID.randomUUID(),"Other",null,null,Instant.now(),null,null,null,List.of()));
    processor.process();
    verify(operations).needsReview(confirmed);
    verifyNoInteractions(mirror,writer);
  }

  @Test void def003_budgetPauseDuringLinkingDoesNotConsumeAReadRetry() {
    UUID quoteId=UUID.randomUUID();
    var confirmed=new DraftQuoteOperationRepository.Operation(op.entryId(),entity,op.requestId(),op.operationId(),
        "CONFIRMED",tenant,quoteId,contact,tenant,"SR-0001");
    when(operations.claim()).thenReturn(Optional.empty());
    when(operations.confirmed()).thenReturn(List.of(confirmed));
    when(connections.systemAccess(entity)).thenReturn(access);
    when(quotes.detail(access,quoteId)).thenThrow(new ApiFailure(HttpStatus.TOO_MANY_REQUESTS,"XERO_DAILY_BUDGET_RESERVED","Paused"));
    processor.process();
    verify(operations).linkBudgetPause(confirmed);
    verify(operations,never()).linkRetry(confirmed);
    verifyNoInteractions(writer);
  }

  @Test void qp04_theAutomaticDraftCarriesTheVisitsLinesIncludingUnpricedOnes() {
    ready();
    when(preparations.forEntry(op.entryId(),entity)).thenReturn(List.of(
        new com.airconcepts.dashboard.scheduling.ScheduleViews.QuoteLineDraft("Supply\nInstall",java.math.BigDecimal.ONE,null)));
    var lines=List.of(new XeroDraftQuoteClient.Line("Supply\nInstall",java.math.BigDecimal.ONE,null));
    when(writer.create(access,contact,"SR-0001",op.operationId(),expiry,lines)).thenReturn(UUID.randomUUID());
    processor.process();
    verify(writer,times(1)).create(access,contact,"SR-0001",op.operationId(),expiry,lines);
  }
}
