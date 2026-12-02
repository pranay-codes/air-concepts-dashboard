package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VworkJobRecorderTest {
  private final UUID entity = UUID.randomUUID(), jobUuid = UUID.randomUUID();
  private final Instant now = JobRows.NOW;
  private final VworkJobRepository repository = mock(VworkJobRepository.class);
  private final VworkJobRecorder recorder = new VworkJobRecorder(repository, 7);

  private VworkClient.Job job(VworkClient.Status status, Instant completed) {
    return new VworkClient.Job("55", "J-55", null, null, status, "Worker", now.minusSeconds(7200), completed, Set.of("9001"), List.of(), "Customer", "Install");
  }

  @Test void glvj03_aJobWithNoQuoteIsRecordedWithItsVworkStatusUnchanged() {
    when(repository.lockByVworkId("55")).thenReturn(Optional.empty());
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.insert(any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(jobUuid);
    var result = recorder.record(entity, job(VworkClient.Status.ASSIGNED, null), now, VworkJobSink.Source.WEBHOOK);
    assertThat(result.disposition()).isEqualTo(VworkJobRecorder.Disposition.CREATED);
    assertThat(result.evaluate()).isFalse();
    verify(repository).insert(entity, "55", "J-55", "Customer", "Install", "ASSIGNED", "Worker", now.minusSeconds(7200), null, false, null, now);
    verify(repository).event(entity, jobUuid, null, "WEBHOOK", "JOB_OBSERVED", "ASSIGNED", null, "ASSIGNED");
  }

  @Test void glvj03_theQuotesCustomerFillsInWhenVworkReportsNone() {
    when(repository.lockByVworkId("55")).thenReturn(Optional.empty());
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.of(new VworkJobRepository.QuoteLink(UUID.randomUUID(), UUID.randomUUID(), "Q-1", "ACCEPTED",
        "JOB_CREATED", UUID.randomUUID(), "Quote customer", "J-55")));
    when(repository.insert(any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(jobUuid);
    var noCustomer = new VworkClient.Job("55", "J-55", null, null, VworkClient.Status.UNASSIGNED, null, null, null, Set.of("9001"), List.of());
    recorder.record(entity, noCustomer, now, VworkJobSink.Source.SYNC);
    verify(repository).insert(eq(entity), eq("55"), eq("J-55"), eq("Quote customer"), isNull(), eq("UNASSIGNED"), isNull(), isNull(), isNull(), eq(false), isNull(), eq(now));
  }

  @Test void glvj04_aJobFirstSeenCompletedRecentlyNeedsTheWorkflowAndIsNotHistoric() {
    when(repository.lockByVworkId("55")).thenReturn(Optional.empty());
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.insert(any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(jobUuid);
    var result = recorder.record(entity, job(VworkClient.Status.COMPLETED, now.minusSeconds(600)), now, VworkJobSink.Source.WEBHOOK);
    assertThat(result.evaluate()).isTrue();
    verify(repository).insert(eq(entity), eq("55"), any(), any(), any(), eq("COMPLETED"), any(), any(), any(), eq(false), eq(now), eq(now));
    verify(repository).event(entity, jobUuid, null, "WEBHOOK", "JOB_COMPLETED", "COMPLETED", null, "COMPLETED");
  }

  @Test void glvj04_aJobCompletedLongBeforeItWasSeenIsHistoricSoItIsAssignedButNeverEmailed() {
    when(repository.lockByVworkId("55")).thenReturn(Optional.empty());
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.insert(any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(jobUuid);
    recorder.record(entity, job(VworkClient.Status.COMPLETED, now.minusSeconds(30L * 24 * 3600)), now, VworkJobSink.Source.BACKFILL);
    verify(repository).insert(eq(entity), eq("55"), any(), any(), any(), eq("COMPLETED"), any(), any(), any(), eq(true), eq(now), eq(now));
  }

  @Test void glvj04_aCompletedJobWithNoStepTimeIsHistoricOnlyWhenFoundByTheBackfill() {
    when(repository.lockByVworkId("55")).thenReturn(Optional.empty());
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.insert(any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(jobUuid);
    recorder.record(entity, job(VworkClient.Status.COMPLETED, null), now, VworkJobSink.Source.BACKFILL);
    verify(repository).insert(eq(entity), eq("55"), any(), any(), any(), eq("COMPLETED"), any(), any(), any(), eq(true), any(), any());
    clearInvocations(repository);
    when(repository.lockByVworkId("56")).thenReturn(Optional.empty());
    when(repository.quoteFor(entity, "56")).thenReturn(Optional.empty());
    when(repository.insert(any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(jobUuid);
    recorder.record(entity, new VworkClient.Job("56", "J-56", null, null, VworkClient.Status.COMPLETED, null, null, null), now, VworkJobSink.Source.WEBHOOK);
    verify(repository).insert(eq(entity), eq("56"), any(), any(), any(), eq("COMPLETED"), any(), any(), any(), eq(false), any(), any());
  }

  @Test void glvj09_anOlderOrIdenticalReadNeverOverwritesANewerOne() {
    var existing = JobRows.completed(entity, "55", InvoicingStatus.READY_TO_INVOICE, null, null, 3);
    when(repository.lockByVworkId("55")).thenReturn(Optional.of(existing));
    var older = recorder.record(entity, job(VworkClient.Status.ASSIGNED, null), existing.fetchedAt().minusSeconds(5), VworkJobSink.Source.WEBHOOK);
    var same = recorder.record(entity, job(VworkClient.Status.ASSIGNED, null), existing.fetchedAt(), VworkJobSink.Source.SYNC);
    assertThat(older.disposition()).isEqualTo(VworkJobRecorder.Disposition.STALE);
    assertThat(same.disposition()).isEqualTo(VworkJobRecorder.Disposition.STALE);
    verify(repository, never()).updateObserved(any(), anyInt(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any());
  }

  @Test void glvj01_aJobBelongsToOneEntityAndAnotherEntitysReadIsIgnored() {
    var existing = JobRows.completed(UUID.randomUUID(), "55", InvoicingStatus.READY_TO_INVOICE, null, null, 3);
    when(repository.lockByVworkId("55")).thenReturn(Optional.of(existing));
    assertThat(recorder.record(entity, job(VworkClient.Status.COMPLETED, now), now, VworkJobSink.Source.SYNC).disposition())
        .isEqualTo(VworkJobRecorder.Disposition.OTHER_ENTITY);
    verify(repository, never()).updateObserved(any(), anyInt(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any());
  }

  @Test void glvj04_completionOfAKnownJobRecordsTheStatusChangeAndAsksForTheWorkflowOnce() {
    var existing = JobRows.withStatus(JobRows.completed(entity, "55", InvoicingStatus.NOT_COMPLETED, null, null, 2), "STARTED");
    when(repository.lockByVworkId("55")).thenReturn(Optional.of(existing));
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.updateObserved(any(), anyInt(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(1);
    var result = recorder.record(entity, job(VworkClient.Status.COMPLETED, now.minusSeconds(60)), now, VworkJobSink.Source.WEBHOOK);
    assertThat(result.disposition()).isEqualTo(VworkJobRecorder.Disposition.UPDATED);
    assertThat(result.evaluate()).isTrue();
    verify(repository).event(entity, existing.id(), null, "WEBHOOK", "STATUS_CHANGED", "COMPLETED", "STARTED", "COMPLETED");
    verify(repository).event(entity, existing.id(), null, "WEBHOOK", "JOB_COMPLETED", "COMPLETED", "STARTED", "COMPLETED");
  }

  @Test void glvj04_aJobAlreadyInTheFinanceQueueIsNotEvaluatedAgainByEveryUnchangedRead() {
    var existing = JobRows.completed(entity, "55", InvoicingStatus.READY_TO_INVOICE, UUID.randomUUID(), null, 2);
    when(repository.lockByVworkId("55")).thenReturn(Optional.of(existing));
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.updateObserved(any(), anyInt(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(1);
    var result = recorder.record(entity, job(VworkClient.Status.COMPLETED, existing.completedAt()), now, VworkJobSink.Source.SYNC);
    assertThat(result.evaluate()).isFalse();
    verify(repository, never()).event(any(), any(), any(), any(), eq("STATUS_CHANGED"), any(), any(), any());
  }

  @Test void glvj04_aReopenedJobAwaitingAnInvoiceIsEvaluatedSoItLeavesTheQueue() {
    var existing = JobRows.completed(entity, "55", InvoicingStatus.READY_TO_INVOICE, UUID.randomUUID(), null, 2);
    when(repository.lockByVworkId("55")).thenReturn(Optional.of(existing));
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.updateObserved(any(), anyInt(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(1);
    assertThat(recorder.record(entity, job(VworkClient.Status.STARTED, null), now, VworkJobSink.Source.WEBHOOK).evaluate()).isTrue();
  }

  @Test void glvj09_aConcurrentChangeSurfacesAsAFailureSoTheReadIsRetried() {
    var existing = JobRows.completed(entity, "55", InvoicingStatus.NOT_COMPLETED, null, null, 2);
    when(repository.lockByVworkId("55")).thenReturn(Optional.of(existing));
    when(repository.quoteFor(entity, "55")).thenReturn(Optional.empty());
    when(repository.updateObserved(any(), anyInt(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(0);
    assertThatThrownBy(() -> recorder.record(entity, job(VworkClient.Status.COMPLETED, now), now, VworkJobSink.Source.SYNC))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test void glvj03_aJobWithoutAnIdOrStatusIsRejected() {
    assertThatThrownBy(() -> recorder.record(entity, new VworkClient.Job(" ", null, null, null, VworkClient.Status.ASSIGNED, null, null, null), now, VworkJobSink.Source.SYNC))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> recorder.record(entity, new VworkClient.Job("5", null, null, null, null, null, null, null), now, VworkJobSink.Source.SYNC))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test void glvj03_aJobDeletedInVworkIsMarkedAndTheNewestReadWins() {
    var existing = JobRows.completed(entity, "55", InvoicingStatus.READY_TO_INVOICE, null, null, 4);
    when(repository.lockInEntity(entity, "55")).thenReturn(Optional.of(existing));
    when(repository.markDeleted(existing.id(), 4, now)).thenReturn(1);
    assertThat(recorder.markDeleted(entity, "55", now)).isTrue();
    verify(repository).event(entity, existing.id(), null, "SYNC", "JOB_DELETED", null, "COMPLETED", "DELETED");
    assertThat(recorder.markDeleted(entity, "55", existing.fetchedAt().minusSeconds(1))).isFalse();
  }
}
