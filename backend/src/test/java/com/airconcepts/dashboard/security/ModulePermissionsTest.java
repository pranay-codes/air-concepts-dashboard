package com.airconcepts.dashboard.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import java.util.List;
import java.util.UUID;

class ModulePermissionsTest {
  @Test void def087_noAccessCannotReadOrWrite() {
    assertFalse(ModulePermission.NO_ACCESS.allowsRead());
    assertFalse(ModulePermission.NO_ACCESS.allowsWrite());
  }
  @Test void def087_readOnlyCannotWrite() {
    assertTrue(ModulePermission.READ_ONLY.allowsRead());
    assertFalse(ModulePermission.READ_ONLY.allowsWrite());
  }
  @Test void def087_readWriteAllowsBoth() {
    assertTrue(ModulePermission.READ_WRITE.allowsRead());
    assertTrue(ModulePermission.READ_WRITE.allowsWrite());
  }
  @Test void def087_directorCanAccessEveryRegisteredModuleWithoutStoredGrants() {
    var jdbc = mock(JdbcTemplate.class);
    var service = new ModulePermissionService(jdbc);
    var director = new CurrentUser("anything", Role.DIRECTOR);
    for (var module : ModulePermissionService.MODULES)
      assertEquals(ModulePermission.READ_WRITE, service.effective(director, module.id()));
    verifyNoInteractions(jdbc);
  }
  @Test void def087_unknownModuleAndInactiveUserAreDenied() {
    var jdbc = mock(JdbcTemplate.class);
    var service = new ModulePermissionService(jdbc);
    assertEquals(ModulePermission.READ_WRITE, service.effective(new CurrentUser("anything", Role.DIRECTOR), "not_registered"));
    assertEquals(ModulePermission.NO_ACCESS, service.effective(new CurrentUser("anything", Role.STANDARD_USER), "not_registered"));
    assertEquals(ModulePermission.NO_ACCESS, service.effective(new CurrentUser("anything", null), "forecast"));
    verifyNoInteractions(jdbc);
  }
  @Test void def087_nonDirectorCannotChangePermissions() {
    var jdbc = mock(JdbcTemplate.class);
    var service = new ModulePermissionService(jdbc);
    assertThrows(AccessDeniedException.class,
        () -> service.change(new CurrentUser("any", Role.FINANCIAL_ADMIN), List.of()));
    verifyNoInteractions(jdbc);
  }

  private static ModulePermissionService serviceWithStored(String stored) {
    var jdbc = mock(JdbcTemplate.class);
    when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), any(Object[].class)))
        .thenReturn(stored == null ? List.of() : List.of(ModulePermission.valueOf(stored)));
    return new ModulePermissionService(jdbc);
  }
  private static final String USER = "00000000-0000-4000-8000-000000000001";

  @Test void def087_myWorkIsReadWriteForEveryActiveUserWithoutStoredGrants() {
    var jdbc = mock(JdbcTemplate.class);
    var service = new ModulePermissionService(jdbc);
    assertEquals(ModulePermission.READ_WRITE, service.effective(new CurrentUser(USER, Role.STANDARD_USER), "mywork"));
    assertEquals(ModulePermission.READ_WRITE, service.effective(new CurrentUser(USER, Role.FINANCIAL_ADMIN), "mywork"));
    assertEquals(ModulePermission.NO_ACCESS, service.effective(new CurrentUser(USER, null), "mywork"));
    verifyNoInteractions(jdbc);
  }
  @Test void def087_myWorkIsNotConfigurable() {
    assertTrue(ModulePermissionService.MODULES.stream().noneMatch(m -> m.id().equals("mywork")));
  }
  @Test void def087_schedulingDefaultsToReadOnlyButHonoursStoredGrants() {
    var user = new CurrentUser(USER, Role.STANDARD_USER);
    assertEquals(ModulePermission.READ_ONLY, serviceWithStored(null).effective(user, "scheduling"));
    assertEquals(ModulePermission.NO_ACCESS, serviceWithStored("NO_ACCESS").effective(user, "scheduling"));
    assertEquals(ModulePermission.READ_WRITE, serviceWithStored("READ_WRITE").effective(user, "scheduling"));
  }
  @Test void def087_otherModulesStillDefaultToNoAccess() {
    var user = new CurrentUser(USER, Role.STANDARD_USER);
    assertEquals(ModulePermission.NO_ACCESS, serviceWithStored(null).effective(user, "invoices"));
    assertEquals(ModulePermission.NO_ACCESS, new ModulePermissionService(mock(JdbcTemplate.class))
        .effective(new CurrentUser(USER, null), "scheduling"));
  }
  @Test void def087_myWorkCannotBeChangedThroughThePermissionApi() {
    var jdbc = mock(JdbcTemplate.class);
    var director = UUID.randomUUID();
    when(jdbc.query(contains("role in ('DIRECTOR','ADMIN')"), any(org.springframework.jdbc.core.RowMapper.class), any(Object[].class)))
        .thenReturn(List.of(director));
    var service = new ModulePermissionService(jdbc);
    var change = new ModulePermissionService.Change(UUID.randomUUID(), "mywork", ModulePermission.READ_WRITE, ModulePermission.NO_ACCESS);
    var failure = assertThrows(com.airconcepts.dashboard.web.ApiFailure.class,
        () -> service.change(new CurrentUser(director.toString(), Role.DIRECTOR), List.of(change)));
    assertEquals(400, failure.status().value());
  }
  @Test void def087_schedulingNoAccessIsStoredExplicitlyInsteadOfDeleted() {
    var jdbc = mock(JdbcTemplate.class);
    var director = UUID.randomUUID();
    var target = UUID.randomUUID();
    when(jdbc.query(contains("role in ('DIRECTOR','ADMIN')"), any(org.springframework.jdbc.core.RowMapper.class), any(Object[].class)))
        .thenReturn(List.of(director));
    when(jdbc.query(contains("select role"), any(org.springframework.jdbc.core.RowMapper.class), any(Object[].class)))
        .thenReturn(List.of(Role.STANDARD_USER));
    when(jdbc.query(contains("select level"), any(org.springframework.jdbc.core.RowMapper.class), any(Object[].class)))
        .thenReturn(List.of());
    var service = new ModulePermissionService(jdbc);
    service.change(new CurrentUser(director.toString(), Role.DIRECTOR), List.of(
        new ModulePermissionService.Change(target, "scheduling", ModulePermission.READ_ONLY, ModulePermission.NO_ACCESS)));
    verify(jdbc, never()).update(startsWith("delete"), any(Object[].class));
    verify(jdbc).update(contains("on conflict"), any(Object[].class));
  }
}
