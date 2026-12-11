package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.xero.XeroInvoiceClient;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** GL-XB-03: the local copy of Xero sales invoices. Every statement is scoped to one entity and its Xero organisation. */
@Repository
public class StoredInvoiceRepository {
  private static final String SELECT = "select invoice_id,invoice_number,reference,status,total,amount_due,invoice_date,"
      + "due_date,sent_to_contact,contact_id from public.xero_sales_invoices where entity_id=? and tenant_id=? ";
  private final JdbcTemplate jdbc;
  public StoredInvoiceRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public void upsert(UUID entity, UUID tenant, List<XeroInvoiceClient.WorkflowInvoice> invoices) {
    if (invoices.isEmpty()) return;
    jdbc.batchUpdate("insert into public.xero_sales_invoices as s(entity_id,tenant_id,invoice_id,invoice_number,reference,"
        + "status,total,amount_due,invoice_date,due_date,sent_to_contact,contact_id) values (?,?,?,?,?,?,?,?,?,?,?,?) "
        + "on conflict (entity_id,tenant_id,invoice_id) do update set invoice_number=excluded.invoice_number,"
        + "reference=excluded.reference,status=excluded.status,total=excluded.total,amount_due=excluded.amount_due,"
        + "invoice_date=excluded.invoice_date,due_date=excluded.due_date,"
        + "sent_to_contact=coalesce(excluded.sent_to_contact,s.sent_to_contact),contact_id=excluded.contact_id,fetched_at=now()",
        invoices.stream().map(i -> new Object[] {entity, tenant, i.id(), i.number(), i.reference(), i.status().name(), i.total(),
            i.amountDue(), date(i.date()), date(i.dueDate()), i.sentToContact(), i.contactId()}).toList());
  }

  public Optional<XeroInvoiceClient.WorkflowInvoice> find(UUID entity, UUID tenant, UUID invoice) {
    return jdbc.query(SELECT + "and invoice_id=?", StoredInvoiceRepository::row, entity, tenant, invoice).stream().findFirst();
  }

  /** Live invoices whose reference contains any term. The caller applies the whole-word rule. */
  public List<XeroInvoiceClient.WorkflowInvoice> search(UUID entity, UUID tenant, List<String> terms) {
    if (terms.isEmpty()) return List.of();
    var args = new ArrayList<Object>(List.of(entity, tenant));
    args.addAll(terms);
    return jdbc.query(SELECT + "and status not in ('VOIDED','DELETED') and ("
        + String.join(" or ", terms.stream().map(term -> "strpos(lower(reference),lower(?))>0").toList()) + ")",
        StoredInvoiceRepository::row, args.toArray());
  }

  /**
   * Linked invoices to read by ID: awaiting sending, awaiting action and missing from the copy, or awaiting a payment that
   * an open service request depends on (SR-FR-30).
   */
  public List<UUID> linkedToRead(UUID entity, UUID tenant) {
    return jdbc.queryForList("""
        select j.xero_invoice_id from public.vwork_jobs j
        left join public.xero_sales_invoices s on s.entity_id=j.entity_id and s.invoice_id=j.xero_invoice_id and s.tenant_id=?
        where j.entity_id=? and not j.vwork_deleted and j.xero_invoice_id is not null
          and (j.invoicing_status='INVOICE_CREATED' or (j.invoicing_status='NEEDS_REVIEW' and s.invoice_id is null)
            or (j.invoicing_status='INVOICED' and coalesce(s.status,j.invoice_status,'') not in ('PAID','VOIDED','DELETED')
              and exists(select 1 from public.service_requests r where r.id=j.service_request_id and r.status<>'CLOSED')))
        order by j.last_invoice_check_at nulls first limit 100
        """, UUID.class, tenant, entity);
  }

  public void remove(UUID entity, UUID tenant, UUID invoice) {
    jdbc.update("delete from public.xero_sales_invoices where entity_id=? and tenant_id=? and invoice_id=?", entity, tenant, invoice);
  }

  private static XeroInvoiceClient.WorkflowInvoice row(ResultSet r, int index) throws SQLException {
    return new XeroInvoiceClient.WorkflowInvoice(r.getObject("invoice_id", UUID.class), r.getString("invoice_number"),
        InvoiceStatus.valueOf(r.getString("status")), r.getBigDecimal("total"), r.getBigDecimal("amount_due"),
        r.getObject("due_date", LocalDate.class), r.getObject("sent_to_contact", Boolean.class), r.getString("reference"),
        r.getObject("contact_id", UUID.class), r.getObject("invoice_date", LocalDate.class));
  }
  private static Date date(LocalDate value) { return value == null ? null : Date.valueOf(value); }
}
