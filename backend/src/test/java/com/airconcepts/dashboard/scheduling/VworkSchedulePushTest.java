package com.airconcepts.dashboard.scheduling;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** DEF-006: the first work period of a vWork job is sent to vWork as its planned start and duration. */
class VworkSchedulePushTest {
  final ScheduleRepository repo = mock(ScheduleRepository.class);
  final VworkConnectionService connections = mock(VworkConnectionService.class);
  final VworkGroupsRepository groups = mock(VworkGroupsRepository.class);
  final TransactionTemplate tx = mock(TransactionTemplate.class);
  final MockVworkClient vwork = new MockVworkClient();
  final VworkCredential credential = new VworkCredential("synthetic-key");
  final UUID entity = UUID.randomUUID(), other = UUID.randomUUID(), job = UUID.randomUUID(), entry = UUID.randomUUID(), actor = UUID.randomUUID();
  final Instant start = Instant.parse("2026-12-21T19:00:00Z"), end = Instant.parse("2026-12-21T21:30:00Z");
  final VworkSchedulePush push = new VworkSchedulePush(repo, connections, groups, tx);
  String vworkJobId;

  @SuppressWarnings("unchecked")
  @BeforeEach void setUp() {
    vworkJobId = vwork.manualJob(Set.of("9001"), List.of()).id();
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("r1", credential, vwork, true));
    when(groups.owners()).thenReturn(Map.of("9001", entity, "9002", other));
    when(repo.jobOf(entry)).thenReturn(Optional.of(job));
    doAnswer(call -> { ((Consumer<TransactionStatus>) call.getArgument(0)).accept(null); return null; }).when(tx).executeWithoutResult(any());
  }
  private ScheduleRepository.PushTarget target(boolean closed) {
    return new ScheduleRepository.PushTarget(entry, entity, vworkJobId, closed, start, end, 1, "42", 0);
  }

  @Test void def006_reassignmentUpdatesTheSameJobAndMissingMappingsCannotReportSuccess() {
    var mapped = new ScheduleRepository.PushTarget(entry, entity, vworkJobId, false, start, end, 1, "42", 1);
    var reassigned = new ScheduleRepository.PushTarget(entry, entity, vworkJobId, false, start, end, 1, "43", 2);
    var missing = new ScheduleRepository.PushTarget(entry, entity, vworkJobId, false, start, end, 1, null, 3);
    var multi = new ScheduleRepository.PushTarget(entry, entity, vworkJobId, false, start, end, 2, "42", 4);
    for (var target : List.of(mapped, reassigned, missing, multi)) {
      when(repo.pushTarget(job)).thenReturn(Optional.of(target));
      push.push(entry, actor);
    }
    verify(repo).syncResult(job, mapped, "SYNCED", null);
    verify(repo).syncResult(job, reassigned, "SYNCED", null);
    verify(repo).syncResult(job, missing, "FAILED", "VWORK_WORKER_REQUIRED");
    verify(repo).syncResult(job, multi, "FAILED", "VWORK_MULTIPLE_WORKERS");
    assertThat(vwork.job(credential, vworkJobId).workerId()).isEqualTo("43");
  }

  @Test void def006_theEarliestActivePeriodIsSentAndRecordedAsSynced() {
    var target = target(false);
    when(repo.pushTarget(job)).thenReturn(Optional.of(target));
    push.push(entry, actor);
    assertThat(vwork.job(credential, vworkJobId).plannedStart()).isEqualTo(start);
    assertThat(vwork.plannedDuration(vworkJobId)).isEqualTo(9000L);
    verify(repo).syncResult(job, target, "SYNCED", null);
    verify(repo, never()).event(any(), any(), eq("SYNC_FAILED"), any(), any(), any());
  }

  @Test void def006_aRejectedUpdateIsRecordedAsFailedWithoutUndoingTheSave() {
    var target = target(false);
    when(repo.pushTarget(job)).thenReturn(Optional.of(target));
    var entryView = mock(ScheduleViews.ScheduleEntry.class);
    when(repo.find(entry)).thenReturn(Optional.of(entryView));
    vwork.failNextPlannedTime(new VworkFailure("VWORK_INVALID_REQUEST", "rejected", 422, null));
    push.push(entry, actor);
    verify(repo).syncResult(job, target, "FAILED", "VWORK_SCHEDULE_REJECTED");
    verify(repo).event(entry, actor, "SYNC_FAILED", entryView, entryView, null);
  }

  @Test void def006_anUnreachableVworkIsRecordedAsUnavailable() {
    var target = target(false);
    when(repo.pushTarget(job)).thenReturn(Optional.of(target));
    when(connections.syncAccess()).thenThrow(new RuntimeException("not connected"));
    push.push(entry, actor);
    verify(repo).syncResult(job, target, "FAILED", "VWORK_UNAVAILABLE");
  }

  @Test void def006_aJobInAnotherEntitysGroupIsNeverUpdated() {
    vwork.assignGroups(vworkJobId, Set.of("9002"));
    var target = target(false);
    when(repo.pushTarget(job)).thenReturn(Optional.of(target));
    push.push(entry, actor);
    assertThat(vwork.plannedTimeCalls()).isZero();
    verify(repo).syncResult(job, target, "FAILED", "VWORK_JOB_OWNERSHIP_CHANGED");
  }

  @Test void envVwork01_aJobBelongingToTheOtherEnvironmentIsNeverUpdated() {
    var liveClient = new MockVworkClient(VworkEnvironment.LIVE);
    vworkJobId = liveClient.manualJob(Set.of("9001"), List.of(VworkEnvironment.MARKER)).id();
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("r1", credential, liveClient, true));
    var target = target(false);
    when(repo.pushTarget(job)).thenReturn(Optional.of(target));
    push.push(entry, actor);
    assertThat(liveClient.plannedTimeCalls()).isZero();
    verify(repo).syncResult(job, target, "FAILED", "VWORK_JOB_OTHER_ENVIRONMENT");
  }

  @Test void def006_aCompletedOrDeletedJobIsNotSent() {
    var target = target(true);
    when(repo.pushTarget(job)).thenReturn(Optional.of(target));
    push.push(entry, actor);
    assertThat(vwork.plannedTimeCalls()).isZero();
    verify(repo).syncResult(job, target, "FAILED", "VWORK_JOB_CLOSED");
  }

  @Test void def006_aQuotingAppointmentOrAJobWithNoActivePeriodSendsNothing() {
    when(repo.jobOf(entry)).thenReturn(Optional.empty());
    push.push(entry, actor);
    when(repo.jobOf(entry)).thenReturn(Optional.of(job));
    when(repo.pushTarget(job)).thenReturn(Optional.empty());
    push.push(entry, actor);
    assertThat(vwork.plannedTimeCalls()).isZero();
    verify(repo, never()).syncResult(any(), any(), any(), any());
  }
}
