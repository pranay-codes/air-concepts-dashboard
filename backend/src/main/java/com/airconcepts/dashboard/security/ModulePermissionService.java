package com.airconcepts.dashboard.security;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.HashSet;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import com.airconcepts.dashboard.web.ApiFailure;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/** Resolves grants from current database state on every request. */
@Service
public class ModulePermissionService {
  public record Module(String id, String label, String group) {}
  public record Change(UUID userId, String moduleId, ModulePermission previous, ModulePermission level) {}
  public static final List<Module> MODULES = List.of(
      new Module("overview", "Overview", "Workspace"),
      new Module("requests", "Service Requests", "Service"),
      new Module("quotes", "Quotes", "Service"),
      new Module("vwork_jobs", "Service jobs (vWork jobs)", "Service"),
      new Module("scheduling", "Scheduling", "Service"),
      new Module("invoices", "Invoices", "Finance"),
      new Module("forecast", "Financial Forecasting", "Finance"),
      new Module("settings", "Settings", "Administration"));

  /** My Work is available to every active user and is not configurable, so it is not in MODULES. */
  public static final Module MY_WORK = new Module("mywork", "My Work", "Workspace");
  /** Grant used when a user has no stored row for the module. Modules not listed default to NO_ACCESS. */
  static final Map<String, ModulePermission> DEFAULTS = Map.of("scheduling", ModulePermission.READ_ONLY);

  private final JdbcTemplate jdbc;
  public ModulePermissionService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public ModulePermission effective(CurrentUser user, String module) {
    if (user == null || user.role() == null) return ModulePermission.NO_ACCESS;
    if (user.role().fullAccess()) return ModulePermission.READ_WRITE;
    if (MY_WORK.id().equals(module)) return ModulePermission.READ_WRITE;
    if (MODULES.stream().noneMatch(m -> m.id().equals(module))) return ModulePermission.NO_ACCESS;
    final UUID id;
    try { id = UUID.fromString(user.subject()); }
    catch (IllegalArgumentException | NullPointerException invalid) { return ModulePermission.NO_ACCESS; }
    return jdbc.query("select level from public.module_permissions where user_id = ? and module_id = ?",
        (row, number) -> ModulePermission.valueOf(row.getString(1)), id, module)
        .stream().findFirst().orElse(DEFAULTS.getOrDefault(module, ModulePermission.NO_ACCESS));
  }

  public void require(CurrentUser user, String module, boolean write) {
    var access = effective(user, module);
    if (write ? !access.allowsWrite() : !access.allowsRead())
      throw new AccessDeniedException("You do not have permission to access this module.");
  }

  @Transactional
  public void change(CurrentUser actor, List<Change> changes) {
    actor.requireRole(Role.DIRECTOR);
    if (changes == null || changes.size() > 5000)
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "PERMISSION_INVALID", "Invalid permission changes.");
    // Coordinate with staff administration before validating the actor or locking target rows.
    jdbc.execute("select pg_advisory_xact_lock(150016)");
    jdbc.execute("select pg_advisory_xact_lock(150087)");
    var directors = jdbc.query("select id from public.staff_users where id = ? and active = true and role in ('DIRECTOR','ADMIN')",
        (row, number) -> row.getObject(1, UUID.class), UUID.fromString(actor.subject()));
    if (directors.isEmpty()) throw new AccessDeniedException("Director access is required.");
    var seen = new HashSet<String>();
    for (var change : changes) {
      if (change == null || change.userId() == null || change.moduleId() == null || change.previous() == null
          || change.level() == null || !seen.add(change.userId() + ":" + change.moduleId())
          || MODULES.stream().noneMatch(m -> m.id().equals(change.moduleId())))
        throw new ApiFailure(HttpStatus.BAD_REQUEST, "PERMISSION_INVALID", "Invalid permission changes.");
      var roles = jdbc.query("select role from public.staff_users where id = ? and active = true for update",
          (row, number) -> Role.valueOf(row.getString(1)), change.userId());
      if (roles.size() != 1 || roles.getFirst().fullAccess())
        throw new ApiFailure(HttpStatus.BAD_REQUEST, "PERMISSION_INVALID", "This user cannot be changed.");
      var target = new CurrentUser(change.userId().toString(), roles.getFirst());
      var previous = effective(target, change.moduleId());
      if (previous != change.previous())
        throw new ApiFailure(HttpStatus.CONFLICT, "PERMISSION_CONFLICT", "Permissions changed. Refresh and try again.");
      if (previous == change.level()) continue;
      // A module with a non-NO_ACCESS default needs an explicit NO_ACCESS row, otherwise the default would apply again.
      if (change.level() == ModulePermission.NO_ACCESS && !DEFAULTS.containsKey(change.moduleId()))
        jdbc.update("delete from public.module_permissions where user_id = ? and module_id = ?", change.userId(), change.moduleId());
      else jdbc.update("insert into public.module_permissions(user_id, module_id, level) values (?, ?, ?) "
          + "on conflict(user_id, module_id) do update set level = excluded.level", change.userId(), change.moduleId(), change.level().name());
      jdbc.update("insert into public.module_permission_audit(user_id, module_id, old_level, new_level, changed_by) values (?, ?, ?, ?, ?)",
          change.userId(), change.moduleId(), previous.name(), change.level().name(), UUID.fromString(actor.subject()));
    }
  }
}
