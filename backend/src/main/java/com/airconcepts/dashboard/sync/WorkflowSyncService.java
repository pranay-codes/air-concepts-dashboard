package com.airconcepts.dashboard.sync;

import com.airconcepts.dashboard.forecast.sync.ForecastDocumentRepository;
import com.airconcepts.dashboard.forecast.sync.ForecastSyncService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.security.RequestAccessPolicy;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.State;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.Status;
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
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

/**
 * GL-SYNC-10: the one entry point for syncing an entity. It orchestrates the existing services, which keep their own
 * authorisation, run records, database locks and provider handling. Progress is held in memory on the single API host.
 *
 * <p>DEF-087 follow-up: starting a run needs Service Requests or Forecasting write access, and a run has every step.
 *
 * <p>The workflow steps depend on each other and run in order. The forecast mirror is independent and has its own lane, so
 * it runs alongside them. Each lane is a single thread: entities are synced one after another, which keeps one click from
 * multiplying calls against the shared vWork connection or Xero's limits.
 */
public class WorkflowSyncService implements AutoCloseable {
  static final Duration COOLDOWN = Duration.ofSeconds(60);
  private static final Logger log = LoggerFactory.getLogger(WorkflowSyncService.class);
  private static final List<Step> WORKFLOW_STEPS = List.of(Step.QUOTES, Step.VWORK_JOBS, Step.INVOICE_STATUS);

  private final ModulePermissionService permissions;
  private final GreenLineSyncService workflow;
  private final ForecastSyncService forecast;
  private final GreenLineSyncRunRepository workflowRuns;
  private final ForecastDocumentRepository forecastRuns;
  private final Clock clock;
  private final Executor workflowLane;
  private final Executor forecastLane;
  private final Map<UUID, Run> latest = new ConcurrentHashMap<>();

  public WorkflowSyncService(ModulePermissionService permissions, GreenLineSyncService workflow, ForecastSyncService forecast, GreenLineSyncRunRepository workflowRuns,
      ForecastDocumentRepository forecastRuns, Clock clock, Executor workflowLane, Executor forecastLane) {
    this.permissions = permissions; this.workflow = workflow; this.forecast = forecast; this.workflowRuns = workflowRuns; this.forecastRuns = forecastRuns;
    this.clock = clock; this.workflowLane = workflowLane; this.forecastLane = forecastLane;
  }

  public Status status(CurrentUser user, UUID entity) {
    return view(entity, maySync(user, entity), latest.get(entity));
  }

  /** Starts a sync, or joins the one already running, and returns without waiting for it. */
  public Status start(CurrentUser user, UUID entity) {
    if (!maySync(user, entity)) throw new AccessDeniedException("You cannot sync this entity.");
    Instant now = clock.instant();
    Run[] created = new Run[1];
    Run run = latest.compute(entity, (id, previous) -> {
      if (previous != null && previous.running()) return previous;
      if (previous != null && now.isBefore(previous.startedAt.plus(COOLDOWN)))
        throw new ApiFailure(HttpStatus.TOO_MANY_REQUESTS, "SYNC_RATE_LIMITED", "Wait one minute before syncing again.");
      created[0] = new Run(now);
      return created[0];
    });
    if (created[0] != null) dispatch(user, entity, run);
    return view(entity, true, run);
  }

  /**
   * Checks entity access first, so nothing about an unavailable entity is read. {@code mayRun} also admits the designated
   * Service Manager, who may run the workflow on its own but not this combined sync, so the write grant is checked here.
   */
  private boolean maySync(CurrentUser user, UUID entity) {
    return workflow.mayRun(user, entity) && RequestAccessPolicy.maySync(permissions, user);
  }

  private void dispatch(CurrentUser user, UUID entity, Run run) {
    submit(workflowLane, run, WORKFLOW_STEPS, () -> runWorkflow(user, entity, run));
    submit(forecastLane, run, List.of(Step.FORECAST), () -> {
      if (permissions.effective(user, "forecast").allowsWrite()) forecast.runManual(user, entity);
      else forecast.runForWorkflowSync(user, entity);
      finish(run, Step.FORECAST, StepState.SUCCEEDED, null);
    });
  }

  private void runWorkflow(CurrentUser user, UUID entity, Run run) {
    try {
      var outcome = workflow.runWorkflow(user, entity);
      finish(run, Step.QUOTES, outcome.quotes());
      finish(run, Step.VWORK_JOBS, outcome.vwork());
      finish(run, Step.INVOICE_STATUS, outcome.invoiceStatuses());
    } catch (ApiFailure refused) {
      if (!"GREEN_LINE_DISABLED".equals(refused.code())) throw refused;
      WORKFLOW_STEPS.forEach(step -> finish(run, step, StepState.SKIPPED, refused.code()));
    }
  }

  /** Whatever happens, no step is left pending: a run that never ends would block every later sync. */
  private void submit(Executor lane, Run run, List<Step> steps, Runnable work) {
    try {
      lane.execute(() -> {
        String code = "SYNC_FAILED";
        try {
          work.run();
        } catch (ApiFailure failure) {
          code = failure.code();
        } catch (AccessDeniedException denied) {
          code = "ACCESS_DENIED";
        } catch (RuntimeException failure) {
          log.warn("Workflow sync step failed unexpectedly: {}", failure.getClass().getSimpleName());
        } finally {
          abandon(run, steps, code);
        }
      });
    } catch (RejectedExecutionException closing) {
      abandon(run, steps, "SYNC_FAILED");
    }
  }

  private void abandon(Run run, List<Step> steps, String code) {
    steps.forEach(step -> run.finishPending(step, code, clock.instant()));
  }

  private void finish(Run run, Step step, ApiFailure failure) {
    finish(run, step, failure == null ? StepState.SUCCEEDED : StepState.FAILED, failure == null ? null : failure.code());
  }

  private void finish(Run run, Step step, StepState state, String code) {
    run.finish(new StepResult(step, state, code), clock.instant());
  }

  /** Forecast progress and freshness are only for users with a sync write grant. */
  private Status view(UUID entity, boolean maySync, Run run) {
    Instant lastSuccess = lastSuccess(entity, maySync);
    if (run == null) return new Status(entity, State.IDLE, maySync, null, null, null, lastSuccess, List.of());
    Snapshot snapshot = run.snapshot();
    var steps = snapshot.steps().stream().filter(step -> maySync || step.step() != Step.FORECAST).toList();
    State state = state(steps);
    return new Status(entity, state, maySync, run.id, run.startedAt,
        state == State.RUNNING ? null : snapshot.finishedAt(), lastSuccess, steps);
  }

  private static State state(List<StepResult> steps) {
    if (steps.stream().anyMatch(step -> step.state() == StepState.PENDING)) return State.RUNNING;
    if (steps.stream().noneMatch(step -> step.state() == StepState.FAILED)) return State.SUCCEEDED;
    return steps.stream().anyMatch(step -> step.state() == StepState.SUCCEEDED) ? State.PARTIAL : State.FAILED;
  }

  /**
   * The time since which every source that applies has synced successfully: the oldest of their latest successes, read from
   * the durable run records, so it includes scheduled syncs and survives a restart. Null until each one has succeeded.
   */
  private Instant lastSuccess(UUID entity, boolean includeForecast) {
    var times = new ArrayList<Instant>();
    if (workflowRuns.workflowEnabled(entity)) {
      var status = workflowRuns.status(entity);
      times.add(finished(status.xero()));
      times.add(finished(status.vwork()));
    }
    if (includeForecast) times.add(forecastRuns.lastSuccess(entity));
    if (times.stream().anyMatch(Objects::isNull)) return null;
    return times.stream().min(Instant::compareTo).orElse(null);
  }

  private static Instant finished(GreenLineSyncViews.SystemStatus system) {
    return system.lastSuccess() == null ? null : system.lastSuccess().finishedAt();
  }

  @Override public void close() {
    shutdown(workflowLane);
    shutdown(forecastLane);
  }

  private static void shutdown(Executor lane) {
    if (lane instanceof ExecutorService service) service.shutdownNow();
  }

  private record Snapshot(List<StepResult> steps, Instant finishedAt) {}

  private static final class Run {
    private final UUID id = UUID.randomUUID();
    private final Instant startedAt;
    private final Map<Step, StepResult> steps = new EnumMap<>(Step.class);
    private Instant finishedAt;

    Run(Instant startedAt) {
      this.startedAt = startedAt;
      WORKFLOW_STEPS.forEach(this::pending);
      pending(Step.FORECAST);
    }

    private void pending(Step step) { steps.put(step, new StepResult(step, StepState.PENDING, null)); }

    synchronized boolean running() { return finishedAt == null; }

    synchronized void finish(StepResult result, Instant now) {
      steps.put(result.step(), result);
      if (steps.values().stream().noneMatch(step -> step.state() == StepState.PENDING)) finishedAt = now;
    }

    synchronized void finishPending(Step step, String code, Instant now) {
      var current = steps.get(step);
      if (current != null && current.state() == StepState.PENDING) finish(new StepResult(step, StepState.FAILED, code), now);
    }

    synchronized Snapshot snapshot() { return new Snapshot(List.copyOf(steps.values()), finishedAt); }
  }
}
