package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GL-VJ-03, GL-VJ-04, GL-VJ-12: ingestion records every job, runs the workflow only when needed, and never loses a recorded job. */
class VworkJobIngestTest {
  private final UUID entity = UUID.randomUUID();
  private final VworkJobRecorder recorder = mock(VworkJobRecorder.class);
  private final AutomaticDraftInvoice workflow = mock(AutomaticDraftInvoice.class);
  private final VworkJobRepository repository = mock(VworkJobRepository.class);
  private final VworkJobIngest ingest = new VworkJobIngest(recorder, workflow, repository, 90);
  private final VworkClient.Job job = new VworkClient.Job("55", "J-55", null, null, VworkClient.Status.COMPLETED, "Worker", null, null);

  @Test void glvj04_aCompletedJobThatNeedsEvaluationRunsTheWorkflowAfterItIsRecorded() {
    when(recorder.record(entity, job, JobRows.NOW, VworkJobSink.Source.WEBHOOK)).thenReturn(new VworkJobRecorder.Recorded(VworkJobRecorder.Disposition.CREATED, true));
    ingest.observe(entity, job, JobRows.NOW, VworkJobSink.Source.WEBHOOK);
    var order = inOrder(recorder, workflow);
    order.verify(recorder).record(entity, job, JobRows.NOW, VworkJobSink.Source.WEBHOOK);
    order.verify(workflow).evaluate(entity, "55");
  }

  @Test void glvj04_aJobThatNeedsNoEvaluationNeverCallsXero() {
    when(recorder.record(any(), any(), any(), any())).thenReturn(new VworkJobRecorder.Recorded(VworkJobRecorder.Disposition.UNCHANGED, false));
    ingest.observe(entity, job, JobRows.NOW, VworkJobSink.Source.SYNC);
    verifyNoInteractions(workflow);
  }

  @Test void glvj09_aWorkflowFailureNeverUndoesOrHidesTheRecordedJob() {
    when(recorder.record(any(), any(), any(), any())).thenReturn(new VworkJobRecorder.Recorded(VworkJobRecorder.Disposition.CREATED, true));
    when(workflow.evaluate(entity, "55")).thenThrow(new IllegalStateException("xero down"));
    ingest.observe(entity, job, JobRows.NOW, VworkJobSink.Source.SYNC);
    verify(recorder).record(entity, job, JobRows.NOW, VworkJobSink.Source.SYNC);
  }

  @Test void glvj03_aRecordingFailureSurfacesSoTheReadIsRepeated() {
    when(recorder.record(any(), any(), any(), any())).thenThrow(new IllegalStateException("database"));
    assertThatThrownBy(() -> ingest.observe(entity, job, JobRows.NOW, VworkJobSink.Source.SYNC)).isInstanceOf(IllegalStateException.class);
    verifyNoInteractions(workflow);
  }

  @Test void glvj04_backfillUsesTheConfiguredWindowAndCompletesOnce() {
    when(repository.backfillFrom(entity, JobRows.NOW, 90)).thenReturn(Optional.of(JobRows.NOW.minusSeconds(90L * 86400)));
    assertThat(ingest.backfillFrom(entity, JobRows.NOW)).contains(JobRows.NOW.minusSeconds(90L * 86400));
    ingest.backfillComplete(entity, Instant.parse("2026-12-02T02:00:00Z"));
    verify(repository).backfillComplete(entity, Instant.parse("2026-12-02T02:00:00Z"));
  }

  @Test void glvj04_theBackfillWindowIsBoundedToAYear() {
    var wide = new VworkJobIngest(recorder, workflow, repository, 100000);
    when(repository.backfillFrom(entity, JobRows.NOW, 365)).thenReturn(Optional.empty());
    assertThat(wide.backfillFrom(entity, JobRows.NOW)).isEmpty();
    verify(repository).backfillFrom(entity, JobRows.NOW, 365);
  }

  @Test void glvj03_aDeletedJobIsPassedToTheRecorder() {
    ingest.deleted(entity, "55", JobRows.NOW);
    verify(recorder).markDeleted(entity, "55", JobRows.NOW);
  }
}
