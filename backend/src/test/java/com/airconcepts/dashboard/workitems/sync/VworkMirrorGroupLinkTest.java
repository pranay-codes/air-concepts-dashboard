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

/** GL-COMPLETE-02, 04 and 05: the locked mirror transaction re-checks group ownership and the reference. */
class VworkMirrorGroupLinkTest {
  private final UUID entity = UUID.randomUUID(), other = UUID.randomUUID(), item = UUID.randomUUID();
  private final UUID owner = UUID.randomUUID(), manager = UUID.randomUUID();
  private final Instant now = Instant.parse("2026-11-30T02:00:00Z");
  private final VworkMirrorRepository repository = mock(VworkMirrorRepository.class);
  private final VworkMirrorService service = new VworkMirrorService(repository, Clock.fixed(now, ZoneOffset.UTC));
  private final StageMachine.Settings settings = new StageMachine.Settings(owner, true, manager, true);
  private final StageMachine.State scheduled = new StageMachine.State(WorkItemStage.TO_SCHEDULE, manager, null, null, false, false, Set.of());

  private static VworkClient.Job completed(String reference, Set<String> groups, List<String> notes) {
    return new VworkClient.Job("55", reference, null, "Heat pump service", VworkClient.Status.COMPLETED, "Worker", null,
        Instant.parse("2026-11-30T01:00:00Z"), groups, notes);
  }
  private void unlinkedItem() {
    when(repository.lock(entity, item, "revision")).thenReturn(Optional.of(
        new VworkMirrorRepository.Item(1, "QU-7", null, null, null, null, null, scheduled, settings, 2)));
    when(repository.update(eq(entity), eq(item), any(), any(), any(), anyInt(), any(), any())).thenReturn(1);
  }

  @Test void gl_complete_05_manualJobLinkedByNoteMovesToReadyToInvoiceAndAssignsFinancialAdmin() {
    unlinkedItem();
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    var job = completed(null, Set.of("101"), List.of("Ref: QU-7"));
    service.apply(entity, item, "revision", job);
    var ready = new StageMachine.State(WorkItemStage.JOB_COMPLETED, owner, null, null, true, false, Set.of());
    verify(repository).update(eq(entity), eq(item), eq(job), eq(ready), eq(scheduled), eq(1), eq(now), any());
    verify(repository).audit(eq(entity), eq(item), eq("JOB_LINKED"), any(), any(), isNull(), any());
    verify(repository, never()).templateBelongsTo(any(), any());
  }

  @Test void gl_complete_02_jobInAnotherEntitysGroupIsNeverLinked() {
    unlinkedItem();
    when(repository.groupOwners()).thenReturn(Map.of("101", entity, "201", other));
    when(repository.templateBelongsTo(any(), any())).thenReturn(true);
    assertThatThrownBy(() -> service.apply(entity, item, "revision", completed("QU-7", Set.of("201"), List.of())))
        .isInstanceOfSatisfying(ApiFailure.class, failure -> assertThat(failure.code()).isEqualTo("VWORK_LINK_UNVERIFIED"));
    assertThatThrownBy(() -> service.apply(entity, item, "revision", completed("QU-7", Set.of("101", "201"), List.of())))
        .isInstanceOf(ApiFailure.class);
    assertThatThrownBy(() -> service.apply(entity, item, "revision", completed("QU-7", Set.of(), List.of())))
        .isInstanceOf(ApiFailure.class);
    verify(repository, never()).update(any(), any(), any(), any(), any(), anyInt(), any(), any());
  }

  @Test void gl_complete_04_referenceMustMatchTheLockedItem() {
    unlinkedItem();
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    assertThatThrownBy(() -> service.apply(entity, item, "revision", completed("QU-8", Set.of("101"), List.of("Ref: QU-77"))))
        .isInstanceOf(ApiFailure.class);
    verify(repository, never()).update(any(), any(), any(), any(), any(), anyInt(), any(), any());
  }

  @Test void gl_complete_02_withoutAnyGroupMappingTheTemplateCheckStillApplies() {
    unlinkedItem();
    when(repository.groupOwners()).thenReturn(Map.of());
    when(repository.templateBelongsTo(entity, null)).thenReturn(false);
    assertThatThrownBy(() -> service.apply(entity, item, "revision", completed("QU-7", Set.of("101"), List.of())))
        .isInstanceOf(ApiFailure.class);
  }
}
