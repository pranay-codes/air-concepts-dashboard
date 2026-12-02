package com.airconcepts.dashboard.workitems.sync;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class VworkSyncTest {
  private final UUID entity = UUID.randomUUID(), item = UUID.randomUUID();
  private final VworkMirrorRepository repository = mock(VworkMirrorRepository.class);
  private final VworkMirrorService mirror = mock(VworkMirrorService.class);
  private final MockVworkClient client = new MockVworkClient();
  private final VworkCredential credential = new VworkCredential("synthetic");
  private final VworkConnectionService.Access access = new VworkConnectionService.Access("revision", credential, client, true);

  @Test void gl14_deterministicMockLinksAJobCreatedInVwork() {
    var job = client.create(credential, new VworkClient.NewJob("J-1", "template-a", "Synthetic job", List.of(new VworkClient.ScopeLine("Work", "1"))));
    when(repository.candidates(entity)).thenReturn(List.of(new VworkMirrorRepository.Candidate(item, "J-1", null)));
    when(repository.templateOwners()).thenReturn(Map.of("template-a", entity));
    when(repository.linkedJobs()).thenReturn(Set.of());
    new VworkSync(repository, mirror).run(entity, () -> access);
    verify(mirror).apply(entity, item, "revision", job);
  }

  @Test void gl06_otherEntityTemplateNeverLinks() {
    client.create(credential, new VworkClient.NewJob("J-1", "template-b", "Synthetic job", List.of(new VworkClient.ScopeLine("Work", "1"))));
    when(repository.candidates(entity)).thenReturn(List.of(new VworkMirrorRepository.Candidate(item, "J-1", null)));
    when(repository.templateOwners()).thenReturn(Map.of("template-b", UUID.randomUUID()));
    when(repository.linkedJobs()).thenReturn(Set.of());
    new VworkSync(repository, mirror).run(entity, () -> access);
    verifyNoInteractions(mirror);
  }

  @Test void gl14_unverifiedLiveReferenceSearchIsNotTreatedAsComplete() {
    when(repository.candidates(entity)).thenReturn(List.of(new VworkMirrorRepository.Candidate(item, "J-1", null)));
    var unverified = new VworkConnectionService.Access("revision", credential, client, false);
    assertThatThrownBy(() -> new VworkSync(repository, mirror).run(entity, () -> unverified))
        .isInstanceOfSatisfying(com.airconcepts.dashboard.web.ApiFailure.class,
            failure -> assertThat(failure.code()).isEqualTo("VWORK_SEARCH_UNVERIFIED"));
    verifyNoInteractions(mirror);
  }
  @Test void gl06_connectionRotationStopsBeforeAnyProviderReadOrMutation() {
    when(repository.candidates(entity)).thenReturn(List.of(new VworkMirrorRepository.Candidate(item, "J-1", "mock-1")));
    var changed = new VworkConnectionService.Access("different", credential, client, true);
    var calls = new java.util.concurrent.atomic.AtomicInteger();
    assertThatThrownBy(() -> new VworkSync(repository, mirror).run(entity,
        () -> calls.getAndIncrement() == 0 ? access : changed))
        .isInstanceOfSatisfying(com.airconcepts.dashboard.web.ApiFailure.class,
            failure -> assertThat(failure.code()).isEqualTo("VWORK_CONNECTION_CHANGED"));
    verifyNoInteractions(mirror);
  }
  @Test void gl14_mockSyncFeedsRealMirrorAndEndsTheQuoteWorkflowAtJobCreated() {
    var manager = UUID.randomUUID(); var owner = UUID.randomUUID();
    var settings = new com.airconcepts.dashboard.workitems.StageMachine.Settings(owner, true, manager, true);
    var initial = new com.airconcepts.dashboard.workitems.StageMachine.State(
        com.airconcepts.dashboard.workitems.WorkItemStage.TO_SCHEDULE, manager, null, null, false, Set.of());
    var created = new com.airconcepts.dashboard.workitems.StageMachine.State(
        com.airconcepts.dashboard.workitems.WorkItemStage.JOB_CREATED, manager, null, null, true, Set.of());
    var job = client.create(credential, new VworkClient.NewJob("J-1", "template-a", "Synthetic", List.of(new VworkClient.ScopeLine("Work", "1"))));
    var at = Instant.parse("2026-11-20T00:00:00Z");
    when(repository.candidates(entity)).thenReturn(List.of(new VworkMirrorRepository.Candidate(item, "J-1", null)));
    when(repository.templateOwners()).thenReturn(Map.of("template-a", entity));
    when(repository.linkedJobs()).thenReturn(Set.of());
    when(repository.templateBelongsTo(entity, "template-a")).thenReturn(true);
    when(repository.lock(entity, item, "revision")).thenReturn(Optional.of(new VworkMirrorRepository.Item(0, "J-1", null, initial, settings)));
    when(repository.link(eq(entity), eq(item), any(), any(), anyInt(), any())).thenReturn(1);
    var realMirror = new VworkMirrorService(repository, java.time.Clock.fixed(at, java.time.ZoneOffset.UTC));
    new VworkSync(repository, realMirror).run(entity, () -> access);
    verify(repository).link(entity, item, job, created, 0, at);
    verify(repository).audit(eq(entity), eq(item), eq("JOB_CREATED"), eq(initial), eq(created), isNull(), any());
  }

  /** GL-VJ-03: every job in the entity's groups is recorded, linked to a quote or not. */
  @Test void glvj03_everyOwnedJobReachesTheVworkJobsSinkAndForeignGroupsDoNot() {
    var sink = mock(VworkJobSink.class);
    var other = UUID.randomUUID();
    var ours = client.manualJob(Set.of("9001"), List.of());
    client.manualJob(Set.of("9002"), List.of());
    when(repository.groupOwners()).thenReturn(Map.of("9001", entity, "9002", other));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(sink.backfillFrom(eq(entity), any())).thenReturn(Optional.empty());
    new VworkSync(repository, mirror, java.time.Clock.systemUTC(), sink).run(entity, () -> access);
    verify(sink).observe(eq(entity), eq(ours), any(), eq(VworkJobSink.Source.SYNC));
    verify(sink, times(1)).observe(any(), any(), any(), any());
    verify(repository).saveCursor(eq(entity), any());
    verify(sink).backfillComplete(eq(entity), any());
  }

  @Test void glvj03_aJobTheSinkCannotRecordKeepsTheCursorSoItIsReadAgain() {
    var sink = mock(VworkJobSink.class);
    client.manualJob(Set.of("9001"), List.of());
    when(repository.groupOwners()).thenReturn(Map.of("9001", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(sink.backfillFrom(eq(entity), any())).thenReturn(Optional.empty());
    doThrow(new IllegalStateException("database unavailable")).when(sink).observe(any(), any(), any(), any());
    assertThatThrownBy(() -> new VworkSync(repository, mirror, java.time.Clock.systemUTC(), sink).run(entity, () -> access))
        .isInstanceOfSatisfying(com.airconcepts.dashboard.web.ApiFailure.class,
            failure -> assertThat(failure.code()).isEqualTo("VWORK_JOBS_PARTIAL"));
    verify(repository, never()).saveCursor(any(), any());
    verify(sink, never()).backfillComplete(any(), any());
  }

  @Test void glvj03_theFirstRunReadsBackToTheBackfillStartAndMarksItDone() {
    var sink = mock(VworkJobSink.class);
    var from = Instant.parse("2026-09-01T00:00:00Z");
    var job = client.manualJob(Set.of("9001"), List.of());
    client.complete(job.id(), Instant.parse("2026-11-01T00:00:00Z"));
    when(repository.groupOwners()).thenReturn(Map.of("9001", entity));
    when(repository.cursor(entity)).thenReturn(Optional.of(Instant.parse("2026-11-30T00:00:00Z")));
    when(sink.backfillFrom(eq(entity), any())).thenReturn(Optional.of(from));
    new VworkSync(repository, mirror, java.time.Clock.systemUTC(), sink).run(entity, () -> access);
    verify(sink).observe(eq(entity), any(), any(), eq(VworkJobSink.Source.BACKFILL));
    verify(sink).backfillComplete(eq(entity), any());
  }
}
