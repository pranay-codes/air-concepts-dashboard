package com.airconcepts.dashboard.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.forecast.ForecastAccess;
import com.airconcepts.dashboard.forecast.sync.ForecastDocumentRepository;
import com.airconcepts.dashboard.forecast.sync.ForecastSyncService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermission;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleEquivalentGrants;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.State;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.Step;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.StepResult;
import com.airconcepts.dashboard.sync.WorkflowSyncViews.StepState;
import com.airconcepts.dashboard.workitems.sync.GreenLineSyncRunRepository;
import com.airconcepts.dashboard.workitems.sync.GreenLineSyncService;
import com.airconcepts.dashboard.workitems.sync.GreenLineSyncViews;
import com.airconcepts.dashboard.workitems.sync.QuoteSync;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.access.AccessDeniedException;

/** DEF-087 follow-up: Sync Workflows follows the Service Requests and Forecasting write grants, not the legacy role. */
class WorkflowSyncGrantTest {
  private final UUID entity = UUID.randomUUID(), unavailable = UUID.randomUUID(), otherEntity = UUID.randomUUID();
  private final EntityService entities = mock(EntityService.class);
  private final GreenLineSyncRunRepository workflowRuns = mock(GreenLineSyncRunRepository.class);
  private final ForecastDocumentRepository forecastRuns = mock(ForecastDocumentRepository.class);
  private final ForecastSyncService forecast = mock(ForecastSyncService.class);
  private final XeroConnectionService connections = mock(XeroConnectionService.class);
  private final QuoteSync quotes = mock(QuoteSync.class);
  private final Queue<Runnable> lane = new ArrayDeque<>();
  private final Clock clock = Clock.fixed(Instant.parse("2027-01-03T00:00:00Z"), ZoneOffset.UTC);

  @BeforeEach void entityAccess() {
    when(entities.get(any(), any())).thenAnswer(call -> {
      UUID id = call.getArgument(1);
      if (id.equals(unavailable)) throw new AccessDeniedException("Entity unavailable.");
      return new Entity(id, "Synthetic");
    });
    var empty = new GreenLineSyncViews.SystemStatus(null, null, null);
    when(workflowRuns.status(any())).thenReturn(new GreenLineSyncViews.Status(entity, empty, empty));
  }

  private static CurrentUser user(Role role) { return new CurrentUser(UUID.randomUUID().toString(), role); }

  private static ModulePermissionService writes(String module) {
    return RoleEquivalentGrants.of(Map.of(module, ModulePermission.READ_WRITE));
  }

  private GreenLineSyncService workflowFor(ModulePermissionService grants) {
    return new GreenLineSyncService(grants, workflowRuns, quotes, connections, entities, clock);
  }

  private WorkflowSyncService serviceFor(ModulePermissionService grants, GreenLineSyncService workflow) {
    return new WorkflowSyncService(grants, workflow, forecast, workflowRuns, forecastRuns, clock, lane::add, lane::add);
  }

  private GreenLineSyncService succeedingWorkflow(ModulePermissionService grants) {
    var workflow = spy(workflowFor(grants));
    doReturn(new GreenLineSyncService.Outcome(UUID.randomUUID(), null, null, null)).when(workflow).runWorkflow(any(), any());
    return workflow;
  }

  private void runAll() { while (!lane.isEmpty()) lane.remove().run(); }

  @ParameterizedTest
  @CsvSource({"STANDARD_USER,requests", "FINANCIAL_ADMIN,requests", "STANDARD_USER,forecast", "FINANCIAL_ADMIN,forecast"})
  void def087_eitherWriteGrantRunsEveryStepForTheRequestedEntityOnly(Role role, String module) {
    var grants = writes(module);
    var workflow = succeedingWorkflow(grants);
    var service = serviceFor(grants, workflow);
    var caller = user(role);

    assertThat(service.start(caller, entity).steps()).extracting(StepResult::step)
        .containsExactly(Step.QUOTES, Step.VWORK_JOBS, Step.INVOICE_STATUS, Step.FORECAST);
    runAll();

    var finished = service.status(caller, entity);
    assertThat(finished.state()).isEqualTo(State.SUCCEEDED);
    assertThat(finished.steps()).extracting(StepResult::state).containsOnly(StepState.SUCCEEDED).hasSize(4);
    verify(workflow).runWorkflow(caller, entity);
    // A requests-only grant must not go through the forecast-only entry point, which would refuse it.
    if (module.equals("forecast")) verify(forecast).runManual(caller, entity);
    else verify(forecast).runForWorkflowSync(caller, entity);
    verifyNoMoreInteractions(forecast);
    assertThat(service.status(caller, otherEntity).state()).isEqualTo(State.IDLE);
  }

  @ParameterizedTest
  @EnumSource(value = Role.class, names = {"STANDARD_USER", "FINANCIAL_ADMIN"})
  void def087_readOnlyAndUnrelatedGrantsCannotSyncAndSeeNoForecastStatus(Role role) {
    var grants = RoleEquivalentGrants.of(Map.of("requests", ModulePermission.READ_ONLY,
        "forecast", ModulePermission.READ_ONLY, "settings", ModulePermission.READ_WRITE,
        "quotes", ModulePermission.READ_WRITE));
    var workflow = workflowFor(grants);
    var service = serviceFor(grants, workflow);
    var caller = user(role);

    assertThatThrownBy(() -> service.start(caller, entity)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> workflow.runWorkflow(caller, entity)).isInstanceOf(AccessDeniedException.class);
    assertThat(service.status(caller, entity).canSync()).isFalse();
    assertThat(lane).isEmpty();
    verifyNoInteractions(forecast, connections, quotes, forecastRuns);
    verify(workflowRuns, never()).begin(any(), any(), any(), any());
  }

  @ParameterizedTest
  @EnumSource(value = Role.class, names = {"STANDARD_USER", "FINANCIAL_ADMIN"})
  void def087_aWriteGrantDoesNotReachAnUnavailableEntity(Role role) {
    var grants = writes("requests");
    var service = serviceFor(grants, workflowFor(grants));

    assertThatThrownBy(() -> service.start(user(role), unavailable)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.status(user(role), unavailable)).isInstanceOf(AccessDeniedException.class);
    assertThat(lane).isEmpty();
    verifyNoInteractions(forecast, connections, quotes, forecastRuns, workflowRuns);
  }

  @ParameterizedTest
  @EnumSource(value = Role.class, names = {"STANDARD_USER", "FINANCIAL_ADMIN"})
  void def087_theDesignatedServiceManagerRestrictionStaysPerEntity(Role role) {
    var grants = RoleEquivalentGrants.of(Map.of());
    var workflow = workflowFor(grants);
    var caller = user(role);
    when(workflowRuns.isServiceManager(entity, UUID.fromString(caller.subject()))).thenReturn(true);

    assertThat(workflow.mayRun(caller, entity)).isTrue();
    assertThat(workflow.mayRun(caller, otherEntity)).isFalse();
  }

  @ParameterizedTest
  @EnumSource(value = Role.class, names = {"STANDARD_USER", "FINANCIAL_ADMIN"})
  void def087_aServiceManagerWithoutAGrantKeepsTheWorkflowSyncButNotTheCombinedSync(Role role) {
    var grants = RoleEquivalentGrants.of(Map.of());
    var workflow = workflowFor(grants);
    var service = serviceFor(grants, workflow);
    var caller = user(role);
    when(workflowRuns.isServiceManager(entity, UUID.fromString(caller.subject()))).thenReturn(true);

    assertThatThrownBy(() -> service.start(caller, entity)).isInstanceOf(AccessDeniedException.class);
    assertThat(service.status(caller, entity).canSync()).isFalse();
    assertThat(lane).isEmpty();
    verifyNoInteractions(forecast, connections, quotes, forecastRuns);

    // The separate workflow-only sync is unchanged.
    workflow.runManual(caller, entity);
    verify(workflowRuns).begin(eq(entity), eq("MANUAL"), eq(UUID.fromString(caller.subject())), any());
    verifyNoInteractions(forecast);
  }

  @Test void def087_aRequestsGrantOpensOnlyTheSyncStepOfForecasting() {
    var access = new ForecastAccess(entities, writes("requests"));
    var caller = user(Role.STANDARD_USER);

    assertThat(access.requireSync(caller, entity).id()).isEqualTo(entity);
    assertThatThrownBy(() -> access.requireWrite(caller, entity)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> access.requireRead(caller, entity)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> access.requireSync(caller, unavailable)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> new ForecastAccess(entities, writes("quotes")).requireSync(caller, entity))
        .isInstanceOf(AccessDeniedException.class);
  }
}
