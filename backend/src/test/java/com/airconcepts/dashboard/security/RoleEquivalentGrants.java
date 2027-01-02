package com.airconcepts.dashboard.security;

import java.util.Map;

/** Explicit module grants for tests, applied through the real read/write rules. */
public final class RoleEquivalentGrants {
  private RoleEquivalentGrants() {}

  /** Existing fixtures: their Financial Admin writes every module and their Standard User only reads. */
  public static ModulePermissionService byRole() {
    return new ModulePermissionService(null) {
      @Override public ModulePermission effective(CurrentUser user, String module) {
        if (user == null || user.role() == null) return ModulePermission.NO_ACCESS;
        return user.role() == Role.STANDARD_USER ? ModulePermission.READ_ONLY : ModulePermission.READ_WRITE;
      }
    };
  }

  /** The same grants whatever the role (Directors aside), to show that the legacy role does not matter. */
  public static ModulePermissionService of(Map<String, ModulePermission> grants) {
    return new ModulePermissionService(null) {
      @Override public ModulePermission effective(CurrentUser user, String module) {
        if (user == null || user.role() == null) return ModulePermission.NO_ACCESS;
        if (user.role().fullAccess()) return ModulePermission.READ_WRITE;
        return grants.getOrDefault(module, ModulePermission.NO_ACCESS);
      }
    };
  }
}
