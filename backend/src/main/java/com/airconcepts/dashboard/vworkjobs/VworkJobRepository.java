package com.airconcepts.dashboard.vworkjobs;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Writes and locking for vWork jobs. Callers hold the surrounding transaction. No user text is interpolated into SQL. */
@Repository
public class VworkJobRepository {
  /** The Xero invoice cache on a job: the last values Xero reported. */
  public record InvoiceFields(UUID id, UUID tenantId, String number, String status, Boolean sent, BigDecimal total,
      BigDecimal amountDue, LocalDate date, LocalDate dueDate, String reference, UUID contactId, String origin) {}
  public record Row(UUID id, UUID entityId, String vworkJobId, String reference, String customerName, String description,
      String vworkStatus, String workerName, Instant scheduledStart, Instant completedAt, boolean deleted,
      InvoiceFields invoice, InvoicingStatus invoicing, String reviewReason, String noInvoiceReason, UUID ownerId,
      boolean historic, Instant firstCompletedSeenAt, Instant invoicedAt, Instant fetchedAt, Instant lastInvoiceCheckAt, int version,
      boolean manuallyInvoiced) {
    public boolean completed() { return "COMPLETED".equals(vworkStatus); }
    public boolean hasInvoice() { return invoice != null && invoice.id() != null; }
  }
  /** What the workflow decided; one UPDATE writes all of it, guarded by the version read under the row lock. */
  public record Change(InvoicingStatus status, String reviewReason, String noInvoiceReason, UUID ownerId, InvoiceFields invoice,
      Instant invoicedAt, Instant checkedAt) {}
  public record QuoteLink(UUID workItemId, UUID xeroQuoteId, String quoteNumber, String quoteStatus, String stage,
      UUID contactId, String customerName, String jobId) {}
  /** FR-02: the booked breakdown or maintenance work a job was created for, as it was sent to vWork. */
  public record BookedWork(String reference, UUID contactId, UUID contactTenantId, String issue, String siteAddress) {
    private static final java.util.regex.Pattern REFERENCE = java.util.regex.Pattern.compile("(SR-[0-9]{4,9})(-[0-9a-f]{8}|-[0-9]{1,3})?");
    /** The service request number shown on an invoice, without the part that tells one booking from another. */
    public String requestReference() {
      var match = REFERENCE.matcher(reference);
      return match.matches() ? match.group(1) : reference;
    }
    /** True when other records of the same request can carry this reference, so it cannot identify the job's invoice. */
    public boolean sharedReference() {
      var match = REFERENCE.matcher(reference);
      return match.matches() && (match.group(2) == null || match.group(2).length() < 9);
    }
    @Override public String toString() { return "BookedWork[redacted]"; }
  }
  private final JdbcTemplate jdbc;
  public VworkJobRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** Serialises everything that touches one vWork job, across webhook, sync and user actions. */
  public void lockJob(String vworkJobId) {
    jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))", Object.class, "vwork-job:" + vworkJobId);
  }

  public Optional<Row> lockByVworkId(String vworkJobId) {
    return jdbc.query("select * from public.vwork_jobs where vwork_job_id=? for update", (rs, n) -> row(rs), vworkJobId).stream().findFirst();
  }
  public Optional<Row> find(UUID entity, String vworkJobId) {
    return jdbc.query("select * from public.vwork_jobs where entity_id=? and vwork_job_id=?", (rs, n) -> row(rs), entity, vworkJobId)
        .stream().findFirst();
  }
  public Optional<UUID> entityOfJob(String vworkJobId) {
    return jdbc.query("select entity_id from public.vwork_jobs where vwork_job_id=?", (rs, n) -> rs.getObject(1, UUID.class), vworkJobId).stream().findFirst();
  }
  public Optional<Row> lockInEntity(UUID entity, String vworkJobId) {
    return jdbc.query("select * from public.vwork_jobs where entity_id=? and vwork_job_id=? for update", (rs, n) -> row(rs), entity, vworkJobId)
        .stream().findFirst();
  }

  public void recordLocation(UUID entity, UUID job, String site, String contact) {
    if (site != null || contact != null)
      jdbc.update("update public.vwork_jobs set work_site=coalesce(?,work_site),work_contact=coalesce(?,work_contact) where entity_id=? and id=?",
          site, contact, entity, job);
  }

  public Optional<BookedWork> bookedWork(UUID entity, UUID job) {
    return jdbc.query("select * from public.schedule_job_operations where entity_id=? and job_id=? and status='SUCCEEDED'",
        (rs, n) -> new BookedWork(rs.getString("reference"), rs.getObject("contact_id", UUID.class), rs.getObject("contact_tenant_id", UUID.class),
            rs.getString("description"), rs.getString("site_address")), entity, job).stream().findFirst();
  }

  public UUID insert(UUID entity, String vworkJobId, String reference, String customer, String description, String status,
      String worker, Instant scheduled, Instant completed, boolean historic, Instant firstCompletedSeen, Instant fetchedAt) {
    return jdbc.queryForObject("""
        insert into public.vwork_jobs(entity_id,vwork_job_id,reference,customer_name,description,vwork_status,worker_name,
          scheduled_start,completed_at,historic,first_completed_seen_at,fetched_at)
        values (?,?,?,?,?,?,?,?,?,?,?,?) returning id
        """, UUID.class, entity, vworkJobId, reference, customer, description, status, worker, ts(scheduled), ts(completed), historic,
        ts(firstCompletedSeen), ts(fetchedAt));
  }

  public int updateObserved(UUID id, int version, String reference, String customer, String description, String status,
      String worker, Instant scheduled, Instant completed, boolean historic, Instant firstCompletedSeen, Instant fetchedAt) {
    return jdbc.update("""
        update public.vwork_jobs set reference=coalesce(?,reference),customer_name=coalesce(?,customer_name),
          description=coalesce(?,description),vwork_status=?,worker_name=?,scheduled_start=?,completed_at=?,vwork_deleted=false,
          historic=?,first_completed_seen_at=?,fetched_at=?,updated_at=now(),version=version+1
        where id=? and version=?
        """, reference, customer, description, status, worker, ts(scheduled), ts(completed), historic, ts(firstCompletedSeen),
        ts(fetchedAt), id, version);
  }

  public int markDeleted(UUID id, int version, Instant fetchedAt) {
    return jdbc.update("update public.vwork_jobs set vwork_deleted=true,fetched_at=?,updated_at=now(),version=version+1 where id=? and version=?",
        ts(fetchedAt), id, version);
  }

  public int apply(UUID id, int version, Change c) {
    var i = c.invoice();
    return jdbc.update("""
        update public.vwork_jobs set invoicing_status=?,review_reason=?,no_invoice_reason=?,owner_id=?,xero_invoice_id=?,
          invoice_tenant_id=?,invoice_number=?,invoice_status=?,invoice_sent=?,invoice_total=?,invoice_amount_due=?,invoice_date=?,
          invoice_due_date=?,invoice_reference=?,invoice_contact_id=?,invoice_origin=?,invoiced_at=?,last_invoice_check_at=?,
          manually_invoiced=false,updated_at=now(),version=version+1
        where id=? and version=?
        """, c.status().name(), c.reviewReason(), c.noInvoiceReason(), c.ownerId(),
        i == null ? null : i.id(), i == null ? null : i.tenantId(), i == null ? null : i.number(), i == null ? null : i.status(),
        i == null ? null : i.sent(), i == null ? null : i.total(), i == null ? null : i.amountDue(), i == null ? null : i.date(),
        i == null ? null : i.dueDate(), i == null ? null : i.reference(), i == null ? null : i.contactId(), i == null ? null : i.origin(),
        ts(c.invoicedAt()), ts(c.checkedAt()), id, version);
  }

  /**
   * GL-VJ-06: a person marked the job invoiced whatever Xero shows. Any linked invoice is kept, and the automatic workflow
   * leaves the job alone from now on; every other status change (through apply) clears the mark.
   */
  public int markManuallyInvoiced(UUID id, int version, Instant at) {
    return jdbc.update("""
        update public.vwork_jobs set invoicing_status='INVOICED',manually_invoiced=true,review_reason=null,owner_id=null,
          invoiced_at=coalesce(invoiced_at,?),updated_at=now(),version=version+1
        where id=? and version=?
        """, ts(at), id, version);
  }

  public int touchInvoiceCheck(UUID id, Instant at) {
    return jdbc.update("update public.vwork_jobs set last_invoice_check_at=? where id=?", ts(at), id);
  }
  public int setOwner(UUID id, int version, UUID owner) {
    return jdbc.update("update public.vwork_jobs set owner_id=?,updated_at=now(),version=version+1 where id=? and version=?", owner, id, version);
  }

  public Optional<QuoteLink> quoteFor(UUID entity, String vworkJobId) {
    return jdbc.query("""
        select w.id,w.xero_quote_id,w.quote_number,w.xero_quote_status,w.stage,w.xero_contact_id,w.customer_name,w.job_id
        from public.work_items w where w.entity_id=? and w.vwork_job_id=?
        """, (rs, n) -> new QuoteLink(rs.getObject("id", UUID.class), rs.getObject("xero_quote_id", UUID.class), rs.getString("quote_number"),
        rs.getString("xero_quote_status"), rs.getString("stage"), rs.getObject("xero_contact_id", UUID.class),
        rs.getString("customer_name"), rs.getString("job_id")), entity, vworkJobId).stream().findFirst();
  }

  public int bumpVersion(UUID job, int version) {
    return jdbc.update("update public.vwork_jobs set version=version+1,updated_at=now() where id=? and version=?", job, version);
  }

  public int attachQuote(UUID entity, String jobId, UUID item) {
    return jdbc.update("""
        update public.work_items w set vwork_job_id=?,stage='JOB_CREATED',stage_entered_at=now(),late_after=null,
          vwork_status=j.vwork_status,technician_name=j.worker_name,scheduled_start=j.scheduled_start,completed_at=j.completed_at,
          vwork_search_state='FOUND',attention_codes=array_remove(array_remove(array_remove(w.attention_codes,'NO_SERVICE_MANAGER'),'NO_DEFAULT_OWNER'),'OWNER_INACTIVE'),
          version=w.version+1,updated_at=now()
        from public.vwork_jobs j
        where w.entity_id=? and w.id=? and j.entity_id=w.entity_id and j.vwork_job_id=?
          and w.vwork_job_id is null and w.stage<>'CLOSED' and w.xero_quote_status not in ('DELETED','DECLINED')
          and w.dashboard_removed_at is null and w.dashboard_archived_at is null
          and (j.invoice_contact_id is null or w.xero_contact_id is null or j.invoice_contact_id=w.xero_contact_id)
          and exists (select 1 from public.xero_entity_connections c where c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id)
          and not exists (select 1 from public.external_operations o where o.entity_id=w.entity_id and o.work_item_id=w.id and o.status in ('PENDING','UNKNOWN'))
        """, jobId, entity, item, jobId);
  }

  /** Another job in the entity that already holds this Xero invoice. */
  public Optional<String> jobHoldingInvoice(UUID entity, UUID invoice, UUID exceptJob) {
    return jdbc.query("select vwork_job_id from public.vwork_jobs where entity_id=? and xero_invoice_id=? and id<>?",
        (rs, n) -> rs.getString(1), entity, invoice, exceptJob).stream().findFirst();
  }

  /** Invoices a person unlinked from this job as wrong, which discovery must not offer again. */
  public java.util.Set<UUID> unlinkedInvoiceIds(UUID job) {
    var ids = new java.util.HashSet<UUID>();
    for (String value : jdbc.queryForList("select after->>'value' from public.vwork_job_events where job_id=? and event_type='INVOICE_UNLINKED'", String.class, job)) {
      try { if (value != null) ids.add(UUID.fromString(value)); } catch (IllegalArgumentException ignored) { }
    }
    return java.util.Set.copyOf(ids);
  }

  /** The entity's Financial admin, only while still an active Director or Financial Admin. */
  public Optional<UUID> activeFinancialAdmin(UUID entity) {
    return jdbc.query("""
        select s.default_owner_id from public.green_line_entity_settings s
        join public.staff_users d on d.id=s.default_owner_id and d.active and d.role in ('DIRECTOR','FINANCIAL_ADMIN')
        where s.entity_id=? and s.enabled
        """, (rs, n) -> rs.getObject(1, UUID.class), entity).stream().findFirst();
  }

  public Optional<String> staffEmail(UUID staff) {
    return jdbc.query("select email from public.staff_users where id=? and active", (rs, n) -> rs.getString(1), staff).stream().findFirst();
  }

  /** Inserts the audit record. A null actor means the system acted. */
  public void event(UUID entity, UUID job, UUID actor, String source, String type, String result, String before, String after) {
    jdbc.update("""
        insert into public.vwork_job_events(entity_id,job_id,actor_id,source,event_type,result,before,after)
        values (?,?,?,?,?,?,jsonb_build_object('value',cast(? as text)),jsonb_build_object('value',cast(? as text)))
        """, entity, job, actor, source, type, result, before, after);
  }

  /** As above, with the person's written reason kept beside the value in the event. */
  public void event(UUID entity, UUID job, UUID actor, String source, String type, String result, String before, String after, String reason) {
    jdbc.update("""
        insert into public.vwork_job_events(entity_id,job_id,actor_id,source,event_type,result,before,after)
        values (?,?,?,?,?,?,jsonb_build_object('value',cast(? as text)),jsonb_build_object('value',cast(? as text),'reason',cast(? as text)))
        """, entity, job, actor, source, type, result, before, after, reason);
  }

  /** One row per job, kind and recipient, so a repeated event never sends a second email. */
  public boolean enqueueNotification(UUID entity, UUID job, UUID recipient) {
    return jdbc.update("""
        insert into public.vwork_job_notifications(entity_id,job_id,kind,recipient_id,next_attempt_at)
        values (?,?,'READY_TO_INVOICE',?,now()) on conflict (job_id,kind,recipient_id) do nothing
        """, entity, job, recipient) == 1;
  }

  /** A completed job whose Xero invoice, or lack of one, has not been checked lately. Oldest check first. */
  /** GL-XB-01/03: entities with jobs awaiting invoicing whose invoice recheck interval has passed. */
  public List<UUID> invoiceRefreshDue(Instant now) {
    return jdbc.query("""
        select s.entity_id from public.green_line_entity_settings s
        join public.entities e on e.id=s.entity_id and e.archived_at is null
        join public.xero_entity_connections c on c.entity_id=s.entity_id
        left join public.xero_sync_cursors k on k.entity_id=s.entity_id and k.kind='INVOICES'
        where s.enabled
          and (k.attempted_at is null
            or k.attempted_at<cast(? as timestamptz) - s.invoice_recheck_minutes * interval '1 minute')
          and exists(select 1 from public.vwork_jobs j where j.entity_id=s.entity_id and not j.vwork_deleted
            and (j.invoicing_status in ('READY_TO_INVOICE','INVOICE_CREATED','NEEDS_REVIEW')
              -- SR-FR-30: an open service request waits for this invoice to be paid.
              or (j.invoicing_status='INVOICED' and coalesce(j.invoice_status,'') not in ('PAID','VOIDED','DELETED')
                and exists(select 1 from public.service_requests r where r.id=j.service_request_id and r.status<>'CLOSED'))))
        """, (rs, n) -> rs.getObject("entity_id", UUID.class), ts(now));
  }

  public record RecheckTarget(UUID entityId, String vworkJobId) {}

  /** One entity's jobs still awaiting invoicing: unsent invoices first, then the least recently checked (GL-STATUS-09). */
  public List<String> awaitingInvoice(UUID entity, int limit) {
    return jdbc.queryForList("""
        select vwork_job_id from public.vwork_jobs
        where entity_id=? and invoicing_status in ('READY_TO_INVOICE','INVOICE_CREATED','NEEDS_REVIEW') and not vwork_deleted
        order by (invoicing_status<>'INVOICE_CREATED'),last_invoice_check_at nulls first,id limit ?
        """, String.class, entity, limit);
  }

  /** Completed jobs never checked against Xero (the lookup failed or the entity was not connected at the time). */
  public List<RecheckTarget> uncheckedCompleted(int limit) {
    return jdbc.query("""
        select j.entity_id,j.vwork_job_id from public.vwork_jobs j
        join public.entities e on e.id=j.entity_id and e.archived_at is null
        join public.green_line_entity_settings s on s.entity_id=j.entity_id and s.enabled
        where j.vwork_status='COMPLETED' and j.invoicing_status='NOT_COMPLETED' order by j.updated_at,j.id limit ?
        """, (rs, n) -> new RecheckTarget(rs.getObject("entity_id", UUID.class), rs.getString("vwork_job_id")), limit);
  }

  /** The per-entity backfill window: set once, then marked complete after one full successful read. */
  public Optional<Instant> backfillFrom(UUID entity, Instant now, int days) {
    jdbc.update("""
        insert into public.vwork_job_sync_state(entity_id,backfill_from) values (?,?) on conflict (entity_id) do nothing
        """, entity, Timestamp.from(now.minus(java.time.Duration.ofDays(days))));
    return jdbc.query("select backfill_from from public.vwork_job_sync_state where entity_id=? and backfilled_at is null",
        (rs, n) -> rs.getTimestamp(1).toInstant(), entity).stream().findFirst();
  }
  public void backfillComplete(UUID entity, Instant at) {
    jdbc.update("update public.vwork_job_sync_state set backfilled_at=?,updated_at=now() where entity_id=? and backfilled_at is null", ts(at), entity);
  }

  static Row row(ResultSet rs) throws SQLException {
    UUID invoiceId = rs.getObject("xero_invoice_id", UUID.class);
    InvoiceFields invoice = invoiceId == null ? null : new InvoiceFields(invoiceId, rs.getObject("invoice_tenant_id", UUID.class),
        rs.getString("invoice_number"), rs.getString("invoice_status"), rs.getObject("invoice_sent", Boolean.class),
        rs.getBigDecimal("invoice_total"), rs.getBigDecimal("invoice_amount_due"), rs.getObject("invoice_date", LocalDate.class),
        rs.getObject("invoice_due_date", LocalDate.class), rs.getString("invoice_reference"),
        rs.getObject("invoice_contact_id", UUID.class), rs.getString("invoice_origin"));
    return new Row(rs.getObject("id", UUID.class), rs.getObject("entity_id", UUID.class), rs.getString("vwork_job_id"),
        rs.getString("reference"), rs.getString("customer_name"), rs.getString("description"), rs.getString("vwork_status"),
        rs.getString("worker_name"), instant(rs, "scheduled_start"), instant(rs, "completed_at"), rs.getBoolean("vwork_deleted"),
        invoice, InvoicingStatus.valueOf(rs.getString("invoicing_status")), rs.getString("review_reason"),
        rs.getString("no_invoice_reason"), rs.getObject("owner_id", UUID.class), rs.getBoolean("historic"),
        instant(rs, "first_completed_seen_at"), instant(rs, "invoiced_at"), instant(rs, "fetched_at"),
        instant(rs, "last_invoice_check_at"), rs.getInt("version"), rs.getBoolean("manually_invoiced"));
  }
  static Instant instant(ResultSet rs, String name) throws SQLException {
    var t = rs.getTimestamp(name); return t == null ? null : t.toInstant();
  }
  static Timestamp ts(Instant value) { return value == null ? null : Timestamp.from(value); }
}
