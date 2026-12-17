package com.airconcepts.dashboard.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import java.util.List;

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
}
