package com.airconcepts.dashboard.workitems.sync;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.StageMachine;
import com.airconcepts.dashboard.workitems.WorkItemStage;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import com.airconcepts.dashboard.xero.XeroQuoteClient;
import com.airconcepts.dashboard.xero.XeroSyncCursors;
import com.airconcepts.dashboard.vwork.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class GreenLineSyncServiceTest {
  private final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID(), grant = UUID.randomUUID();
  private final UUID actor = UUID.randomUUID(), run = UUID.randomUUID();
  private final Instant now = Instant.parse("2026-11-20T00:00:00Z");
  private final CurrentUser user = new CurrentUser(actor.toString(), Role.DIRECTOR);
  private final TenantAccess access = new TenantAccess(entity, tenant, grant, "synthetic", Set.of("accounting.invoices.read"));
  private final GreenLineSyncRunRepository repository = mock(GreenLineSyncRunRepository.class);
  private final XeroConnectionService connections = mock(XeroConnectionService.class);
  private final EntityService entities = mock(EntityService.class);
  private final QuoteSync sync = mock(QuoteSync.class);
  private final GreenLineSyncService service = new GreenLineSyncService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), repository, sync, connections, entities,
      Clock.fixed(now, ZoneOffset.UTC));

  private final XeroSyncCursors cursors = mock(XeroSyncCursors.class);

  private void quoteRun(XeroSyncCursors.Cursor cursor) {
    when(repository.begin(entity, "MANUAL", actor, now)).thenReturn(run);
    when(connections.authorisedAccess(user, entity)).thenReturn(access);
    when(cursors.find(entity, XeroSyncCursors.Kind.QUOTES)).thenReturn(Optional.ofNullable(cursor));
    when(sync.run(eq(entity), any(), any())).thenReturn(new QuoteSync.Result(0, 0, 0, 0, 0, 0, true));
  }

  private void runWithCursors() {
    new GreenLineSyncService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), repository, sync, connections, entities, Clock.fixed(now, ZoneOffset.UTC), null, null, null, cursors)
        .runManual(user, entity);
  }

  @Test void glXb04_aRecentFullReadMeansOnlyChangedQuotesAreRead() {
    var last = now.minus(Duration.ofHours(1));
    quoteRun(new XeroSyncCursors.Cursor(tenant, last, last));
    runWithCursors();
    verify(sync).run(eq(entity), any(), eq(last.minus(Duration.ofMinutes(5))));
    verify(cursors).synced(entity, XeroSyncCursors.Kind.QUOTES, tenant, now, null);
  }

  @Test void glXb04_aFullReadHappensFirstDailyAndAfterAXeroOrganisationChange() {
    var recent = now.minus(Duration.ofHours(1));
    for (var cursor : new XeroSyncCursors.Cursor[] {null,
        new XeroSyncCursors.Cursor(tenant, recent, now.minus(Duration.ofHours(25))),
        new XeroSyncCursors.Cursor(UUID.randomUUID(), recent, recent)}) {
      clearInvocations(sync, cursors);
      quoteRun(cursor);
      runWithCursors();
      verify(sync).run(eq(entity), any(), isNull());
      verify(cursors).synced(entity, XeroSyncCursors.Kind.QUOTES, tenant, now, now);
    }
  }

  @Test void glXb04_aFailedReadDoesNotAdvanceTheCursor() {
    quoteRun(null);
    when(sync.run(eq(entity), any(), any())).thenThrow(new ApiFailure(HttpStatus.TOO_MANY_REQUESTS, "XERO_RATE_LIMITED", "Limited."));
    assertThatThrownBy(this::runWithCursors).isInstanceOf(ApiFailure.class);
    verify(cursors, never()).synced(any(), any(), any(), any(), any());
  }

  @Test void glAutoSync01_aFailedEntityDoesNotPreventOtherDueEntities() {
    UUID other = UUID.randomUUID();
    when(repository.claimDue(now)).thenReturn(List.of(entity, other));
    when(repository.begin(entity, "SCHEDULED", null, now)).thenThrow(new ApiFailure(HttpStatus.CONFLICT, "SYNC_IN_PROGRESS", "Busy"));
    when(repository.begin(other, "SCHEDULED", null, now)).thenReturn(run);
    when(connections.systemAccess(other)).thenReturn(new TenantAccess(other, tenant, grant, "synthetic", Set.of()));
    when(sync.run(eq(other), any(), isNull())).thenReturn(new QuoteSync.Result(0, 0, 0, 0, 0, 0, true));
    service.runScheduledDue();
    verify(sync).run(eq(other), any(), isNull());
    verify(repository).succeed(eq(other), eq(run), any(), any(), eq(now));
  }

  @Test void gl25_successRecordsCountsAndFirstSyncAgainstTheSameMapping() {
    when(repository.begin(entity, "MANUAL", actor, now)).thenReturn(run);
    when(connections.authorisedAccess(user, entity)).thenReturn(access);
    when(sync.run(eq(entity), any(), isNull())).thenReturn(new QuoteSync.Result(2, 1, 1, 0, 0, 0, true));
    service.runManual(user, entity);
    verify(entities).get(user, entity);
    verify(repository).succeed(eq(entity), eq(run), eq(access), any(QuoteSync.Result.class), eq(now));
    verify(repository, never()).fail(any(), any(), any(), any(), any());
  }

  @Test void gl25_failedSyncIsRecordedWithoutAdvancingTheSuccessMarker() {
    when(repository.begin(entity, "MANUAL", actor, now)).thenReturn(run);
    when(connections.authorisedAccess(user, entity)).thenReturn(access);
    when(sync.run(eq(entity), any(), isNull())).thenThrow(new ApiFailure(HttpStatus.CONFLICT,
        "QUOTE_SYNC_COMPLETENESS_UNVERIFIED", "Completeness is unverified."));
    assertThatThrownBy(() -> service.runManual(user, entity)).isInstanceOf(ApiFailure.class);
    verify(repository).fail(entity, run, "QUOTE_SYNC_COMPLETENESS_UNVERIFIED", null, now);
    verify(repository, never()).succeed(any(), any(), any(), any(), any());
  }

  @Test void gl25_unexpectedErrorsAreRedactedAndRecorded() {
    when(repository.begin(entity, "MANUAL", actor, now)).thenReturn(run);
    when(connections.authorisedAccess(user, entity)).thenReturn(access);
    when(sync.run(eq(entity), any(), isNull())).thenThrow(new IllegalStateException("private upstream content"));
    assertThatThrownBy(() -> service.runManual(user, entity)).isInstanceOfSatisfying(ApiFailure.class,
        error -> assertThat(error.getMessage()).doesNotContain("private upstream content"));
    verify(repository).fail(entity, run, "GREEN_LINE_SYNC_FAILED", null, now);
  }

  @Test void gl25_designatedServiceManagerCanRefreshButOtherStandardUsersCannot() {
    var standard = new CurrentUser(actor.toString(), Role.STANDARD_USER);
    assertThatThrownBy(() -> service.runManual(standard, entity))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    verify(repository, never()).begin(any(), any(), any(), any());
    when(repository.isServiceManager(entity, actor)).thenReturn(true);
    when(repository.begin(entity, "MANUAL", actor, now)).thenReturn(run);
    when(connections.authorisedAccess(standard, entity)).thenReturn(access);
    when(sync.run(eq(entity), any(), isNull())).thenReturn(new QuoteSync.Result(0, 0, 0, 0, 0, 0, true));
    assertThat(service.runManual(standard, entity)).isEqualTo(run);
  }

  @Test void gl25_statusRequiresActiveEntityAccess() {
    var status = new GreenLineSyncViews.Status(entity, new GreenLineSyncViews.SystemStatus(null, null, null),
        new GreenLineSyncViews.SystemStatus(null, null, null));
    when(repository.status(entity)).thenReturn(status);
    assertThat(service.status(user, entity)).isEqualTo(status);
    verify(entities).get(user, entity);
    assertThatThrownBy(() -> service.status(new CurrentUser(actor.toString(), null), entity))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  }

  @Test void gl01_gl08_manualRunConnectsTheRealQuoteMirrorToRunHistory() {
    var mirrorRepository = mock(QuoteMirrorRepository.class);
    var mapping = new QuoteMirrorService.Mapping(entity, tenant, grant);
    var owner = UUID.randomUUID(); var manager = UUID.randomUUID(); var item = UUID.randomUUID();
    var quote = new XeroQuoteClient.Quote(UUID.randomUUID(), "Q-1", "J-1", XeroQuoteClient.Status.ACCEPTED,
        null, "Synthetic customer", null, null, now, null, null, null, List.of());
    when(mirrorRepository.lockConfig(entity)).thenReturn(Optional.of(new QuoteMirrorRepository.Config(true, 90, 2,
        new StageMachine.Settings(owner, true, manager, true))));
    when(mirrorRepository.lockMapping(mapping)).thenReturn(true);
    when(mirrorRepository.provenanceMatches(mapping)).thenReturn(true);
    when(mirrorRepository.lockQuote(entity, quote.id())).thenReturn(Optional.empty());
    when(mirrorRepository.insert(any(), any(), any(), any(), any(), anyString())).thenReturn(item);
    QuoteSync.Source source = (ctx, status, page, since) -> new QuoteSync.Page(
        status == XeroQuoteClient.Status.ACCEPTED ? List.of(quote) : List.of(), QuoteSync.Continuation.COMPLETE);
    var realSync = new QuoteSync(new QuoteMirrorService(mirrorRepository, Clock.fixed(now, ZoneOffset.UTC)), source,
        (ctx, row) -> QuoteMirrorService.InvoiceMatch.NOT_FOUND);
    var connected = new GreenLineSyncService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), repository, realSync, connections, entities, Clock.fixed(now, ZoneOffset.UTC));
    when(repository.begin(entity, "MANUAL", actor, now)).thenReturn(run);
    when(connections.authorisedAccess(user, entity)).thenReturn(access);
    assertThat(connected.runManual(user, entity)).isEqualTo(run);
    var state = new StageMachine.State(WorkItemStage.TO_SCHEDULE, manager, null, null, false, Set.of());
    verify(mirrorRepository).insert(eq(mapping), eq(quote), eq(state), eq(now), isNull(), eq("BACKFILL"));
    verify(repository).succeed(eq(entity), eq(run), eq(access), argThat(result -> result.created() == 1), eq(now));
  }

  private final InvoiceStatusRefresh invoiceStatuses = mock(InvoiceStatusRefresh.class);

  private GreenLineSyncService withInvoiceStatuses() {
    return new GreenLineSyncService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), repository, sync, connections, entities, Clock.fixed(now, ZoneOffset.UTC), null, null, invoiceStatuses);
  }

  private void quotesSucceed(String trigger, UUID triggeredBy) {
    when(repository.begin(entity, trigger, triggeredBy, now)).thenReturn(run);
    when(connections.authorisedAccess(user, entity)).thenReturn(access);
    when(connections.systemAccess(entity)).thenReturn(access);
    when(sync.run(eq(entity), any(), isNull())).thenReturn(new QuoteSync.Result(0, 0, 0, 0, 0, 0, true));
  }

  @Test void glStatus09_manualAndScheduledSyncBothCheckInvoiceStatus() {
    quotesSucceed("MANUAL", actor);
    quotesSucceed("SCHEDULED", null);
    when(invoiceStatuses.refresh(eq(entity), any())).thenReturn(new InvoiceStatusRefresh.Result(1, 0, 0));
    assertThat(withInvoiceStatuses().runManual(user, entity)).isEqualTo(run);
    when(repository.claimDue(now)).thenReturn(List.of(entity));
    withInvoiceStatuses().runScheduledDue();
    verify(invoiceStatuses, times(2)).refresh(eq(entity), any());
  }

  @Test void glStatus09_invoiceStatusIsCheckedEvenWhenTheQuoteSyncFails() {
    quotesSucceed("MANUAL", actor);
    when(sync.run(eq(entity), any(), isNull())).thenThrow(new ApiFailure(HttpStatus.CONFLICT,
        "QUOTE_SYNC_COMPLETENESS_UNVERIFIED", "Not verified."));
    when(invoiceStatuses.refresh(eq(entity), any())).thenReturn(new InvoiceStatusRefresh.Result(1, 0, 0));
    assertThatThrownBy(() -> withInvoiceStatuses().runManual(user, entity))
        .isInstanceOfSatisfying(ApiFailure.class, error -> assertThat(error.code()).isEqualTo("QUOTE_SYNC_COMPLETENESS_UNVERIFIED"));
    verify(invoiceStatuses).refresh(eq(entity), any());
  }

  @Test void glStatus09_aRefusedSyncChecksNothing() {
    when(repository.begin(entity, "MANUAL", actor, now))
        .thenThrow(new ApiFailure(HttpStatus.TOO_MANY_REQUESTS, "SYNC_RATE_LIMITED", "Wait."));
    assertThatThrownBy(() -> withInvoiceStatuses().runManual(user, entity)).isInstanceOf(ApiFailure.class);
    verifyNoInteractions(invoiceStatuses);
  }

  @Test void glStatus09_uncheckedInvoicesAreReported() {
    quotesSucceed("MANUAL", actor);
    when(invoiceStatuses.refresh(eq(entity), any())).thenReturn(new InvoiceStatusRefresh.Result(1, 1, 0));
    assertThatThrownBy(() -> withInvoiceStatuses().runManual(user, entity))
        .isInstanceOfSatisfying(ApiFailure.class, error -> assertThat(error.code()).isEqualTo("INVOICE_STATUS_PARTIAL"));
  }

  @Test void glStatus09_invoicesLeftForTheNextSyncAreReported() {
    quotesSucceed("MANUAL", actor);
    when(invoiceStatuses.refresh(eq(entity), any())).thenReturn(new InvoiceStatusRefresh.Result(1, 0, 2));
    assertThatThrownBy(() -> withInvoiceStatuses().runManual(user, entity))
        .isInstanceOfSatisfying(ApiFailure.class, error -> assertThat(error.code()).isEqualTo("INVOICE_STATUS_REMAINING"));
  }

  @Test void glStatus09_unexpectedInvoiceCheckErrorsAreRedacted() {
    quotesSucceed("MANUAL", actor);
    when(invoiceStatuses.refresh(eq(entity), any())).thenThrow(new IllegalStateException("private upstream content"));
    assertThatThrownBy(() -> withInvoiceStatuses().runManual(user, entity))
        .isInstanceOfSatisfying(ApiFailure.class, error -> {
          assertThat(error.code()).isEqualTo("INVOICE_STATUS_CHECK_FAILED");
          assertThat(error.getMessage()).doesNotContain("private upstream content");
        });
  }

  @Test void gl25_xeroFailureDoesNotPreventIndependentVworkRun() {
    var vwork = mock(VworkSync.class);
    var vworkConnections = mock(VworkConnectionService.class);
    var jobRun = UUID.randomUUID();
    var jobAccess = new VworkConnectionService.Access("1", new VworkCredential("synthetic"), new MockVworkClient(), true);
    var both = new GreenLineSyncService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), repository, sync, connections, entities, Clock.fixed(now, ZoneOffset.UTC), vwork, vworkConnections);
    when(repository.begin(entity, "MANUAL", actor, now)).thenReturn(run);
    when(repository.beginVwork(entity, "MANUAL", actor, now)).thenReturn(jobRun);
    when(connections.authorisedAccess(user, entity)).thenReturn(access);
    when(vworkConnections.syncAccess()).thenReturn(jobAccess);
    when(sync.run(eq(entity), any(), isNull())).thenThrow(new ApiFailure(HttpStatus.CONFLICT,
        "QUOTE_SYNC_COMPLETENESS_UNVERIFIED", "Not verified."));
    when(vwork.run(eq(entity), any())).thenReturn(new VworkSync.Result(1, 1, 0));
    assertThatThrownBy(() -> both.runManual(user, entity)).isInstanceOf(ApiFailure.class);
    verify(repository).fail(entity, run, "QUOTE_SYNC_COMPLETENESS_UNVERIFIED", null, now);
    verify(repository).succeedVwork(entity, jobRun, jobAccess, new VworkSync.Result(1, 1, 0), now);
  }

  @Test void gl25_vworkFailureDoesNotEraseACompletedXeroRun() {
    var vwork = mock(VworkSync.class);
    var vworkConnections = mock(VworkConnectionService.class);
    var jobRun = UUID.randomUUID();
    var both = new GreenLineSyncService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), repository, sync, connections, entities, Clock.fixed(now, ZoneOffset.UTC), vwork, vworkConnections);
    when(repository.begin(entity, "MANUAL", actor, now)).thenReturn(run);
    when(repository.beginVwork(entity, "MANUAL", actor, now)).thenReturn(jobRun);
    when(connections.authorisedAccess(user, entity)).thenReturn(access);
    when(sync.run(eq(entity), any(), isNull())).thenReturn(new QuoteSync.Result(1, 1, 0, 0, 0, 0, true));
    when(vworkConnections.syncAccess()).thenThrow(new VworkFailure("VWORK_PROVIDER_FAILED", "private body", 503, null));
    assertThatThrownBy(() -> both.runManual(user, entity)).isInstanceOf(ApiFailure.class).hasMessageNotContaining("private body");
    verify(repository).succeed(eq(entity), eq(run), eq(access), any(), eq(now));
    verify(repository).failVwork(entity, jobRun, "VWORK_PROVIDER_FAILED", 503, now);
  }

  @Test void glSync10_workflowRunReportsEachStepInsteadOfStoppingAtTheFirstFailure() {
    quotesSucceed("MANUAL", actor);
    when(sync.run(eq(entity), any(), isNull())).thenThrow(new ApiFailure(HttpStatus.CONFLICT,
        "QUOTE_SYNC_COMPLETENESS_UNVERIFIED", "Not verified."));
    when(invoiceStatuses.refresh(eq(entity), any())).thenReturn(new InvoiceStatusRefresh.Result(1, 1, 0));
    var outcome = withInvoiceStatuses().runWorkflow(user, entity);
    assertThat(outcome.xeroRun()).isNull();
    assertThat(outcome.quotes().code()).isEqualTo("QUOTE_SYNC_COMPLETENESS_UNVERIFIED");
    assertThat(outcome.vwork()).isNull();
    assertThat(outcome.invoiceStatuses().code()).isEqualTo("INVOICE_STATUS_PARTIAL");
  }

  @Test void glSync10_aRefusedWorkflowRunThrowsAndChecksNothing() {
    when(repository.begin(entity, "MANUAL", actor, now))
        .thenThrow(new ApiFailure(HttpStatus.CONFLICT, "SYNC_IN_PROGRESS", "Busy."));
    assertThatThrownBy(() -> withInvoiceStatuses().runWorkflow(user, entity))
        .isInstanceOfSatisfying(ApiFailure.class, error -> assertThat(error.code()).isEqualTo("SYNC_IN_PROGRESS"));
    verifyNoInteractions(invoiceStatuses, sync);
  }

  @Test void glSync10_onlyFinanceRolesAndTheDesignatedServiceManagerMayRun() {
    var standard = new CurrentUser(actor.toString(), Role.STANDARD_USER);
    assertThat(service.mayRun(user, entity)).isTrue();
    assertThat(service.mayRun(new CurrentUser(actor.toString(), Role.FINANCIAL_ADMIN), entity)).isTrue();
    assertThat(service.mayRun(standard, entity)).isFalse();
    when(repository.isServiceManager(entity, actor)).thenReturn(true);
    assertThat(service.mayRun(standard, entity)).isTrue();
    verify(entities, times(4)).get(any(), eq(entity));
    verify(repository, never()).begin(any(), any(), any(), any());
  }

  @Test void glSync10_anEntityTheUserCannotSeeIsRefusedBeforeAnySync() {
    when(entities.get(user, entity)).thenThrow(new org.springframework.security.access.AccessDeniedException("No access."));
    assertThatThrownBy(() -> service.mayRun(user, entity))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(() -> service.runWorkflow(user, entity))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    verifyNoInteractions(repository, sync, connections);
  }
}
