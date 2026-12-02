package com.airconcepts.dashboard.workitems.operations;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.workitems.StageMachine;
import com.airconcepts.dashboard.workitems.WorkItemStage;
import com.airconcepts.dashboard.workitems.sync.VworkMirrorRepository;
import java.util.*;
import org.junit.jupiter.api.Test;

class VworkOperationCompletionTest {
  private final UUID entity = UUID.randomUUID(), item = UUID.randomUUID(), operation = UUID.randomUUID();
  private final VworkMirrorRepository mirror = mock(VworkMirrorRepository.class);
  private final ExternalOperationRepository operations = mock(ExternalOperationRepository.class);
  private final com.airconcepts.dashboard.vworkjobs.VworkJobRecorder jobs = mock(com.airconcepts.dashboard.vworkjobs.VworkJobRecorder.class);
  private final VworkOperationCompletion service = new VworkOperationCompletion(mirror, operations, jobs);
  private final VworkClient.Job job = new VworkClient.Job("mock-1", "J-1", "template-a", null,
      VworkClient.Status.UNASSIGNED, null, null, null, Set.of("9001"), List.of());
  private final StageMachine.State state = new StageMachine.State(WorkItemStage.TO_SCHEDULE, null, null, null, false, Set.of());
  private final StageMachine.Settings settings = new StageMachine.Settings(null, false, null, false);

  private void setup(OperationState.Status status) {
    when(mirror.lock(entity, item, "revision")).thenReturn(Optional.of(new VworkMirrorRepository.Item(
        4, "J-1", null, state, settings)));
    when(mirror.groupOwners()).thenReturn(Map.of("9001", entity));
    when(operations.lockOperation(entity, item, operation)).thenReturn(Optional.of(
        new ExternalOperationRepository.Locked(ExternalOperationRepository.Kind.VWORK_CREATE_JOB, status, "J-1")));
    when(operations.linkVwork(entity, item, 4, "J-1", job)).thenReturn(1);
    when(operations.complete(eq(entity), eq(item), eq(operation), any(), eq(job.id()))).thenReturn(1);
  }

  @Test void gl13_confirmedCreationLinksJobAndOperationTogether() {
    setup(OperationState.Status.PENDING);
    service.complete(entity, item, operation, "revision", job, OperationState.Result.CREATED);
    var ordered = inOrder(mirror, operations);
    ordered.verify(mirror).lock(entity, item, "revision");
    ordered.verify(operations).lockOperation(entity, item, operation);
    ordered.verify(mirror).groupOwners();
    ordered.verify(mirror).jobLinkedElsewhere(item, job.id());
    ordered.verify(operations).linkVwork(entity, item, 4, "J-1", job);
    ordered.verify(operations).complete(entity, item, operation, OperationState.Result.CREATED, job.id());
    ordered.verify(operations).auditCompleted(entity, item, operation, OperationState.Result.CREATED);
  }

  @Test void gl22_unknownCanOnlyBeLinkedAfterAConfirmedLookup() {
    setup(OperationState.Status.UNKNOWN);
    assertThatThrownBy(() -> service.complete(entity, item, operation, "revision", job, OperationState.Result.CREATED))
        .isInstanceOf(com.airconcepts.dashboard.web.ApiFailure.class);
    service.complete(entity, item, operation, "revision", job, OperationState.Result.LINKED_EXISTING);
    verify(operations).complete(entity, item, operation, OperationState.Result.LINKED_EXISTING, job.id());
    verify(operations).clearResolvedUnknown(entity, item);
  }

  @Test void gl06_otherEntityGroupCannotLink() {
    setup(OperationState.Status.PENDING);
    when(mirror.groupOwners()).thenReturn(Map.of("9001", UUID.randomUUID()));
    assertThatThrownBy(() -> service.complete(entity, item, operation, "revision", job, OperationState.Result.CREATED))
        .isInstanceOf(com.airconcepts.dashboard.web.ApiFailure.class);
    verify(operations, never()).linkVwork(any(), any(), anyInt(), any(), any());
  }
  @Test void glTemplate04_emptyOrMixedGroupsNeverLink() {
    setup(OperationState.Status.PENDING);
    when(mirror.groupOwners()).thenReturn(Map.of("9001", entity, "9002", UUID.randomUUID()));
    for (var groups : List.of(Set.<String>of(), Set.of("9001", "9002"))) {
      var candidate = new VworkClient.Job("mock-2", "J-1", null, null,
          VworkClient.Status.UNASSIGNED, null, null, null, groups, List.of());
      assertThatThrownBy(() -> service.complete(entity,item,operation,"revision",candidate,OperationState.Result.CREATED))
          .isInstanceOf(com.airconcepts.dashboard.web.ApiFailure.class);
    }
    verify(operations, never()).linkVwork(any(), any(), anyInt(), any(), any());
  }
}
