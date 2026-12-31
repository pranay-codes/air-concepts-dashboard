package com.airconcepts.dashboard.vwork;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** FR-01: the vWork template a Director chooses for each quote-free job type of an entity. Null means not chosen. */
@Service
public class VworkJobTypeTemplatesService {
  public record Choice(String breakdown, String maintenance) {}
  private final JdbcTemplate jdbc;
  private final VworkTemplatesRepository templates;
  private final GreenLineSettingsRepository settings;
  public VworkJobTypeTemplatesService(JdbcTemplate jdbc, VworkTemplatesRepository templates, GreenLineSettingsRepository settings) {
    this.jdbc = jdbc; this.templates = templates; this.settings = settings;
  }

  public boolean needsCatalogue(CurrentUser user, UUID entity, Choice desired) {
    user.requireRole(Role.DIRECTOR);
    var owned = templates.read(entity);
    return java.util.stream.Stream.of(desired.breakdown(), desired.maintenance())
        .anyMatch(ref -> ref != null && owned.stream().noneMatch(t -> t.templateRef().equals(ref)));
  }

  public Choice get(CurrentUser user, UUID entity) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    if (entity == null || !settings.entityExists(entity)) throw unavailable();
    return read(entity);
  }

  @Transactional
  public Choice save(CurrentUser user, UUID entity, Choice desired) {
    return save(user,entity,desired,null);
  }

  @Transactional
  public Choice save(CurrentUser user, UUID entity, Choice desired, java.util.Set<String> catalogue) {
    user.requireRole(Role.DIRECTOR);
    UUID actor;
    try { actor = UUID.fromString(user.subject()); }
    catch (IllegalArgumentException | NullPointerException invalid) { throw new AccessDeniedException("Director access is required."); }
    if (settings.lockActor(actor).filter(Role::fullAccess).isEmpty()) throw new AccessDeniedException("Director access is required.");
    templates.lockAssignments();
    if (entity == null || !settings.lockEntity(entity)) throw unavailable();
    var assigned = new java.util.ArrayList<>(templates.read(entity));
    int count = assigned.size();
    for (String ref : new String[] {desired.breakdown(), desired.maintenance()}) {
      if (ref == null) continue;
      boolean owned = assigned.stream().anyMatch(t -> t.templateRef().equals(ref));
      if (!ref.matches("[0-9]{1,32}") || (!owned && (catalogue == null || !catalogue.contains(ref))))
        throw new ApiFailure(HttpStatus.BAD_REQUEST, "VWORK_TEMPLATES_INVALID", "Choose a template available to this entity.");
      if (!owned) assigned.add(new VworkTemplatesRepository.Template(ref,false));
    }
    if (assigned.size()>20) throw new ApiFailure(HttpStatus.BAD_REQUEST,"VWORK_TEMPLATES_INVALID","Choose up to 20 templates.");
    if (assigned.size()!=count) templates.replace(entity,actor,assigned);
    var before = read(entity);
    if (before.equals(desired)) return before;
    write(entity, actor, "BREAKDOWN", desired.breakdown());
    write(entity, actor, "MAINTENANCE", desired.maintenance());
    jdbc.update("""
        insert into public.work_item_events(entity_id,actor_id,source,event_type,before,after)
        values (?,?,'USER','SETTINGS_CHANGED',
          jsonb_build_object('breakdownTemplate',cast(? as text),'maintenanceTemplate',cast(? as text)),
          jsonb_build_object('breakdownTemplate',cast(? as text),'maintenanceTemplate',cast(? as text)))
        """, entity, actor, before.breakdown(), before.maintenance(), desired.breakdown(), desired.maintenance());
    return desired;
  }

  private void write(UUID entity, UUID actor, String type, String ref) {
    jdbc.update("""
        insert into public.vwork_job_type_templates(entity_id,job_type,template_ref,updated_by) values (?,?,?,?)
        on conflict (entity_id,job_type) do update set template_ref=excluded.template_ref,updated_by=excluded.updated_by,updated_at=now()
        """, entity, type, ref, actor);
  }
  /** A template since removed from the entity no longer counts as chosen. */
  private Choice read(UUID entity) {
    var refs = new java.util.HashMap<String, String>();
    jdbc.query("""
        select t.job_type,t.template_ref from public.vwork_job_type_templates t
        join public.vwork_entity_templates a on a.entity_id=t.entity_id and a.template_ref=t.template_ref where t.entity_id=?
        """, row -> { refs.put(row.getString("job_type"), row.getString("template_ref")); }, entity);
    return new Choice(refs.get("BREAKDOWN"), refs.get("MAINTENANCE"));
  }
  private static ApiFailure unavailable() { return new ApiFailure(HttpStatus.NOT_FOUND, "ENTITY_UNAVAILABLE", "This entity is unavailable."); }
}
