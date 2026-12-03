package com.airconcepts.dashboard.sync;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class WorkflowSyncViews {
  private WorkflowSyncViews() {}
  public enum State { IDLE, RUNNING, SUCCEEDED, PARTIAL, FAILED }
  public enum Step { QUOTES, VWORK_JOBS, INVOICE_STATUS, FORECAST }
  public enum StepState { PENDING, SUCCEEDED, FAILED, SKIPPED }

  /** Safe diagnostics only: a step, how it ended and a stable error code. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  @Schema(name = "WorkflowSyncStep", requiredProperties = {"step", "state"})
  public record StepResult(Step step, StepState state, String code) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  @Schema(name = "WorkflowSyncStatus", requiredProperties = {"entityId", "state", "canSync", "steps"})
  public record Status(UUID entityId, State state, boolean canSync, UUID runId, Instant startedAt, Instant finishedAt,
      Instant lastSuccessfulAt, List<StepResult> steps) {}
}
