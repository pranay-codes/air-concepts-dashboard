package com.airconcepts.dashboard.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.forecast.sync.ForecastDocumentRepository;
import com.airconcepts.dashboard.forecast.sync.ForecastSyncService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.State;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.Step;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.StepResult;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.StepState;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.sync.GreenLineSyncRunRepository;
import com.airconcepts.dashboard.workitems.sync.GreenLineSyncService;
import com.airconcepts.dashboard.workitems.sync.GreenLineSyncViews;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

class WorkflowSyncServiceTest {
  private final UUID entity = UUID.randomUUID();
  private final UUID other = UUID.randomUUID();
  private final CurrentUser director = new CurrentUser(UUID.randomUUID().toString(), Role.DIRECTOR);
  private final CurrentUser standard = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);
  private final GreenLineSyncService workflow = mock(GreenLineSyncService.class);
  private final ForecastSyncService forecast = mock(ForecastSyncService.class);
  private final GreenLineSyncRunRepository workflowRuns = mock(GreenLineSyncRunRepository.class);
  private final ForecastDocumentRepository forecastRuns = mock(ForecastDocumentRepository.class);
  private final Queue<Runnable> workflowLane = new ArrayDeque<>();
  private final Queue<Runnable> forecastLane = new ArrayDeque<>();
  private Instant now = Instant.parse("2026-12-03T00:00:00Z");
  private final Clock clock = new Clock() {
    @Override public ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return now; }
  };
  private final WorkflowSyncService service = new WorkflowSyncService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), workflow, forecast, workflowRuns, forecastRuns, clock,
      workflowLane::add, forecastLane::add);

  @BeforeEach void allowed() {
    when(workflow.mayRun(director, entity)).thenReturn(true);
    when(workflow.mayRun(director, other)).thenReturn(true);
    when(workflow.runWorkflow(any(), any())).thenReturn(outcome(null, null, null));
    var empty = new GreenLineSyncViews.SystemStatus(null, null, null);
    when(workflowRuns.status(any())).thenReturn(new GreenLineSyncViews.Status(entity, empty, empty));
  }

  private static ApiFailure failure(String code) { return new ApiFailure(HttpStatus.CONFLICT, code, "synthetic"); }
  private static GreenLineSyncService.Outcome outcome(ApiFailure quotes, ApiFailure vwork, ApiFailure invoices) {
    return new GreenLineSyncService.Outcome(UUID.randomUUID(), quotes, vwork, invoices);
  }
  private void runAll() {
    while (!workflowLane.isEmpty()) workflowLane.remove().run();
    while (!forecastLane.isEmpty()) forecastLane.remove().run();
  }
  private static StepState state(WorkflowSyncViews.Status status, Step step) {
    return status.steps().stream().filter(item -> item.step() == step).map(StepResult::state).findFirst().orElse(null);
  }

  @Test void glSync10_startReturnsBeforeAnyStepRunsThenReportsSuccess() {
    var started = service.start(director, entity);
    assertThat(started.state()).isEqualTo(State.RUNNING);
    assertThat(started.steps()).extracting(StepResult::step)
        .containsExactly(Step.QUOTES, Step.VWORK_JOBS, Step.INVOICE_STATUS, Step.FORECAST);
    verify(workflow, never()).runWorkflow(any(), any());
    verifyNoInteractions(forecast);
    assertThat(workflowLane).hasSize(1);
    assertThat(forecastLane).as("the independent forecast mirror has its own lane").hasSize(1);

    now = now.plusSeconds(30);
    runAll();

    var finished = service.status(director, entity);
    assertThat(finished.state()).isEqualTo(State.SUCCEEDED);
    assertThat(finished.runId()).isEqualTo(started.runId());
    assertThat(finished.finishedAt()).isEqualTo(now);
    verify(workflow).runWorkflow(director, entity);
    verify(forecast).runManual(director, entity);
  }

  @Test void glSync10_oneFailingStepGivesPartialAndDoesNotStopTheOthers() {
    when(workflow.runWorkflow(director, entity)).thenReturn(outcome(null, failure("VWORK_NOT_CONNECTED"), null));
    doThrow(failure("XERO_RATE_LIMITED")).when(forecast).runManual(director, entity);
    service.start(director, entity);
    runAll();
    var status = service.status(director, entity);
    assertThat(status.state()).isEqualTo(State.PARTIAL);
    assertThat(status.steps()).containsExactly(new StepResult(Step.QUOTES, StepState.SUCCEEDED, null),
        new StepResult(Step.VWORK_JOBS, StepState.FAILED, "VWORK_NOT_CONNECTED"),
        new StepResult(Step.INVOICE_STATUS, StepState.SUCCEEDED, null),
        new StepResult(Step.FORECAST, StepState.FAILED, "XERO_RATE_LIMITED"));
  }

  @Test void glSync10_reportsCompleteFailureAndNeverLeavesARunPending() {
    when(workflow.runWorkflow(director, entity)).thenThrow(failure("SYNC_IN_PROGRESS"));
    when(forecast.runManual(director, entity)).thenThrow(new IllegalStateException("synthetic secret detail"));
    service.start(director, entity);
    runAll();
    var status = service.status(director, entity);
    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.steps()).extracting(StepResult::code)
        .containsExactly("SYNC_IN_PROGRESS", "SYNC_IN_PROGRESS", "SYNC_IN_PROGRESS", "SYNC_FAILED");
  }

  @Test void glSync10_disabledWorkflowIsSkippedAndNotAFailure() {
    when(workflow.runWorkflow(director, entity)).thenThrow(failure("GREEN_LINE_DISABLED"));
    service.start(director, entity);
    runAll();
    var status = service.status(director, entity);
    assertThat(status.state()).isEqualTo(State.SUCCEEDED);
    assertThat(state(status, Step.QUOTES)).isEqualTo(StepState.SKIPPED);
    assertThat(state(status, Step.FORECAST)).isEqualTo(StepState.SUCCEEDED);
  }

  @Test void glSync10_repeatedRequestsJoinTheRunningSyncAndAreRateLimitedAfterIt() {
    var first = service.start(director, entity);
    var second = service.start(director, entity);
    assertThat(second.runId()).isEqualTo(first.runId());
    assertThat(workflowLane).hasSize(1);
    assertThat(forecastLane).hasSize(1);
    runAll();
    assertThatThrownBy(() -> service.start(director, entity)).isInstanceOf(ApiFailure.class)
        .extracting("code").isEqualTo("SYNC_RATE_LIMITED");
    assertThat(workflowLane).isEmpty();
    now = now.plus(Duration.ofSeconds(60));
    assertThat(service.start(director, entity).runId()).isNotEqualTo(first.runId());
    verify(workflow, times(1)).runWorkflow(director, entity);
  }

  @Test void glSync10_keepsEachEntityToItsOwnRun() {
    when(workflow.runWorkflow(director, other)).thenReturn(outcome(failure("XERO_NOT_CONNECTED"), null, null));
    var first = service.start(director, entity);
    var second = service.start(director, other);
    assertThat(second.runId()).isNotEqualTo(first.runId());
    runAll();
    assertThat(service.status(director, entity).state()).isEqualTo(State.SUCCEEDED);
    assertThat(service.status(director, other).state()).isEqualTo(State.PARTIAL);
    verify(forecast).runManual(director, entity);
    verify(forecast).runManual(director, other);
  }

  @Test void def087_serviceManagerWithoutAWriteGrantCannotStartAPartialCombinedSync() {
    when(workflow.mayRun(standard, entity)).thenReturn(true);
    assertThatThrownBy(() -> service.start(standard, entity)).isInstanceOf(AccessDeniedException.class);
    var status = service.status(standard, entity);
    assertThat(status.canSync()).isFalse();
    assertThat(status.state()).isEqualTo(State.IDLE);
    assertThat(workflowLane).isEmpty();
    assertThat(forecastLane).isEmpty();
    verify(workflow, never()).runWorkflow(any(), any());
    verifyNoInteractions(forecast);
    verify(forecastRuns, never()).lastSuccess(entity);
  }

  @Test void glSync10_otherUsersCannotStartAndDoNotSeeForecastProgress() {
    assertThatThrownBy(() -> service.start(standard, entity)).isInstanceOf(AccessDeniedException.class);
    assertThat(workflowLane).isEmpty();
    assertThat(forecastLane).isEmpty();
    service.start(director, entity);
    var seen = service.status(standard, entity);
    assertThat(seen.canSync()).isFalse();
    assertThat(seen.steps()).extracting(StepResult::step).doesNotContain(Step.FORECAST);
  }

  @Test void glSync10_entityAccessIsCheckedBeforeAnythingIsReadOrStarted() {
    UUID unavailable = UUID.randomUUID();
    when(workflow.mayRun(director, unavailable)).thenThrow(new AccessDeniedException("unavailable"));
    assertThatThrownBy(() -> service.start(director, unavailable)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.status(director, unavailable)).isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(workflowRuns, forecastRuns, forecast);
    assertThat(workflowLane).isEmpty();
  }

  @Test void glSync10_lastSuccessIsTheOldestApplicableSourceAndNullUntilAllSucceeded() {
    Instant older = now.minusSeconds(3600), newer = now.minusSeconds(60);
    when(workflowRuns.workflowEnabled(entity)).thenReturn(true);
    var succeeded = new GreenLineSyncViews.SystemStatus(null,
        new GreenLineSyncViews.Run(UUID.randomUUID(), "SUCCEEDED", newer, newer, null), null);
    var never = new GreenLineSyncViews.SystemStatus(null, null, null);
    when(workflowRuns.status(entity)).thenReturn(new GreenLineSyncViews.Status(entity, succeeded, never));
    when(forecastRuns.lastSuccess(entity)).thenReturn(older);
    assertThat(service.status(director, entity).lastSuccessfulAt()).isNull();
    when(workflowRuns.status(entity)).thenReturn(new GreenLineSyncViews.Status(entity, succeeded, succeeded));
    assertThat(service.status(director, entity).lastSuccessfulAt()).isEqualTo(older);
    assertThat(service.status(director, entity).state()).isEqualTo(State.IDLE);
  }
}
