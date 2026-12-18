package com.airconcepts.dashboard.workitems;

import com.airconcepts.dashboard.workitems.QuoteDocumentViews.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** QV-03: the local records around a quote. Every read is scoped to the entity. */
@Repository
public class QuoteDocumentRepository {
  public record Item(UUID id, UUID entityId, UUID xeroQuoteId, UUID tenantId, UUID requestId, String vworkJobId,
      String customerName, String assignedUser, boolean archived) {}
  public record Request(UUID id, String reference, String siteAddress) {}
  public record Job(LinkedJob job, LinkedInvoice invoice) {}

  private final JdbcTemplate jdbc;

  public QuoteDocumentRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** Empty unless the quote belongs to the entity and to the Xero organisation it is connected to now. */
  public Optional<Item> item(UUID entity, UUID id) {
    return jdbc.query("""
        select w.id,w.entity_id,w.xero_quote_id,w.xero_tenant_id,w.service_request_id,w.vwork_job_id,w.customer_name,
          owner.display_name owner_name,w.dashboard_archived_at is not null archived
        from public.work_items w
        join public.entities e on e.id=w.entity_id and e.archived_at is null
        join public.green_line_entity_settings s on s.entity_id=w.entity_id and s.enabled
        join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
        left join public.staff_users owner on owner.id=w.owner_id
        where w.entity_id=? and w.id=? and w.dashboard_removed_at is null
        """, (r, n) -> new Item(r.getObject("id", UUID.class), r.getObject("entity_id", UUID.class),
        r.getObject("xero_quote_id", UUID.class), r.getObject("xero_tenant_id", UUID.class),
        r.getObject("service_request_id", UUID.class), r.getString("vwork_job_id"), r.getString("customer_name"),
        r.getString("owner_name"), r.getBoolean("archived")), entity, id).stream().findFirst();
  }

  public boolean unresolvedOperation(UUID entity, UUID item) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from public.external_operations where entity_id=? and work_item_id=?
          and status in ('PENDING','UNKNOWN'))
        """, Boolean.class, entity, item));
  }

  public Optional<Request> request(UUID entity, UUID id) {
    if (id == null) return Optional.empty();
    return jdbc.query("select id,reference,site_address from public.service_requests where entity_id=? and id=?",
        (r, n) -> new Request(r.getObject("id", UUID.class), r.getString("reference"), r.getString("site_address")),
        entity, id).stream().findFirst();
  }

  public List<Appointment> appointments(Item item) {
    return jdbc.query("""
        select id,kind,status,starts_at from public.schedule_entries
        where entity_id=? and status<>'CANCELLED' and (quote_item_id=? or service_request_id=?)
        order by starts_at,id limit 50
        """, (r, n) -> new Appointment(r.getObject("id", UUID.class), r.getString("kind"), r.getString("status"),
        r.getTimestamp("starts_at").toInstant()), item.entityId(), item.id(), item.requestId());
  }

  public Optional<Job> job(Item item) {
    if (item.vworkJobId() == null) return Optional.empty();
    return jdbc.query("""
        select vwork_job_id,reference,vwork_status,xero_invoice_id,invoice_number,invoice_status
        from public.vwork_jobs where entity_id=? and vwork_job_id=?
        """, (r, n) -> {
      var invoice = r.getObject("xero_invoice_id", UUID.class);
      return new Job(new LinkedJob(r.getString("vwork_job_id"), r.getString("reference"), r.getString("vwork_status")),
          invoice == null ? null : new LinkedInvoice(invoice, r.getString("invoice_number"), r.getString("invoice_status")));
    }, item.entityId(), item.vworkJobId()).stream().findFirst();
  }

  public void edited(Item item, UUID actor) {
    jdbc.update("""
        insert into public.work_item_events(entity_id,work_item_id,actor_id,source,event_type)
        values (?,?,?,'USER','QUOTE_EDITED')
        """, item.entityId(), item.id(), actor);
  }
}
