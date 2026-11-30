package com.airconcepts.dashboard.vwork;

import com.airconcepts.dashboard.web.ApiFailure;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** GL-COMPLETE-01. Writers hold the staff and shared assignment locks in a transaction. */
@Repository
public class VworkGroupsRepository {
  public record Group(String groupId, String name) {}
  private final JdbcTemplate jdbc;
  public VworkGroupsRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** The same lock as template assignments and the vWork mirror, so linking never sees a half-changed mapping. */
  public void lockAssignments() { jdbc.execute("select pg_advisory_xact_lock(150023)"); }

  public List<Group> read(UUID entity) {
    return jdbc.query("select group_id,group_name from public.vwork_entity_groups where entity_id=? order by group_id",
        (row, index) -> new Group(row.getString("group_id"), row.getString("group_name")), entity);
  }

  public Map<String, UUID> owners() {
    var result = new HashMap<String, UUID>();
    jdbc.query("select group_id,entity_id from public.vwork_entity_groups",
        row -> { result.put(row.getString("group_id"), row.getObject("entity_id", UUID.class)); });
    return Map.copyOf(result);
  }

  public void replace(UUID entity, UUID actor, List<Group> desired) {
    var before = read(entity);
    var ordered = desired.stream().sorted(Comparator.comparing(Group::groupId)).toList();
    if (before.equals(ordered)) return;
    for (var item : desired) {
      var owners = jdbc.query("select entity_id from public.vwork_entity_groups where group_id=? for update",
          (row, index) -> row.getObject("entity_id", UUID.class), item.groupId());
      if (!owners.isEmpty() && !entity.equals(owners.getFirst()))
        throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_GROUP_IN_USE", "A vWork group is already mapped to another entity.");
    }
    String previous = snapshot(entity);
    var wanted = new HashSet<String>();
    for (var item : desired) wanted.add(item.groupId());
    for (var old : before) if (!wanted.contains(old.groupId()))
      jdbc.update("delete from public.vwork_entity_groups where entity_id=? and group_id=?", entity, old.groupId());
    for (var item : desired) {
      int changed = jdbc.update("""
          insert into public.vwork_entity_groups(group_id,entity_id,group_name,created_by) values (?,?,?,?)
          on conflict (group_id) do update set group_name=excluded.group_name
          where public.vwork_entity_groups.entity_id=excluded.entity_id
          """, item.groupId(), entity, item.name(), actor);
      if (changed != 1) throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_GROUP_IN_USE", "A vWork group is already mapped to another entity.");
    }
    jdbc.update("""
        insert into public.work_item_events(entity_id,actor_id,source,event_type,before,after)
        values (?,?,'USER','SETTINGS_CHANGED',jsonb_build_object('vworkGroups',cast(? as jsonb)),
          jsonb_build_object('vworkGroups',cast(? as jsonb)))
        """, entity, actor, previous, snapshot(entity));
  }

  private String snapshot(UUID entity) {
    return jdbc.queryForObject("""
        select coalesce(jsonb_agg(jsonb_build_object('groupId',group_id,'name',group_name) order by group_id),'[]'::jsonb)::text
        from public.vwork_entity_groups where entity_id=?
        """, String.class, entity);
  }
}
