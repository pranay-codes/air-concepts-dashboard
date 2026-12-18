package com.airconcepts.dashboard.scheduling;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** QP-03: quote lines per visit, so one visit never overwrites another. Every read is scoped to an entity and request. */
@Repository
public class QuotePreparationRepository {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final JdbcTemplate jdbc;

  public QuotePreparationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  static String write(List<QuoteLineDraft> lines) { return JSON.writeValueAsString(lines); }

  private static List<QuoteLineDraft> read(String lines) {
    return lines == null ? List.of() : JSON.readValue(lines, new TypeReference<List<QuoteLineDraft>>() {});
  }

  /** The visits of a request that need a quote, oldest first, whether or not lines were saved. */
  public List<QuotePreparation> forRequest(UUID entity, UUID request) {
    return jdbc.query("""
        select s.id,s.starts_at,p.lines::text lines,coalesce(p.version,-1) version,p.updated_at,q.id quote_id,q.quote_number
        from public.schedule_entries s
        left join lateral (select w.id,w.quote_number from public.work_items w
          where w.entity_id=s.entity_id and w.service_request_id=s.service_request_id
            and coalesce(w.xero_quote_status,'') not in ('DELETED','DECLINED') and w.dashboard_removed_at is null
          order by (w.id=s.quote_item_id) desc nulls last,w.quote_date desc nulls last,w.id limit 1) q on true
        left join public.service_request_quote_preparations p
          on p.entry_id=s.id and p.entity_id=s.entity_id and p.request_id=s.service_request_id
        where s.entity_id=? and s.service_request_id=? and s.kind='QUOTING' and s.outcome='QUOTE_NEEDED'
          and s.status<>'CANCELLED'
        order by s.starts_at,s.id
        """, (r, n) -> new QuotePreparation(r.getObject("id", UUID.class), r.getTimestamp("starts_at").toInstant(),
        read(r.getString("lines")), r.getInt("version"),
        r.getTimestamp("updated_at") == null ? null : r.getTimestamp("updated_at").toInstant(),
        r.getObject("quote_id", UUID.class) != null, r.getObject("quote_id", UUID.class), r.getString("quote_number")),
        entity, request);
  }

  /** False when someone else saved first. */
  public boolean save(UUID entry, UUID entity, UUID request, int version, List<QuoteLineDraft> lines, UUID actor) {
    if (version < 0) return jdbc.update("""
        insert into public.service_request_quote_preparations(entry_id,entity_id,request_id,lines,updated_by)
        values (?,?,?,cast(? as jsonb),?) on conflict(entry_id) do nothing
        """, entry, entity, request, write(lines), actor) == 1;
    return jdbc.update("""
        update public.service_request_quote_preparations set lines=cast(? as jsonb),version=version+1,updated_by=?,updated_at=now()
        where entry_id=? and entity_id=? and request_id=? and version=?
        """, write(lines), actor, entry, entity, request, version) == 1;
  }

  /** The lines the automatic draft of one visit sends; empty when none were captured. */
  public List<QuoteLineDraft> forEntry(UUID entry, UUID entity) {
    return jdbc.query("select lines::text lines from public.service_request_quote_preparations where entry_id=? and entity_id=?",
        (r, n) -> read(r.getString("lines")), entry, entity).stream().findFirst().orElseGet(List::of);
  }
}
