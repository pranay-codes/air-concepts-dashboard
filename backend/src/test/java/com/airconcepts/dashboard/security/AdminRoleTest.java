package com.airconcepts.dashboard.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.scheduling.SchedulePolicy;
import com.airconcepts.dashboard.scheduling.ScheduleRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

/** ADMIN-ROLE: fixed unrestricted access, immutable permissions, never a schedulable resource. */
class AdminRoleTest {
  private static final String ADMIN_ID = "00000000-0000-4000-8000-0000000000a1";
  private final CurrentUser admin = new CurrentUser(ADMIN_ID, Role.ADMIN);

  @Test void adminRole_hasFullAccessAndIsNotSchedulable() {
    assertTrue(Role.ADMIN.fullAccess());
    assertFalse(Role.ADMIN.schedulable());
    assertTrue(Role.DIRECTOR.fullAccess());
    for (var role : new Role[] {Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER}) assertTrue(role.schedulable());
    assertFalse(Role.FINANCIAL_ADMIN.fullAccess());
    assertFalse(Role.STANDARD_USER.fullAccess());
  }

  @Test void adminRole_passesEveryRoleRequirement() {
    assertDoesNotThrow(() -> admin.requireRole(Role.DIRECTOR));
    assertDoesNotThrow(() -> admin.requireRole(Role.FINANCIAL_ADMIN));
    assertTrue(admin.hasFullAccess());
    assertThrows(AccessDeniedException.class, () -> new CurrentUser(ADMIN_ID, Role.STANDARD_USER).requireRole(Role.DIRECTOR));
    assertThrows(AccessDeniedException.class, () -> new CurrentUser(ADMIN_ID, null).requireRole(Role.ADMIN));
  }

  @Test void adminRole_isReadWriteOnEveryModuleWithoutStoredGrants() {
    var jdbc = mock(JdbcTemplate.class);
    var service = new ModulePermissionService(jdbc);
    for (var module : ModulePermissionService.MODULES)
      assertEquals(ModulePermission.READ_WRITE, service.effective(admin, module.id()));
    assertEquals(ModulePermission.READ_WRITE, service.effective(admin, "mywork"));
    verifyNoInteractions(jdbc);
  }

  @Test void adminRole_permissionsCannotBeChangedThroughThePermissionApi() {
    var jdbc = mock(JdbcTemplate.class);
    var actor = UUID.randomUUID();
    when(jdbc.query(contains("role in ('DIRECTOR','ADMIN')"), any(RowMapper.class), any(Object[].class))).thenReturn(List.of(actor));
    when(jdbc.query(contains("select role"), any(RowMapper.class), any(Object[].class))).thenReturn(List.of(Role.ADMIN));
    var change = new ModulePermissionService.Change(UUID.fromString(ADMIN_ID), "forecast", ModulePermission.READ_WRITE, ModulePermission.NO_ACCESS);
    var failure = assertThrows(com.airconcepts.dashboard.web.ApiFailure.class,
        () -> new ModulePermissionService(jdbc).change(new CurrentUser(actor.toString(), Role.DIRECTOR), List.of(change)));
    assertEquals(400, failure.status().value());
    verify(jdbc, never()).update(anyString(), any(Object[].class));
  }

  @Test void adminRole_canManagePermissionsButOtherRolesCannot() {
    var jdbc = mock(JdbcTemplate.class);
    when(jdbc.query(contains("role in ('DIRECTOR','ADMIN')"), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
    // An admin passes the role gate; with no matching active actor row the actor check still refuses.
    assertThrows(AccessDeniedException.class,
        () -> new ModulePermissionService(jdbc).change(admin, List.of()));
    assertThrows(AccessDeniedException.class,
        () -> new ModulePermissionService(mock(JdbcTemplate.class)).change(new CurrentUser(ADMIN_ID, Role.STANDARD_USER), List.of()));
  }

  @Test void adminRole_managesSchedulesForOthers() {
    var now = Instant.parse("2026-12-21T00:00:00Z");
    var other = UUID.randomUUID();
    assertTrue(SchedulePolicy.manager(admin));
    assertDoesNotThrow(() -> SchedulePolicy.create(admin, now.minusSeconds(3600), now));
    assertDoesNotThrow(() -> SchedulePolicy.edit(admin, now.minusSeconds(60), List.of(other), now, List.of(other, UUID.randomUUID()), now));
    assertDoesNotThrow(() -> SchedulePolicy.workflow(admin, other));
  }

  @Test void adminRole_isExcludedFromEmployeeListsAndAssignmentValidation() {
    var jdbc = mock(JdbcTemplate.class);
    var repo = new ScheduleRepository(jdbc);
    when(jdbc.query(anyString(), any(RowMapper.class))).thenReturn(List.of());
    repo.employees();
    var sql = org.mockito.ArgumentCaptor.forClass(String.class);
    verify(jdbc).query(sql.capture(), any(RowMapper.class));
    assertTrue(sql.getValue().contains("role<>'ADMIN'"));

    var id = UUID.randomUUID();
    // An Admin id is filtered out by the query, so the returned rows are fewer than the ids requested.
    when(jdbc.queryForList(contains("role<>'ADMIN'"), any(Object[].class))).thenReturn(List.of());
    assertFalse(repo.employeesValid(List.of(id), List.of()));
  }
}
