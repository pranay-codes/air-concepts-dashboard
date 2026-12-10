package com.airconcepts.dashboard.scheduling;

import static org.assertj.core.api.Assertions.*;
import com.airconcepts.dashboard.security.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class SchedulePolicyTest {
  final UUID me = UUID.randomUUID(), other = UUID.randomUUID();
  final Instant now = Instant.parse("2026-12-10T00:00:00Z");
  final CurrentUser standard = new CurrentUser(me.toString(), Role.STANDARD_USER);

  @Test void ac10_adjacentIntervalsAreNotConflicts() {
    assertThat(SchedulePolicy.overlaps(now, now.plusSeconds(3600), now.plusSeconds(3600), now.plusSeconds(7200))).isFalse();
    assertThat(SchedulePolicy.overlaps(now, now.plusSeconds(3600), now.plusSeconds(3599), now.plusSeconds(7200))).isTrue();
  }
  @Test void ac12_standardCanCreateForOtherEmployeesButNotInPast() {
    SchedulePolicy.create(standard, now, now);
    assertThatThrownBy(() -> SchedulePolicy.create(standard, now.minusSeconds(1), now)).isInstanceOf(AccessDeniedException.class);
  }
  @Test void ac13_assignmentBasedPermissionsCannotBeBypassed() {
    SchedulePolicy.edit(standard, now, List.of(me), now, List.of(me), now);
    assertThatThrownBy(() -> SchedulePolicy.edit(standard, now, List.of(me, other), now, List.of(me), now)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> SchedulePolicy.edit(standard, now, List.of(other), now, List.of(me), now)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> SchedulePolicy.edit(standard, now, List.of(me), now, List.of(me, other), now)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> SchedulePolicy.edit(standard, now, List.of(me), now.minusSeconds(1), List.of(me), now)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> SchedulePolicy.edit(standard, now.minusSeconds(1), List.of(me), now, List.of(me), now)).isInstanceOf(AccessDeniedException.class);
  }
  @Test void ac14_managementCanEditSharedAndHistoricEntries() {
    for (var role : List.of(Role.DIRECTOR, Role.FINANCIAL_ADMIN))
      SchedulePolicy.edit(new CurrentUser(me.toString(), role), now.minusSeconds(3600), List.of(me, other), now.minusSeconds(7200), List.of(other), now);
  }
  @Test void ac15_responsibleEmployeeCanProgressHistoricalWorkflow() {
    SchedulePolicy.workflow(standard, me);
    assertThatThrownBy(() -> SchedulePolicy.workflow(standard, other)).isInstanceOf(AccessDeniedException.class);
  }
  @Test void ac22_aucklandCalendarDaysAreNotAlways24Hours() {
    assertThat(Duration.between(SchedulePolicy.dayStart(LocalDate.parse("2026-09-27")), SchedulePolicy.dayStart(LocalDate.parse("2026-09-28"))).toHours()).isEqualTo(23);
    assertThat(Duration.between(SchedulePolicy.dayStart(LocalDate.parse("2026-04-05")), SchedulePolicy.dayStart(LocalDate.parse("2026-04-06"))).toHours()).isEqualTo(25);
  }
}
