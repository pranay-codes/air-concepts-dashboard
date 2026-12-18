package com.airconcepts.dashboard.workitems.operations;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * DEF-097: the vWork template a person chose for a quote's job. A template chosen while creating the draft quote by hand wins;
 * otherwise the one chosen on the quoting visit. The same precedence is applied in {@link AutomaticVworkJob}'s candidate query.
 */
@Repository
public class QuoteTemplateChoice {
  private final JdbcTemplate jdbc;
  public QuoteTemplateChoice(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public Optional<String> chosen(UUID entity, UUID workItem) {
    return jdbc.query("""
        select coalesce(
          (select o.vwork_template_ref from public.service_request_quote_operations o
            where o.entity_id=w.entity_id and o.external_id=w.xero_quote_id and o.vwork_template_ref is not null
            order by o.updated_at desc limit 1),
          (select s.vwork_template_ref from public.schedule_entries s
            where s.entity_id=w.entity_id and s.quote_item_id=w.id and s.status='QUOTED' and s.vwork_template_ref is not null
            order by s.updated_at desc,s.id limit 1)) ref
        from public.work_items w where w.entity_id=? and w.id=?
        """, (r, n) -> r.getString("ref"), entity, workItem).stream().filter(v -> v != null).findFirst();
  }
}
