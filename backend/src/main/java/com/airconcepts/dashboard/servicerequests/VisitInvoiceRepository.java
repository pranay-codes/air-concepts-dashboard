package com.airconcepts.dashboard.servicerequests;

import com.airconcepts.dashboard.xero.XeroInvoiceClient;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** BUG-02: the reservation for a chargeable visit's one draft invoice. Call in short transactions, never around a Xero call. */
@Repository
public class VisitInvoiceRepository {
  /** The contact is the service request's, or the one linked to a visit without a request. */
  public record Operation(UUID entryId, UUID entityId, UUID requestId, UUID operationId, String reference, UUID contactId,
      UUID contactTenantId, String issue, String siteAddress, Instant visitedAt) {
    // The stored operation key stays unique for legacy lookups. The displayed number need not be unique.
    public String businessReference() {
      if (requestId == null) return "Site visit " + com.airconcepts.dashboard.time.BusinessTime.dateOf(visitedAt);
      return reference.replaceFirst("-V[0-9a-f]{8}$", "");
    }
    @Override public String toString() { return "VisitInvoiceOperation[redacted]"; }
  }
  private static final String SELECT = """
      select o.entry_id,o.entity_id,o.request_id,o.operation_id,o.reference,s.description,coalesce(nullif(r.site_address,''),s.site_address) site_address,s.starts_at,
        coalesce(r.xero_contact_id,s.xero_contact_id) contact,
        case when r.xero_contact_id is not null then r.contact_tenant_id else s.contact_tenant_id end contact_tenant
      from public.schedule_visit_invoice_operations o
      join public.schedule_entries s on s.id=o.entry_id and s.entity_id=o.entity_id
      left join public.service_requests r on r.id=o.request_id and r.entity_id=o.entity_id
      """;
  private final JdbcTemplate jdbc;
  public VisitInvoiceRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  private static Operation row(ResultSet r, int n) throws SQLException {
    return new Operation(r.getObject("entry_id", UUID.class), r.getObject("entity_id", UUID.class), r.getObject("request_id", UUID.class),
        r.getObject("operation_id", UUID.class), r.getString("reference"), r.getObject("contact", UUID.class),
        r.getObject("contact_tenant", UUID.class), r.getString("description"), r.getString("site_address"),
        r.getTimestamp("starts_at").toInstant());
  }

  public Optional<Operation> claim() {
    var found = jdbc.query(SELECT + " where o.status='QUEUED' and o.next_attempt_at<=now() order by o.created_at,o.entry_id limit 1 for update of o skip locked",
        VisitInvoiceRepository::row);
    if (found.isEmpty()) return Optional.empty();
    jdbc.update("update public.schedule_visit_invoice_operations set status='PENDING',error_code=null,updated_at=now() where entry_id=?",
        found.getFirst().entryId());
    return Optional.of(found.getFirst());
  }
  /** Unconfirmed creates that are due to be looked up in Xero. They are never created again. */
  public List<Operation> unconfirmed() {
    return jdbc.query(SELECT + " where o.status='UNKNOWN' and o.lookups<5 and o.next_attempt_at<=now() order by o.next_attempt_at,o.entry_id limit 10",
        VisitInvoiceRepository::row);
  }
  public void stalePending() {
    jdbc.update("""
        update public.schedule_visit_invoice_operations set status='UNKNOWN',error_code='XERO_OUTCOME_UNKNOWN',updated_at=now()
        where status='PENDING' and updated_at<now()-interval '5 minutes'
        """);
  }
  public void sending(Operation op, UUID tenant) {
    jdbc.update("update public.schedule_visit_invoice_operations set tenant_id=?,contact_id=?,updated_at=now() where entry_id=? and status='PENDING'",
        tenant, op.contactId(), op.entryId());
  }
  public void receipt(Operation op, UUID tenant, UUID invoice) {
    jdbc.update("""
        update public.schedule_visit_invoice_operations set confirmed_invoice_id=?,tenant_id=?,updated_at=now()
        where operation_id=? and entity_id=? and status in ('PENDING','UNKNOWN') and confirmed_invoice_id is null
        """,invoice,tenant,op.operationId(),op.entityId());
  }
  public Optional<UUID> receiptId(Operation op, UUID tenant) {
    return jdbc.queryForList("""
        select confirmed_invoice_id from public.schedule_visit_invoice_operations
        where operation_id=? and entity_id=? and tenant_id=? and confirmed_invoice_id is not null
        """,UUID.class,op.operationId(),op.entityId(),tenant).stream().findFirst();
  }
  public boolean created(Operation op, UUID tenant, XeroInvoiceClient.WorkflowInvoice invoice) {
    return jdbc.update("""
        update public.schedule_visit_invoice_operations set status='CREATED',tenant_id=?,invoice_id=?,invoice_number=?,invoice_status=?,
          error_code=null,updated_at=now() where entry_id=? and status in ('PENDING','UNKNOWN')
        """, tenant, invoice.id(), invoice.number(), invoice.status().name(), op.entryId()) == 1;
  }
  public void failed(Operation op, String code, boolean unknown) {
    jdbc.update("""
        update public.schedule_visit_invoice_operations set status=?,error_code=?,next_attempt_at=now()+interval '2 minutes',updated_at=now()
        where entry_id=? and status='PENDING'
        """, unknown ? "UNKNOWN" : "FAILED", code, op.entryId());
  }
  public void requeue(Operation op) {
    jdbc.update("""
        update public.schedule_visit_invoice_operations set status='QUEUED',error_code='XERO_DAILY_BUDGET_RESERVED',
          next_attempt_at=now()+interval '15 minutes',updated_at=now() where entry_id=? and status='PENDING'
        """, op.entryId());
  }
  public void lookedUp(Operation op, boolean counted) {
    jdbc.update("""
        update public.schedule_visit_invoice_operations set lookups=least(lookups+?,5),next_attempt_at=now()+interval '15 minutes',updated_at=now()
        where entry_id=? and status='UNKNOWN'
        """, counted ? 1 : 0, op.entryId());
  }
}
