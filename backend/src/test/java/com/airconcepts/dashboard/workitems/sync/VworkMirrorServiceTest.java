package com.airconcepts.dashboard.workitems.sync;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.StageMachine;
import com.airconcepts.dashboard.workitems.WorkItemStage;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

/** GL-VJ-02: the sync only links a vWork job to its quote item, which ends the Service Jobs workflow at Job created. */
class VworkMirrorServiceTest {
  private final UUID entity = UUID.randomUUID(), item = UUID.randomUUID(), manager = UUID.randomUUID(), owner = UUID.randomUUID();
  private final Instant now = Instant.parse("2026-11-20T00:00:00Z");
  private final VworkMirrorRepository repository = mock(VworkMirrorRepository.class);
  private final VworkMirrorService service = new VworkMirrorService(repository, Clock.fixed(now, ZoneOffset.UTC));
  private final StageMachine.Settings settings = new StageMachine.Settings(owner, true, manager, true);
  private final StageMachine.State toSchedule = new StageMachine.State(WorkItemStage.TO_SCHEDULE, manager, null, null, false, Set.of());

  private VworkClient.Job job(VworkClient.Status status) {
    return new VworkClient.Job("mock-1", "J-1", "template-a", null, status, "Worker", now, null);
  }
  private VworkMirrorRepository.Item item(StageMachine.State state, String linked) {
    return new VworkMirrorRepository.Item(1, "J-1", linked, state, settings);
  }

  @Test void glvj02_linkingAProvenEntityJobMovesTheItemToJobCreated() {
    when(repository.lock(entity, item, "revision")).thenReturn(Optional.of(item(toSchedule, null)));
    when(repository.templateBelongsTo(entity, "template-a")).thenReturn(true);
    when(repository.link(eq(entity), eq(item), any(), any(), anyInt(), any())).thenReturn(1);
    var job = job(VworkClient.Status.ASSIGNED);
    service.apply(entity, item, "revision", job);
    var created = new StageMachine.State(WorkItemStage.JOB_CREATED, manager, null, null, true, Set.of());
    verify(repository).link(entity, item, job, created, 1, now);
    verify(repository).audit(eq(entity), eq(item), eq("JOB_CREATED"), eq(toSchedule), eq(created), isNull(), any());
  }

  @Test void glvj02_theJobsLaterStatusNeverMovesTheWorkItem() {
    var created = new StageMachine.State(WorkItemStage.JOB_CREATED, manager, null, null, true, Set.of());
    when(repository.lock(entity, item, "revision")).thenReturn(Optional.of(item(created, "mock-1")));
    service.apply(entity, item, "revision", job(VworkClient.Status.COMPLETED));
    verify(repository, never()).link(any(), any(), any(), any(), anyInt(), any());
    verify(repository, never()).audit(any(), any(), any(), any(), any(), any(), any());
  }

  @Test void gl06_neverLinksAJobWithUnverifiedOrOtherEntityTemplate() {
    when(repository.lock(entity, item, "revision")).thenReturn(Optional.of(item(toSchedule, null)));
    assertThatThrownBy(() -> service.apply(entity, item, "revision", job(VworkClient.Status.UNASSIGNED)))
        .isInstanceOf(ApiFailure.class);
    verify(repository, never()).link(any(), any(), any(), any(), anyInt(), any());
  }

  @Test void glvj01_aJobAlreadyLinkedToAnotherItemIsNotLinkedAgain() {
    when(repository.lock(entity, item, "revision")).thenReturn(Optional.of(item(toSchedule, null)));
    when(repository.templateBelongsTo(entity, "template-a")).thenReturn(true);
    when(repository.jobLinkedElsewhere(item, "mock-1")).thenReturn(true);
    assertThatThrownBy(() -> service.apply(entity, item, "revision", job(VworkClient.Status.ASSIGNED))).isInstanceOf(ApiFailure.class);
    verify(repository, never()).link(any(), any(), any(), any(), anyInt(), any());
  }

  @Test void gl22_anUnresolvedOperationDefersTheLink() {
    when(repository.lock(entity, item, "revision")).thenReturn(Optional.of(item(toSchedule, null)));
    when(repository.templateBelongsTo(entity, "template-a")).thenReturn(true);
    when(repository.hasUnresolvedOperation(entity, item)).thenReturn(true);
    assertThatThrownBy(() -> service.apply(entity, item, "revision", job(VworkClient.Status.ASSIGNED)))
        .isInstanceOfSatisfying(ApiFailure.class, failure -> assertThat(failure.code()).isEqualTo("VWORK_SYNC_OPERATION_IN_PROGRESS"));
    verify(repository, never()).link(any(), any(), any(), any(), anyInt(), any());
  }

  @Test void gl14_aClosedItemCannotBeLinked() {
    var closed = new StageMachine.State(WorkItemStage.CLOSED, manager, "LOST", "Declined", false, Set.of());
    when(repository.lock(entity, item, "revision")).thenReturn(Optional.of(item(closed, null)));
    when(repository.templateBelongsTo(entity, "template-a")).thenReturn(true);
    assertThatThrownBy(() -> service.apply(entity, item, "revision", job(VworkClient.Status.ASSIGNED))).isInstanceOf(ApiFailure.class);
  }

  @Test void gl14_aStaleLockedVersionChangesNothing() {
    when(repository.lock(entity, item, "revision")).thenReturn(Optional.of(item(toSchedule, null)));
    when(repository.templateBelongsTo(entity, "template-a")).thenReturn(true);
    when(repository.link(eq(entity), eq(item), any(), any(), anyInt(), any())).thenReturn(0);
    assertThatThrownBy(() -> service.apply(entity, item, "revision", job(VworkClient.Status.ASSIGNED)))
        .isInstanceOfSatisfying(ApiFailure.class, failure -> assertThat(failure.code()).isEqualTo("VWORK_SYNC_CHANGED"));
    verify(repository, never()).audit(any(), any(), any(), any(), any(), any(), any());
  }
}
