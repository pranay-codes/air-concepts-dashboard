package com.airconcepts.dashboard.scheduling;

import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.time.BusinessTime;
import java.time.*;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;

/** Pure business policy; permissions are always checked against persisted assignments. */
public final class SchedulePolicy {
  private SchedulePolicy() {}
  public static void active(CurrentUser user) { user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER); }
  public static boolean manager(CurrentUser user) { return user.role() == Role.DIRECTOR || user.role() == Role.FINANCIAL_ADMIN; }
  public static boolean overlaps(Instant start, Instant end, Instant otherStart, Instant otherEnd) {
    return start.isBefore(otherEnd) && otherStart.isBefore(end);
  }
  public static Instant dayStart(LocalDate day) { return day.atStartOfDay(BusinessTime.ZONE).toInstant(); }
  public static void create(CurrentUser user, Instant start, Instant now) {
    active(user);
    if (!manager(user) && start.isBefore(now)) deny();
  }
  public static void edit(CurrentUser user, Instant oldStart, List<UUID> oldEmployees, Instant start, List<UUID> employees, Instant now) {
    create(user, start, now);
    if (!manager(user) && (oldStart.isBefore(now) || oldEmployees.size() != 1 || employees.size() != 1
        || !oldEmployees.getFirst().toString().equals(user.subject()) || !oldEmployees.equals(employees))) deny();
  }
  // SR-FR-26 (FR-08 amendment): serviceManager means the designated Service Manager of the entry's entity. The
  // designation covers entries that have not started; anything else falls back to the FR-08 rules.
  public static void create(CurrentUser user, Instant start, Instant now, boolean serviceManager) {
    active(user);
    if (!(serviceManager && !start.isBefore(now))) create(user, start, now);
  }
  public static void edit(CurrentUser user, Instant oldStart, List<UUID> oldEmployees, Instant start, List<UUID> employees,
      Instant now, boolean serviceManager) {
    active(user);
    if (!(serviceManager && !oldStart.isBefore(now) && !start.isBefore(now))) edit(user, oldStart, oldEmployees, start, employees, now);
  }
  public static void workflow(CurrentUser user, UUID responsible, Instant start, Instant now, boolean serviceManager) {
    active(user);
    if (!(serviceManager && !start.isBefore(now))) workflow(user, responsible);
  }
  public static void workflow(CurrentUser user, UUID responsible) {
    active(user);
    if (!manager(user) && (responsible == null || !responsible.toString().equals(user.subject()))) deny();
  }
  private static void deny() { throw new AccessDeniedException("This schedule action requires your own future sole assignment or a management role."); }
}
