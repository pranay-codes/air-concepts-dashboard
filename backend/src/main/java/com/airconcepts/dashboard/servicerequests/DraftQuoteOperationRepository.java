package com.airconcepts.dashboard.servicerequests;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Local reservations. Call claim and transitions inside short transactions, never around provider calls. */
@Repository
public class DraftQuoteOperationRepository {
  public record Operation(UUID entryId, UUID entityId, UUID requestId, UUID operationId, String status,
      UUID tenantId, UUID externalId, UUID contactId, UUID contactTenantId, String reference) {}
  private final JdbcTemplate jdbc;
  public DraftQuoteOperationRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }

  public Optional<Operation> claim() {
    jdbc.execute("select pg_advisory_xact_lock(150017)");
    var found=jdbc.query("""
        select o.*,r.xero_contact_id,r.contact_tenant_id,r.reference from public.schedule_draft_quote_operations o
        join public.service_requests r on r.id=o.request_id and r.entity_id=o.entity_id
        where o.status='QUEUED' and o.next_attempt_at<=now() order by o.created_at,o.entry_id limit 1 for update of o skip locked
        """, (r,n)->new Operation(r.getObject("entry_id",UUID.class),r.getObject("entity_id",UUID.class),
        r.getObject("request_id",UUID.class),r.getObject("operation_id",UUID.class),r.getString("status"),
        r.getObject("tenant_id",UUID.class),r.getObject("external_id",UUID.class),r.getObject("xero_contact_id",UUID.class),
        r.getObject("contact_tenant_id",UUID.class),r.getString("reference")));
    if (found.isEmpty()) return Optional.empty();
    var row=found.getFirst();
    jdbc.update("update public.schedule_draft_quote_operations set status='PENDING',updated_at=now() where entry_id=? and status='QUEUED'",row.entryId());
    return Optional.of(row);
  }
  public List<Operation> confirmed() {
    return jdbc.query("""
        select o.*,o.contact_id xero_contact_id,o.tenant_id contact_tenant_id,o.request_reference reference from public.schedule_draft_quote_operations o
        join public.service_requests r on r.id=o.request_id and r.entity_id=o.entity_id
        where o.status='CONFIRMED' and (o.error_code is null or o.error_code in ('QUOTE_LINK_RETRY','QUOTE_LINK_BUDGET_PAUSED'))
          and o.next_attempt_at<=now() order by o.updated_at,o.entry_id limit 20
        """, (r,n)->new Operation(r.getObject("entry_id",UUID.class),r.getObject("entity_id",UUID.class),
        r.getObject("request_id",UUID.class),r.getObject("operation_id",UUID.class),r.getString("status"),
        r.getObject("tenant_id",UUID.class),r.getObject("external_id",UUID.class),r.getObject("xero_contact_id",UUID.class),
        r.getObject("contact_tenant_id",UUID.class),r.getString("reference")));
  }
  public boolean stillEligible(Operation op, UUID tenant) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from public.schedule_entries s join public.service_requests r on r.id=s.service_request_id
          join public.xero_entity_connections c on c.entity_id=s.entity_id
          join public.green_line_entity_settings g on g.entity_id=s.entity_id and g.enabled
          where s.id=? and s.entity_id=? and s.service_request_id=? and s.status='AWAITING_QUOTE'
            and r.status<>'CLOSED' and r.xero_contact_id=? and r.contact_tenant_id=? and c.tenant_id=?
            and not exists(select 1 from public.service_request_quote_operations m where m.request_id=r.id
              and (m.status in ('PENDING','CONFIRMED','UNKNOWN') or (m.status='LINKED' and exists(select 1 from public.work_items w
                where w.entity_id=m.entity_id and w.xero_quote_id=m.external_id and w.xero_quote_status='DRAFT'
                  and w.dashboard_removed_at is null)))))
        """,Boolean.class,op.entryId(),op.entityId(),op.requestId(),op.contactId(),tenant,tenant));
  }
  public boolean financeAvailable(UUID entity) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from public.green_line_entity_settings g join public.staff_users u on u.id=g.default_owner_id
          where g.entity_id=? and u.active and u.role='FINANCIAL_ADMIN')
          or (select count(*)=1 from public.staff_users where active and role='FINANCIAL_ADMIN')
        """,Boolean.class,entity));
  }
  public int expiryDays(UUID entity) {
    var days=jdbc.queryForList("select request_quote_expiry_days from public.green_line_entity_settings where entity_id=?",Integer.class,entity);
    return days.isEmpty()?14:days.getFirst();
  }
  public boolean setTenant(Operation op, UUID tenant) {
    return jdbc.update("update public.schedule_draft_quote_operations set tenant_id=?,contact_id=?,request_reference=?,updated_at=now() where entry_id=? and status='PENDING'",tenant,op.contactId(),op.reference(),op.entryId())==1;
  }
  public boolean confirmed(Operation op, UUID quote) {
    return jdbc.update("update public.schedule_draft_quote_operations set status='CONFIRMED',external_id=?,error_code=null,updated_at=now() where entry_id=? and operation_id=? and status in ('PENDING','UNKNOWN')",quote,op.entryId(),op.operationId())==1;
  }
  public void requeueBudget(Operation op) {
    jdbc.update("update public.schedule_draft_quote_operations set status='QUEUED',error_code='XERO_DAILY_BUDGET_RESERVED',next_attempt_at=now()+interval '15 minutes',updated_at=now() where entry_id=? and status='PENDING'",op.entryId());
  }
  public void fail(Operation op, String code, boolean unknown) {
    jdbc.update("update public.schedule_draft_quote_operations set status=?,error_code=?,updated_at=now() where entry_id=? and status='PENDING'",
        unknown?"UNKNOWN":"FAILED",code,op.entryId());
  }
  public void stalePending() {
    jdbc.update("update public.schedule_draft_quote_operations set status='UNKNOWN',error_code='XERO_OUTCOME_UNKNOWN',updated_at=now() where status='PENDING' and updated_at < now() - interval '5 minutes'");
  }

  /** Links only the exact confirmed quote and assessment, after rechecking the current tenant and request. */
  public boolean link(Operation op) {
    jdbc.execute("select pg_advisory_xact_lock(150016)");
    jdbc.execute("select pg_advisory_xact_lock(150017)");
    var items=jdbc.queryForList("""
        select w.id from public.work_items w
        join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
        where w.entity_id=? and w.xero_tenant_id=? and w.xero_quote_id=? and w.xero_quote_status<>'DELETED'
          and (w.service_request_id is null or w.service_request_id=?) for update of w for share of c
        """,UUID.class,op.entityId(),op.tenantId(),op.externalId(),op.requestId());
    if (items.size()!=1) return false;
    UUID item=items.getFirst();
    if (!financeAvailable(op.entityId())) return false;
    if (Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from public.schedule_entries s join public.work_items w on w.id=s.quote_item_id
          where s.id=? and s.entity_id=? and s.service_request_id=? and s.status='QUOTED'
            and w.id=? and w.service_request_id=?)
        """,Boolean.class,op.entryId(),op.entityId(),op.requestId(),item,op.requestId()))) {
      assignFinance(op.entityId(),item);
      jdbc.update("update public.schedule_draft_quote_operations set status='LINKED',error_code=null,updated_at=now() where entry_id=? and status='CONFIRMED'",op.entryId());
      return true;
    }
    var locked=jdbc.queryForList("""
        select s.id from public.schedule_entries s join public.service_requests r on r.id=s.service_request_id
        join public.schedule_draft_quote_operations o on o.entry_id=s.id
        where s.id=? and s.entity_id=? and s.service_request_id=? and s.status='AWAITING_QUOTE'
          and r.status<>'CLOSED' and r.xero_contact_id=? and r.contact_tenant_id=?
          and o.status='CONFIRMED' and o.external_id=? for update of s,o,r
        """,UUID.class,op.entryId(),op.entityId(),op.requestId(),op.contactId(),op.tenantId(),op.externalId());
    if (locked.size()!=1) return false;
    int linked=jdbc.update("update public.work_items set service_request_id=?,version=version+1,updated_at=now() where id=? and entity_id=? and service_request_id is null",op.requestId(),item,op.entityId());
    if (linked==1) {
      jdbc.update("update public.service_requests set version=version+1,updated_at=now() where id=? and entity_id=?",op.requestId(),op.entityId());
      jdbc.update("""
          insert into public.service_request_events(entity_id,request_id,actor_id,source,event_type,before_value,after_value)
          values (?,?,null,'SYSTEM','LINKED','{}'::jsonb,jsonb_build_object('type','QUOTE','recordId',cast(? as text)))
          """,op.entityId(),op.requestId(),item);
    }
    assignFinance(op.entityId(),item);
    jdbc.update("update public.schedule_entries set status='QUOTED',quote_item_id=?,version=version+1,updated_at=now() where id=?",item,op.entryId());
    jdbc.update("update public.schedule_preparation_tasks set status='COMPLETED',closed_at=now() where entry_id=? and status='OUTSTANDING'",op.entryId());
    jdbc.update("""
        insert into public.schedule_events(entry_id,actor_id,source,event_type,before_value,after_value)
        values (?,null,'SYSTEM','QUOTE_LINKED',jsonb_build_object('status','AWAITING_QUOTE'),
          jsonb_build_object('status','QUOTED','quoteItemId',cast(? as text)))
        """,op.entryId(),item);
    jdbc.update("update public.schedule_draft_quote_operations set status='LINKED',error_code=null,updated_at=now() where entry_id=? and status='CONFIRMED'",op.entryId());
    return true;
  }
  /** Also used by quotes created by hand (DEF-096). */
  void assignFinance(UUID entity,UUID item) {
    UUID previousOwner=jdbc.queryForObject("select owner_id from public.work_items where id=? and entity_id=?",UUID.class,item,entity);
    // Prefer the entity's configured Financial Admin; if absent, use the sole active Financial Admin.
    jdbc.update("""
        with choice as (select coalesce(
          (select g.default_owner_id from public.green_line_entity_settings g join public.staff_users u on u.id=g.default_owner_id
            where g.entity_id=? and u.active and u.role='FINANCIAL_ADMIN'),
          (select min(id::text)::uuid from public.staff_users where active and role='FINANCIAL_ADMIN' having count(*)=1)) owner),
        resolved as (select case when w.owner_id is not null and w.owner_id is distinct from
            (select default_owner_id from public.green_line_entity_settings where entity_id=w.entity_id)
          then w.owner_id else choice.owner end owner from public.work_items w cross join choice where w.id=? and w.entity_id=?)
        update public.work_items w set owner_id=resolved.owner,
          attention_codes=case when resolved.owner is not distinct from w.owner_id then w.attention_codes
            when resolved.owner is null then array_append(array_remove(array_remove(w.attention_codes,'OWNER_INACTIVE'),'NO_DEFAULT_OWNER'),'NO_DEFAULT_OWNER')
            else array_remove(array_remove(w.attention_codes,'OWNER_INACTIVE'),'NO_DEFAULT_OWNER') end,
          version=w.version+1,updated_at=now() from resolved where w.id=? and w.entity_id=? and w.owner_id is distinct from resolved.owner
        """,entity,item,entity,item,entity);
    jdbc.update("""
        insert into public.work_item_events(entity_id,work_item_id,source,event_type,from_owner_id,to_owner_id)
        select entity_id,id,'SYSTEM','OWNER_ASSIGNED',cast(? as uuid),owner_id from public.work_items
        where id=? and entity_id=? and owner_id is distinct from cast(? as uuid)
        """,previousOwner,item,entity,previousOwner);
  }
  public void needsReview(Operation op) {
    jdbc.update("update public.schedule_draft_quote_operations set error_code='QUOTE_LINK_REVIEW_REQUIRED',updated_at=now() where entry_id=? and status='CONFIRMED'",op.entryId());
  }
  public void linkRetry(Operation op) {
    jdbc.update("""
        update public.schedule_draft_quote_operations set link_attempts=least(link_attempts+1,5),
          error_code=case when link_attempts+1>=5 then 'QUOTE_LINK_REVIEW_REQUIRED' else 'QUOTE_LINK_RETRY' end,
          next_attempt_at=now()+case link_attempts when 0 then interval '1 minute' when 1 then interval '5 minutes'
            when 2 then interval '15 minutes' else interval '30 minutes' end,updated_at=now()
        where entry_id=? and status='CONFIRMED'
        """,op.entryId());
  }
  public void linkBudgetPause(Operation op) {
    jdbc.update("update public.schedule_draft_quote_operations set error_code='QUOTE_LINK_BUDGET_PAUSED',next_attempt_at=now()+interval '15 minutes',updated_at=now() where entry_id=? and status='CONFIRMED'",op.entryId());
  }
}
