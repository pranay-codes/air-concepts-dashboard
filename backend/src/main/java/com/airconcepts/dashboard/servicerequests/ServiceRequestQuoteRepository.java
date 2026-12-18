package com.airconcepts.dashboard.servicerequests;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * DEF-096: reservations for quotes created by hand, and what the automatic path has already done for a request.
 * Call transitions inside short transactions, never around provider calls.
 */
@Repository
public class ServiceRequestQuoteRepository {
  public record Operation(UUID operationId, UUID entityId, UUID requestId, UUID actorId, String status, UUID tenantId,
      UUID contactId, String reference, UUID externalId) {}

  /** One earlier attempt on a request, by either path. */
  public record Attempt(String status, String errorCode) {}

  private final JdbcTemplate jdbc;

  public ServiceRequestQuoteRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public boolean enabled(UUID entity) {
    return Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists(select 1 from public.green_line_entity_settings where entity_id=? and enabled)", Boolean.class, entity));
  }

  /** The Xero organisation the entity is connected to now. */
  public Optional<UUID> connectedTenant(UUID entity) {
    return jdbc.query("select tenant_id from public.xero_entity_connections where entity_id=?",
        (r, n) -> r.getObject("tenant_id", UUID.class), entity).stream().findFirst();
  }

  /** A quote that still stands: declined, deleted and dashboard-removed quotes may be replaced. */
  public boolean hasLiveQuote(UUID entity, UUID request) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from public.work_items where entity_id=? and service_request_id=?
          and coalesce(xero_quote_status,'') not in ('DELETED','DECLINED') and dashboard_removed_at is null)
        """, Boolean.class, entity, request));
  }

  /** Attempts by hand and after assessments, newest first. */
  public List<Attempt> attempts(UUID entity, UUID request) {
    return jdbc.query("""
        select status,error_code from (
          select status,error_code,created_at as happened_at from public.service_request_quote_operations
            where entity_id=? and request_id=?
          union all
          select status,error_code,updated_at as happened_at from public.schedule_draft_quote_operations
            where entity_id=? and request_id=?) a
        order by happened_at desc
        """, (r, n) -> new Attempt(r.getString("status"), r.getString("error_code")), entity, request, entity, request);
  }

  public Optional<Operation> find(UUID operation) {
    return jdbc.query("select * from public.service_request_quote_operations where operation_id=?", this::operation, operation)
        .stream().findFirst();
  }

  public void reserve(Operation op) {
    jdbc.update("""
        insert into public.service_request_quote_operations(operation_id,entity_id,request_id,actor_id,status,tenant_id,
          contact_id,request_reference) values (?,?,?,?,'PENDING',?,?,?)
        """, op.operationId(), op.entityId(), op.requestId(), op.actorId(), op.tenantId(), op.contactId(), op.reference());
  }

  /** DEF-097: the vWork template chosen with the quote; null leaves the visit's choice or the entity default. */
  public void vworkTemplate(UUID operation, String templateRef) {
    jdbc.update("update public.service_request_quote_operations set vwork_template_ref=? where operation_id=?",
        templateRef, operation);
  }

  /** DEF-097: the template chosen on the request's latest quoting visit, to pre-fill the draft quote. */
  public Optional<String> visitTemplate(UUID entity, UUID request) {
    return jdbc.query("""
        select vwork_template_ref from public.schedule_entries
        where entity_id=? and service_request_id=? and vwork_template_ref is not null and status<>'CANCELLED'
        order by updated_at desc,id limit 1
        """, (r, n) -> r.getString(1), entity, request).stream().findFirst();
  }

  public void preparationVisits(UUID operation, List<UUID> visits) {
    jdbc.update(connection -> {
      var statement = connection.prepareStatement(
          "update public.service_request_quote_operations set preparation_entry_ids=? where operation_id=?");
      statement.setArray(1, connection.createArrayOf("uuid", visits.toArray()));
      statement.setObject(2, operation);
      return statement;
    });
  }

  public List<UUID> preparationVisits(UUID operation) {
    return jdbc.query("select unnest(preparation_entry_ids) id from public.service_request_quote_operations where operation_id=?",
        (r, n) -> r.getObject("id", UUID.class), operation);
  }

  /** The person has taken over: a queued automatic write must not also run. */
  public void cancelQueuedAutomatic(UUID entity, UUID request) {
    jdbc.update("""
        update public.schedule_draft_quote_operations set status='FAILED',error_code='MANUAL_ACTION',updated_at=now()
        where entity_id=? and request_id=? and status='QUEUED'
        """, entity, request);
  }

  /** Only after the person has confirmed that Xero holds no quote from the earlier attempts. */
  public void supersedeUnconfirmed(UUID entity, UUID request) {
    for (var table : List.of("public.service_request_quote_operations", "public.schedule_draft_quote_operations")) {
      jdbc.update("update " + table + " set status='FAILED',error_code='MANUAL_REPLACEMENT',updated_at=now()"
          + " where entity_id=? and request_id=? and status='UNKNOWN'", entity, request);
      jdbc.update("update " + table + " set status='RESOLVED',error_code='MANUAL_REPLACEMENT',updated_at=now()"
          + " where entity_id=? and request_id=? and status='CONFIRMED' and error_code='QUOTE_LINK_REVIEW_REQUIRED'",
          entity, request);
    }
  }

  public void confirmed(UUID operation, UUID quote) {
    jdbc.update("""
        update public.service_request_quote_operations set status='CONFIRMED',external_id=?,error_code=null,updated_at=now()
        where operation_id=? and status in ('PENDING','UNKNOWN')
        """, quote, operation);
  }

  public void fail(UUID operation, String code, boolean unknown) {
    jdbc.update("""
        update public.service_request_quote_operations set status=?,error_code=?,updated_at=now()
        where operation_id=? and status='PENDING'
        """, unknown ? "UNKNOWN" : "FAILED", code, operation);
  }

  /** A write interrupted by a restart may or may not have reached Xero. */
  public void stalePending() {
    jdbc.update("""
        update public.service_request_quote_operations set status='UNKNOWN',error_code='XERO_OUTCOME_UNKNOWN',updated_at=now()
        where status='PENDING' and updated_at < now() - interval '5 minutes'
        """);
  }

  /** Confirmed quotes not yet linked. The delay lets the creating request finish linking first. */
  public List<Operation> awaitingLink() {
    return jdbc.query("""
        select * from public.service_request_quote_operations
        where status='CONFIRMED' and (error_code is null or error_code in ('QUOTE_LINK_RETRY','QUOTE_LINK_BUDGET_PAUSED'))
          and next_attempt_at<=now() and updated_at < now() - interval '30 seconds'
        order by updated_at,operation_id limit 20
        """, this::operation);
  }

  /** The mirrored quote, locked, if it is free to join this request. */
  public Optional<UUID> linkableItem(Operation op) {
    return jdbc.query("""
        select w.id from public.work_items w
        join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
        where w.entity_id=? and w.xero_tenant_id=? and w.xero_quote_id=? and w.xero_quote_status<>'DELETED'
          and (w.service_request_id is null or w.service_request_id=?) for update of w for share of c
        """, (r, n) -> r.getObject("id", UUID.class), op.entityId(), op.tenantId(), op.externalId(), op.requestId())
        .stream().findFirst();
  }

  public void linked(UUID operation) {
    jdbc.update("""
        update public.service_request_quote_operations set status='LINKED',error_code=null,updated_at=now()
        where operation_id=? and status='CONFIRMED'
        """, operation);
  }

  public void needsReview(UUID operation) {
    jdbc.update("""
        update public.service_request_quote_operations set error_code='QUOTE_LINK_REVIEW_REQUIRED',updated_at=now()
        where operation_id=? and status='CONFIRMED'
        """, operation);
  }

  /** Our own daily call budget is not a failed attempt. */
  public void linkBudgetPause(UUID operation) {
    jdbc.update("""
        update public.service_request_quote_operations set error_code='QUOTE_LINK_BUDGET_PAUSED',
          next_attempt_at=now()+interval '15 minutes',updated_at=now() where operation_id=? and status='CONFIRMED'
        """, operation);
  }

  public void linkRetry(UUID operation) {
    jdbc.update("""
        update public.service_request_quote_operations set link_attempts=least(link_attempts+1,5),
          error_code=case when link_attempts+1>=5 then 'QUOTE_LINK_REVIEW_REQUIRED' else 'QUOTE_LINK_RETRY' end,
          next_attempt_at=now()+case link_attempts when 0 then interval '1 minute' when 1 then interval '5 minutes'
            when 2 then interval '15 minutes' else interval '30 minutes' end,updated_at=now()
        where operation_id=? and status='CONFIRMED'
        """, operation);
  }

  private Operation operation(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    return new Operation(r.getObject("operation_id", UUID.class), r.getObject("entity_id", UUID.class),
        r.getObject("request_id", UUID.class), r.getObject("actor_id", UUID.class), r.getString("status"),
        r.getObject("tenant_id", UUID.class), r.getObject("contact_id", UUID.class), r.getString("request_reference"),
        r.getObject("external_id", UUID.class));
  }
}
