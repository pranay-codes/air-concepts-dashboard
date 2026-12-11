package com.airconcepts.dashboard.scheduling;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/** SR-FR-26, AC-SR-11: the entity's Service Manager manages entries that have not started, in that entity only. */
class ScheduleServiceManagerPolicyTest {
  static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");
  static final Instant FUTURE = NOW.plusSeconds(86400), PAST = NOW.minusSeconds(86400);
  final UUID manager = UUID.randomUUID(), worker = UUID.randomUUID(), other = UUID.randomUUID();
  final CurrentUser standard = new CurrentUser(manager.toString(), Role.STANDARD_USER);

  @Test void srFr26_createsAFutureEntryForSomeoneElse() {
    assertThatCode(() -> SchedulePolicy.create(standard, FUTURE, NOW, true)).doesNotThrowAnyException();
  }

  @Test void srFr26_cannotCreateAStartedEntry() {
    assertThatThrownBy(() -> SchedulePolicy.create(standard, PAST, NOW, true)).isInstanceOf(AccessDeniedException.class);
  }

  @Test void srFr26_reschedulesAndReassignsAnotherEmployeesFutureEntry() {
    assertThatCode(() -> SchedulePolicy.edit(standard, FUTURE, List.of(worker, other), FUTURE.plusSeconds(3600),
        List.of(other), NOW, true)).doesNotThrowAnyException();
  }

  @Test void srFr26_cannotChangeAStartedEntryOrMoveOneIntoThePast() {
    assertThatThrownBy(() -> SchedulePolicy.edit(standard, PAST, List.of(worker), FUTURE, List.of(worker), NOW, true))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> SchedulePolicy.edit(standard, FUTURE, List.of(worker), PAST, List.of(worker), NOW, true))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test void srFr26_completesAFutureVisitButNotSomeoneElsesStartedVisit() {
    assertThatCode(() -> SchedulePolicy.workflow(standard, worker, FUTURE, NOW, true)).doesNotThrowAnyException();
    assertThatThrownBy(() -> SchedulePolicy.workflow(standard, worker, PAST, NOW, true)).isInstanceOf(AccessDeniedException.class);
    // The responsible employee keeps the FR-08 right on a started visit.
    assertThatCode(() -> SchedulePolicy.workflow(standard, manager, PAST, NOW, false)).doesNotThrowAnyException();
  }

  @Test void srFr26_withoutTheDesignationTheOldRulesApply() {
    assertThatThrownBy(() -> SchedulePolicy.edit(standard, FUTURE, List.of(worker), FUTURE, List.of(worker), NOW, false))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> SchedulePolicy.workflow(standard, worker, FUTURE, NOW, false)).isInstanceOf(AccessDeniedException.class);
  }

  @Test void srFr26_theDesignationAppliesOnlyToItsOwnEntity() {
    var repo = mock(ScheduleRepository.class);
    var entities = mock(EntityService.class);
    var service = new ScheduleService(repo, entities, Clock.fixed(NOW, ZoneOffset.UTC));
    UUID mine = UUID.randomUUID(), theirs = UUID.randomUUID(), inMine = UUID.randomUUID(), inTheirs = UUID.randomUUID();
    when(repo.isServiceManager(mine, manager)).thenReturn(true);
    for (var pair : List.of(Map.entry(inMine, mine), Map.entry(inTheirs, theirs))) {
      when(entities.get(any(), eq(pair.getValue()))).thenReturn(new Entity(pair.getValue(), "Entity"));
      when(repo.connected(pair.getValue())).thenReturn(true);
      var entry = entry(pair.getKey(), pair.getValue());
      when(repo.find(pair.getKey())).thenReturn(Optional.of(entry));
      when(repo.workflow(eq(pair.getKey()), any(), any(), anyInt())).thenReturn(entry);
    }
    assertThatCode(() -> service.cancel(standard, inMine, 0)).doesNotThrowAnyException();
    assertThatThrownBy(() -> service.cancel(standard, inTheirs, 0)).isInstanceOf(AccessDeniedException.class);
    verify(repo, never()).workflow(eq(inTheirs), any(), any(), anyInt());
  }

  private ScheduleEntry entry(UUID id, UUID entity) {
    return new ScheduleEntry(id, entity, "Entity", "QUOTING", null, null, "Customer", "021", "Auckland", "Visit", "", FUTURE,
        FUTURE.plusSeconds(3600), List.of(worker), worker, "SCHEDULED", null, null, null, null, null, 0, null, null, null,
        null, null);
  }
}
