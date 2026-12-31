package com.airconcepts.dashboard.vwork;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DispatchSettings {
  private final JdbcTemplate jdbc;
  private final VworkConnectionService connections;
  private final EntityService entities;
  private final GreenLineSettingsRepository settings;
  public DispatchSettings(JdbcTemplate jdbc, VworkConnectionService connections, EntityService entities, GreenLineSettingsRepository settings) {
    this.jdbc = jdbc;
    this.connections = connections;
    this.entities = entities;
    this.settings = settings;
  }

  private void check(CurrentUser user, UUID entity) {
    user.requireRole(Role.DIRECTOR);
    entities.get(user, entity);
  }

  public List<VworkClient.Template> catalogue(CurrentUser user, UUID entity) {
    check(user, entity);
    var excluded = new HashSet<>(jdbc.queryForList(
        "select template_ref from public.vwork_entity_templates where entity_id<>?", String.class, entity));
    var access = connections.syncAccess();
    try {
      return access.provider().templates(access.credential()).stream().filter(t -> !excluded.contains(t.id())).toList();
    } catch (VworkFailure failure) {
      connections.recordRateLimit(access, failure);
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_TEMPLATES_UNAVAILABLE", "Check the vWork connection and retry.");
    }
  }

  /** Not transactional: vWork is read outside any database transaction. */
  public List<VworkClient.Worker> availableWorkers(CurrentUser user, UUID entity) {
    check(user, entity);
    var groups = new HashSet<>(jdbc.queryForList(
        "select group_id from public.vwork_entity_groups where entity_id=?", String.class, entity));
    if (groups.isEmpty())
      throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_GROUP_REQUIRED", "Choose this entity's vWork group before mapping workers.");
    var access = connections.syncAccess();
    try {
      return access.provider().workers(access.credential(), groups);
    } catch (VworkFailure failure) {
      connections.recordRateLimit(access, failure);
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_WORKERS_UNAVAILABLE", "Check the vWork connection and retry.");
    }
  }

  /** The chosen worker must be one vWork offers this entity now, so a mistyped or removed ID is never stored. */
  public void requireAvailable(CurrentUser user, UUID entity, String worker) {
    if (availableWorkers(user, entity).stream().noneMatch(w -> w.id().equals(worker)))
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "VWORK_WORKER_INVALID", "Choose a worker from this entity's vWork group.");
  }

  public record Mapping(UUID employeeId, String employeeName, String workerId) {}

  public List<Mapping> workers(CurrentUser user, UUID entity) {
    check(user, entity);
    return jdbc.query("""
        select u.id,u.display_name,m.worker_id from public.staff_users u
        left join public.vwork_employee_mappings m on m.employee_id=u.id and m.entity_id=?
        where u.active and u.role<>'ADMIN' order by lower(u.display_name),u.id
        """, (r,n) -> new Mapping(r.getObject(1,UUID.class),r.getString(2),r.getString(3)),entity);
  }

  @Transactional
  public List<Mapping> save(CurrentUser user, UUID entity, UUID employee, String worker) {
    check(user,entity);
    var actor = UUID.fromString(user.subject());
    if (settings.lockActor(actor).filter(Role::fullAccess).isEmpty() || !settings.lockEntity(entity))
      throw new AccessDeniedException("Director access required");
    if (employee == null || (worker != null && !worker.matches("[1-9][0-9]{0,31}")) ||
        jdbc.queryForList("select id from public.staff_users where id=? and active and role<>'ADMIN' for share", UUID.class,employee).isEmpty())
      throw new ApiFailure(HttpStatus.BAD_REQUEST,"VWORK_WORKER_INVALID","Choose an active employee and a valid worker ID.");
    try {
      jdbc.update("""
          insert into public.vwork_employee_mappings(entity_id,employee_id,worker_id,updated_by) values (?,?,?,?)
          on conflict (entity_id,employee_id) do update set worker_id=excluded.worker_id,updated_by=excluded.updated_by,updated_at=now()
          """,entity,employee,worker,actor);
    } catch (org.springframework.dao.DuplicateKeyException conflict) {
      throw new ApiFailure(HttpStatus.CONFLICT,"VWORK_WORKER_IN_USE","This worker is already mapped in this entity.");
    }
    jdbc.update("""
        insert into public.work_item_events(entity_id,actor_id,source,event_type,after)
        values (?,?,'USER','SETTINGS_CHANGED',jsonb_build_object('employee',cast(? as uuid),'worker',cast(? as text)))
        """,entity,actor,employee,worker);
    return workers(user,entity);
  }
}
