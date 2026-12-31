package com.airconcepts.dashboard.scheduling;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** JDBC persistence, called inside the service transaction. All SQL arguments are bound. */
@Repository
public class ScheduleRepository {
  private final JdbcTemplate jdbc;
  private final JsonMapper json = JsonMapper.builder().build();
  public ScheduleRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
  /**
   * DEF-009: a work period is done once vWork reports its job completed. Derived from the synced job rather than stored, so
   * every sync path and existing records agree, and a job reopened in vWork shows as scheduled again. Needs aliases s and j.
   */
  public static final String EFFECTIVE_STATUS = "case when s.kind='OPERATIONAL' and s.status='SCHEDULED' and not coalesce(j.vwork_deleted,false) "
      + "and j.vwork_status='COMPLETED' then 'COMPLETED' else s.status end";
  private static final String SELECT = "select " + EFFECTIVE_STATUS + " effective_status,j.reference job_reference,booking.status booking_status," + """
      s.*,coalesce(j.work_site,nullif(sr.site_address,''),s.site_address) effective_site,
      coalesce(nullif(sr.contact_details,''),j.work_contact,s.contact_details) effective_contact,e.display_name entity_name,j.vwork_job_id,j.customer_name job_customer_name,j.description job_description,j.vwork_status job_status,w.quote_number,w.xero_quote_id,contact.name xero_contact_name,case when s.service_request_id is not null then sr.reference end service_request_reference,
        array(select a.employee_id from public.schedule_assignments a where a.entry_id=s.id order by a.employee_id) employees
      from public.schedule_entries s join public.entities e on e.id=s.entity_id
      left join public.vwork_jobs j on j.id=s.job_id and j.entity_id=s.entity_id
      left join public.work_items w on w.id=s.quote_item_id and w.entity_id=s.entity_id
      left join public.schedule_xero_contacts contact on contact.entity_id=s.entity_id and contact.tenant_id=s.contact_tenant_id and contact.contact_id=s.xero_contact_id
      left join public.service_requests sr on sr.id=coalesce(s.service_request_id,j.service_request_id) and sr.entity_id=s.entity_id and sr.deleted_at is null
      left join public.schedule_job_operations booking on booking.id=s.job_operation_id and booking.entity_id=s.entity_id
      """;
  private static Instant instant(ResultSet r, String name) throws SQLException {
    var value = r.getTimestamp(name); return value == null ? null : value.toInstant();
  }
  private static final RowMapper<ScheduleEntry> ROW = (r,n) -> new ScheduleEntry(r.getObject("id",UUID.class),r.getObject("entity_id",UUID.class),
      r.getString("entity_name"),r.getString("kind"),r.getObject("job_id",UUID.class),r.getString("vwork_job_id"),
      Objects.requireNonNullElse(r.getString("job_customer_name"),r.getString("customer_name")),r.getString("effective_contact"),r.getString("effective_site"),Objects.requireNonNullElse(r.getString("job_description"),r.getString("description")),r.getString("notes"),
      instant(r,"starts_at"),instant(r,"ends_at"),List.of((UUID[])r.getArray("employees").getArray()),r.getObject("responsible_id",UUID.class),
      r.getString("effective_status"),r.getObject("quote_item_id",UUID.class),r.getString("sync_status"),r.getString("sync_error"),instant(r,"last_synced_at"),r.getString("external_ref"),r.getInt("version"),r.getString("quote_number"),r.getObject("xero_quote_id",UUID.class),r.getString("job_status"),r.getObject("xero_contact_id",UUID.class),r.getString("xero_contact_name"),
      // A deleted request has no reference here, so its cancelled appointments stop pointing at it.
      r.getString("service_request_reference")==null?null:r.getObject("service_request_id",UUID.class),r.getString("service_request_reference"),r.getString("outcome"),r.getString("findings"),r.getBoolean("chargeable"),r.getString("vwork_template_ref"),r.getString("job_reference"),
      r.getString("job_type"),r.getObject("job_operation_id",UUID.class),r.getString("booking_status"));

  /** Serialises overlapping cross-entity writes, including conflict preview+save and workflow changes. */
  public void lock() { jdbc.execute("select pg_advisory_xact_lock(150017)"); }
  public boolean connected(UUID entity) {
    return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.xero_entity_connections c join public.entities e on e.id=c.entity_id where c.entity_id=? and e.archived_at is null)",Boolean.class,entity));
  }
  public void lockContext(UUID entity) {
    if(jdbc.queryForList("select e.id from public.entities e join public.xero_entity_connections c on c.entity_id=e.id where e.id=? and e.archived_at is null for share of e,c",entity).isEmpty())
      throw new com.airconcepts.dashboard.web.ApiFailure(org.springframework.http.HttpStatus.CONFLICT,"SCHEDULE_INVALID","Choose a connected, active entity.");
  }
  public Optional<ScheduleEntry> find(UUID id) { return jdbc.query(SELECT+" where s.id=?",ROW,id).stream().findFirst(); }
  public List<ScheduleEntry> calendar(Instant from, Instant to) {
    return jdbc.query(SELECT+" join public.xero_entity_connections c on c.entity_id=s.entity_id where e.archived_at is null and s.starts_at<? and s.ends_at>? order by s.starts_at,s.id limit 2001",ROW,Timestamp.from(to),Timestamp.from(from));
  }
  public List<ScheduleEmployee> employees() {
    return jdbc.query("select id,display_name,active from public.staff_users where role<>'ADMIN' order by lower(display_name),id",
        (r,n)-> new ScheduleEmployee(r.getObject("id",UUID.class),r.getString("display_name"),r.getBoolean("active")));
  }
  public boolean employeesValid(List<UUID> ids,List<UUID> retainedHistorical) {
    var staff=jdbc.queryForList("select id,active from public.staff_users where role<>'ADMIN' and id in ("+marks(ids.size())+") order by id for share",ids.toArray());
    return staff.size()==ids.size() && staff.stream().allMatch(row->Boolean.TRUE.equals(row.get("active"))||retainedHistorical.contains(row.get("id")));
  }
  public List<ScheduleConflict> conflicts(UUID exclude, Instant from, Instant to, List<UUID> employees) {
    var args = new ArrayList<Object>(); args.add(exclude); args.add(Timestamp.from(to)); args.add(Timestamp.from(from)); args.addAll(employees);
    // Include archived/disconnected commitments, but mask details later against currently authorised entities.
    return jdbc.query("""
        select case when e.id is not null and c.entity_id is not null then s.id else md5(s.id::text||':busy')::uuid end id,
          a.employee_id,u.display_name,s.starts_at,s.ends_at,s.version,
          case when e.id is not null and c.entity_id is not null then
            (case when s.kind='QUOTING' then 'Quoting appointment' when s.job_type='BREAKDOWN' then 'Breakdown' when s.job_type='MAINTENANCE' then 'Maintenance'
              when s.job_type='SUPPLY_INSTALLATION' then 'Supply and installation' else 'Operational job' end)||' · '||s.customer_name
            else 'Busy' end activity
        from public.schedule_entries s join public.schedule_assignments a on a.entry_id=s.id
        join public.staff_users u on u.id=a.employee_id
        left join public.entities e on e.id=s.entity_id and e.archived_at is null
        left join public.xero_entity_connections c on c.entity_id=e.id
        where s.id<>? and s.status<>'CANCELLED' and s.starts_at<? and s.ends_at>? and a.employee_id in (
        """+marks(employees.size())+") order by s.id,a.employee_id",(r,n)->new ScheduleConflict(r.getObject("id",UUID.class),r.getObject("employee_id",UUID.class),
        r.getString("display_name"),r.getString("activity"),instant(r,"starts_at"),instant(r,"ends_at"),r.getInt("version")),args.toArray());
  }
  public Optional<ScheduleChoice> job(UUID entity, UUID job) {
    return jdbc.query("""
        select j.* from public.vwork_jobs j
        where j.entity_id=? and j.id=? and not j.vwork_deleted and j.vwork_status not in ('COMPLETED','CANCELED')
        limit 1 for share of j
        """,(r,n)->new ScheduleChoice(r.getObject("id",UUID.class),entity,r.getString("vwork_job_id"),
        Objects.requireNonNullElse(r.getString("customer_name"),"Customer not recorded"),Objects.requireNonNullElse(r.getString("description"),"Description not recorded"),null),entity,job).stream().findFirst();
  }
  public boolean existingJob(UUID entity,UUID job) {
    return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.vwork_jobs where entity_id=? and id=?)",Boolean.class,entity,job));
  }
  public boolean validQuote(UUID entity, UUID quote) {
    return !jdbc.queryForList("""
        select w.id from public.work_items w join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
        where w.entity_id=? and w.id=? and w.xero_quote_status<>'DELETED' and w.dashboard_removed_at is null
          and w.dashboard_archived_at is null for share of w,c
        """,entity,quote).isEmpty();
  }
  public ScheduleChoices choices(UUID entity,String type,String search,int page) {
    String like="%"+search.toLowerCase(Locale.ROOT).replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
    boolean quote=type.equals("QUOTES");
    String sql=quote ? """
        select w.id,w.entity_id,w.quote_number label,w.customer_name,coalesce(w.notes,'') description,'' scheduling_status
        from public.work_items w join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
        where (cast(? as uuid) is null or w.entity_id=?) and w.xero_quote_status<>'DELETED'
          and w.dashboard_removed_at is null and w.dashboard_archived_at is null
          and (lower(w.quote_number) like ? or lower(coalesce(w.customer_name,'')) like ?)
        order by w.quote_number,w.id limit 51 offset ?
        """ : """
        select j.id,j.entity_id,coalesce(nullif(btrim(j.reference),''),j.vwork_job_id) label,j.customer_name,coalesce(nullif(j.description,''),sr.issue_description,'') description,
          coalesce(j.work_site,nullif(sr.site_address,'')) site_address,coalesce(nullif(sr.contact_details,''),j.work_contact) contact_details,
          case when exists(select 1 from public.schedule_entries s where s.job_id=j.id and s.status<>'CANCELLED') then 'Scheduled' else 'Unscheduled' end scheduling_status
        from public.vwork_jobs j join public.entities e on e.id=j.entity_id and e.archived_at is null
        left join public.service_requests sr on sr.entity_id=j.entity_id and sr.id=j.service_request_id and sr.deleted_at is null
        join public.xero_entity_connections c on c.entity_id=j.entity_id
        where (cast(? as uuid) is null or j.entity_id=?) and not j.vwork_deleted and j.vwork_status not in ('COMPLETED','CANCELED')
        and (lower(j.vwork_job_id) like ? or lower(coalesce(j.reference,'')) like ? or lower(coalesce(j.customer_name,'')) like ?)
        order by label,j.id limit 51 offset ?
        """;
    if(type.equals("UNSCHEDULED"))sql=sql.replace("and (lower(j.vwork_job_id)","and not exists(select 1 from public.schedule_entries s where s.job_id=j.id and s.status<>'CANCELLED') and (lower(j.vwork_job_id)");
    var rows=jdbc.query(sql,(r,n)->new ScheduleChoice(r.getObject("id",UUID.class),r.getObject("entity_id",UUID.class),r.getString("label"),r.getString("customer_name"),r.getString("description"),r.getString("scheduling_status"),quote?null:r.getString("site_address"),quote?null:r.getString("contact_details")),quote?new Object[]{entity,entity,like,like,(page-1)*50}:new Object[]{entity,entity,like,like,like,(page-1)*50});
    return new ScheduleChoices(rows.subList(0,Math.min(50,rows.size())),page,rows.size()>50);
  }
  public void insert(UUID id, ScheduleDraft d, UUID actor, String fingerprint) {
    UUID contactTenant=d.xeroContactId()==null?null:contactTenant(d.entityId(),d.xeroContactId());
    jdbc.update("""
        insert into public.schedule_entries(id,entity_id,kind,job_id,customer_name,contact_details,site_address,description,notes,starts_at,ends_at,responsible_id,sync_status,sync_error,created_by,request_hash,xero_contact_id,contact_tenant_id,service_request_id,job_type,job_operation_id)
        values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,coalesce(cast(? as uuid),(select j.service_request_id from public.vwork_jobs j where j.id=cast(? as uuid) and j.entity_id=?)),?,?)
        """,id,d.entityId(),d.kind(),d.jobId(),d.customerName(),d.contactDetails(),d.siteAddress(),d.description(),d.notes(),Timestamp.from(d.startsAt()),Timestamp.from(d.endsAt()),d.responsibleId(),
        d.kind().equals("OPERATIONAL")?"PENDING":null,null,actor,fingerprint,d.xeroContactId(),contactTenant,d.serviceRequestId(),d.jobId(),d.entityId(),d.jobType(),d.bookingId());
    assignments(id,d.employeeIds());
  }
  /** FR-01: what a booking takes from its service request. contactCurrent: the contact belongs to the entity's current Xero organisation. */
  public record BookingRequest(String customerName,String contactDetails,String siteAddress,String issue,String phone,boolean contactCurrent) {
    @Override public String toString() { return "BookingRequest[redacted]"; }
  }
  /** FR-01: the booking shared by every day of one breakdown or maintenance job. */
  public record Booking(UUID id,UUID requestId,String jobType,String status,UUID jobId) {}
  private static final RowMapper<Booking> BOOKING=(r,n)->new Booking(r.getObject("id",UUID.class),r.getObject("request_id",UUID.class),r.getString("job_type"),r.getString("status"),r.getObject("job_id",UUID.class));
  public Optional<BookingRequest> bookingRequest(UUID entity,UUID request) {
    return jdbc.query("""
        select r.customer_name,r.contact_details,r.site_address,r.issue_description,coalesce(nullif(btrim(r.contact_phone),''),nullif(btrim(r.contact_mobile),'')) phone,
          exists(select 1 from public.xero_entity_connections c where c.entity_id=r.entity_id and c.tenant_id=r.contact_tenant_id) and r.xero_contact_id is not null contact_current
        from public.service_requests r where r.entity_id=? and r.id=? and r.deleted_at is null for share of r
        """,(r,n)->new BookingRequest(r.getString("customer_name"),r.getString("contact_details"),r.getString("site_address"),r.getString("issue_description"),r.getString("phone"),r.getBoolean("contact_current")),entity,request).stream().findFirst();
  }
  public Optional<Booking> booking(UUID entity,UUID id) {
    return jdbc.query("select * from public.schedule_job_operations where entity_id=? and id=? for update",BOOKING,entity,id).stream().findFirst();
  }
  public Optional<Booking> bookingForJob(UUID entity,UUID job) {
    return jdbc.query("select * from public.schedule_job_operations where entity_id=? and job_id=?",BOOKING,entity,job).stream().findFirst();
  }
  /**
   * The vWork job's name: the request number, then -2, -3 when it is taken. It is unique across entities because they share one
   * vWork account and number their requests separately. The caller holds the schedule lock; a unique index backs this up.
   */
  public void createBooking(UUID id,UUID entity,UUID request,String jobType,UUID actor) {
    jdbc.update("""
        insert into public.schedule_job_operations(id,entity_id,request_id,job_type,reference,created_by)
        select ?,r.entity_id,r.id,?,(
            select free.name from (select n,r.reference||case when n=1 then '' else '-'||n end name from generate_series(1,999) n) free
            where not exists(select 1 from public.schedule_job_operations o where o.reference=free.name)
              and not exists(select 1 from public.vwork_jobs j where lower(btrim(j.reference))=lower(free.name))
            order by free.n limit 1),?
        from public.service_requests r where r.entity_id=? and r.id=?
        """,id,jobType,actor,entity,request);
  }
  public void changeBookingType(UUID entity,UUID booking,String jobType) {
    jdbc.update("update public.schedule_job_operations set job_type=?,updated_at=now() where entity_id=? and id=?",jobType,entity,booking);
    jdbc.update("update public.schedule_entries set job_type=?,updated_at=now() where entity_id=? and job_operation_id=?",jobType,entity,booking);
  }
  /** BUG-02: one invoice operation for a chargeable visit resolved on site, written in the completion transaction. */
  public void queueVisitInvoice(UUID entry,UUID entity) {
    jdbc.update("""
        insert into public.schedule_visit_invoice_operations(entry_id,entity_id,request_id,operation_id,reference)
        select s.id,s.entity_id,s.service_request_id,?,coalesce(r.reference||'-V','VISIT-')||left(cast(s.id as text),8)
        from public.schedule_entries s left join public.service_requests r on r.id=s.service_request_id and r.entity_id=s.entity_id
        where s.id=? and s.entity_id=? on conflict(entry_id) do nothing
        """,UUID.randomUUID(),entry,entity);
  }
  public boolean sameCreate(UUID id,UUID actor,String fingerprint) {
    return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.schedule_entries where id=? and created_by=? and request_hash=?)",Boolean.class,id,actor,fingerprint));
  }
  public void update(UUID id, ScheduleDraft d, int version) {
    UUID contactTenant=d.xeroContactId()==null?null:contactTenant(d.entityId(),d.xeroContactId());
    jdbc.update("""
        update public.schedule_entries set customer_name=?,contact_details=?,site_address=?,description=?,notes=?,starts_at=?,ends_at=?,responsible_id=?,xero_contact_id=?,contact_tenant_id=?,version=version+1,updated_at=now()
        where id=? and version=?
        """,d.customerName(),d.contactDetails(),d.siteAddress(),d.description(),d.notes(),Timestamp.from(d.startsAt()),Timestamp.from(d.endsAt()),d.responsibleId(),d.xeroContactId(),contactTenant,id,version);
    jdbc.update("delete from public.schedule_assignments where entry_id=?",id);
    assignments(id,d.employeeIds());
    jdbc.update("update public.schedule_preparation_tasks set employee_id=? where entry_id=? and status='OUTSTANDING' and not exists (select 1 from public.schedule_draft_quote_operations where entry_id=? and status in ('QUEUED','PENDING','CONFIRMED','UNKNOWN'))",d.responsibleId(),id,id);
  }
  private void assignments(UUID id,List<UUID> employees) {
    jdbc.batchUpdate("insert into public.schedule_assignments(entry_id,employee_id) values (?,?)",employees.stream().map(e->new Object[]{id,e}).toList());
  }
  public UUID contactTenant(UUID entity,UUID contact){
    return jdbc.query("""
        select cache.tenant_id from public.schedule_xero_contacts cache join public.xero_entity_connections c on c.entity_id=cache.entity_id and c.tenant_id=cache.tenant_id
        where cache.entity_id=? and cache.contact_id=? for share of cache,c
        """,(r,n)->r.getObject("tenant_id",UUID.class),entity,contact).stream().findFirst().orElseThrow(()->new com.airconcepts.dashboard.web.ApiFailure(org.springframework.http.HttpStatus.CONFLICT,"SCHEDULE_CONTACT_CHANGED","Search for the contact in this entity again; its Xero connection or reference changed."));
  }
  /** The visit result, written just before the status change that bumps the version. */
  public void assessment(UUID id,String outcome,String findings,boolean chargeable) { assessment(id,outcome,findings,chargeable,null); }
  public void assessment(UUID id,String outcome,String findings,boolean chargeable,String vworkTemplateRef) {
    jdbc.update("update public.schedule_entries set outcome=?,findings=?,chargeable=?,vwork_template_ref=? where id=?",outcome,findings,chargeable,vworkTemplateRef,id);
  }
  public List<com.airconcepts.dashboard.vwork.VworkTemplatesRepository.Template> templates(UUID entity) {
    return jdbc.query("select template_ref,is_default from public.vwork_entity_templates where entity_id=? order by template_ref",
        (r,n)->new com.airconcepts.dashboard.vwork.VworkTemplatesRepository.Template(r.getString("template_ref"),r.getBoolean("is_default")),entity);
  }
  public boolean isServiceManager(UUID entity,UUID actor) {
    return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.green_line_entity_settings g join public.staff_users u on u.id=g.service_manager_id and u.active where g.entity_id=? and g.service_manager_id=?)",Boolean.class,entity,actor));
  }
  public List<UUID> serviceManagerEntities(UUID actor) {
    return jdbc.queryForList("select g.entity_id from public.green_line_entity_settings g join public.staff_users u on u.id=g.service_manager_id and u.active where g.service_manager_id=?",UUID.class,actor);
  }
  public ScheduleEntry workflow(UUID id,String status,UUID quote,int version) {
    jdbc.update("update public.schedule_entries set status=?,quote_item_id=?,version=version+1,updated_at=now() where id=? and version=?",status,quote,id,version);
    return find(id).orElseThrow();
  }
  public void createTask(UUID id,UUID owner) {
    jdbc.update("insert into public.schedule_preparation_tasks(entry_id,employee_id,status) values (?,?,'OUTSTANDING') on conflict(entry_id) do nothing",id,owner);
  }
  public void assignFinanceTask(UUID id, UUID entity) {
    jdbc.update("""
        update public.schedule_preparation_tasks set employee_id=coalesce(
          (select g.default_owner_id from public.green_line_entity_settings g join public.staff_users u on u.id=g.default_owner_id
            where g.entity_id=? and u.active and u.role='FINANCIAL_ADMIN'),
          (select min(id::text)::uuid from public.staff_users where active and role='FINANCIAL_ADMIN' having count(*)=1),
          employee_id) where entry_id=? and status='OUTSTANDING'
        """,entity,id);
  }
  public void queueDraftQuote(UUID entry,UUID entity,UUID request) {
    // QP decision 4: one quote per request. A later visit keeps its details but queues no second draft.
    jdbc.update("""
        insert into public.schedule_draft_quote_operations(entry_id,entity_id,request_id,operation_id,status)
        select ?,?,?,?,'QUEUED' where not exists(
          select 1 from public.work_items w where w.entity_id=? and w.service_request_id=?
            and coalesce(w.xero_quote_status,'') not in ('DELETED','DECLINED') and w.dashboard_removed_at is null)
          and not exists(select 1 from public.schedule_draft_quote_operations o where o.entity_id=? and o.request_id=?
            and o.status in ('QUEUED','PENDING','UNKNOWN','CONFIRMED'))
          and not exists(select 1 from public.service_request_quote_operations m where m.entity_id=? and m.request_id=?
            and m.status in ('PENDING','UNKNOWN','CONFIRMED'))
        on conflict(entry_id) do nothing
        """,entry,entity,request,UUID.randomUUID(),entity,request,entity,request,entity,request);
  }
  /** QP-02: written in the completion transaction, so the draft never runs without its lines. */
  public void createQuotePreparation(UUID entry,UUID entity,UUID request,List<QuoteLineDraft> lines,UUID actor) {
    jdbc.update("""
        insert into public.service_request_quote_preparations(entry_id,entity_id,request_id,lines,updated_by)
        values (?,?,?,cast(? as jsonb),?) on conflict(entry_id) do nothing
        """,entry,entity,request,QuotePreparationRepository.write(lines),actor);
  }
  public boolean draftQuoteInFlight(UUID entry) {
    return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.schedule_draft_quote_operations where entry_id=? and (status='PENDING' or (status='CONFIRMED' and (error_code is null or error_code in ('QUOTE_LINK_RETRY','QUOTE_LINK_BUDGET_PAUSED')))))",Boolean.class,entry));
  }
  public boolean confirmedDraftMatches(UUID entry,UUID item) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select not exists(select 1 from public.schedule_draft_quote_operations o where o.entry_id=? and o.status='CONFIRMED' and o.error_code is distinct from 'QUOTE_LINK_REVIEW_REQUIRED'
          and not exists(select 1 from public.work_items w where w.id=? and w.entity_id=o.entity_id and w.xero_tenant_id=o.tenant_id and w.xero_quote_id=o.external_id))
        """,Boolean.class,entry,item));
  }
  public boolean hasConfirmedDraft(UUID entry) {
    return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.schedule_draft_quote_operations where entry_id=? and status='CONFIRMED' and error_code is distinct from 'QUOTE_LINK_REVIEW_REQUIRED')",Boolean.class,entry));
  }
  public void markConfirmedDraftLinked(UUID entry,UUID item) {
    jdbc.update("""
        update public.schedule_draft_quote_operations o set status='LINKED',error_code=null,updated_at=now()
        where o.entry_id=? and o.status='CONFIRMED' and exists
          (select 1 from public.work_items w where w.id=? and w.entity_id=o.entity_id and w.xero_tenant_id=o.tenant_id and w.xero_quote_id=o.external_id)
        """,entry,item);
    jdbc.update("update public.schedule_draft_quote_operations set status='RESOLVED',error_code='MANUAL_REPLACEMENT',updated_at=now() where entry_id=? and status='CONFIRMED' and error_code='QUOTE_LINK_REVIEW_REQUIRED'",entry);
  }
  public void resolveConfirmedDraftCancellation(UUID entry) {
    jdbc.update("update public.schedule_draft_quote_operations set status='RESOLVED',error_code='MANUAL_CANCELLATION',updated_at=now() where entry_id=? and status='CONFIRMED' and error_code='QUOTE_LINK_REVIEW_REQUIRED'",entry);
  }
  public void cancelQueuedDraftQuote(UUID entry) {
    jdbc.update("update public.schedule_draft_quote_operations set status='FAILED',error_code='MANUAL_ACTION',updated_at=now() where entry_id=? and status='QUEUED'",entry);
  }
  public void closeTask(UUID id,String status) { jdbc.update("update public.schedule_preparation_tasks set status=?,closed_at=now() where entry_id=? and status='OUTSTANDING'",status,id); }
  public List<PreparationTask> tasks(UUID actor) {
    return jdbc.query("""
        select s.*,e.display_name entity_name,o.status draft_quote_status,o.error_code draft_quote_error,
          r.reference request_reference,w.quote_number draft_quote_number
        from public.schedule_preparation_tasks t join public.schedule_entries s on s.id=t.entry_id
        join public.entities e on e.id=s.entity_id and e.archived_at is null
        join public.xero_entity_connections c on c.entity_id=s.entity_id
        left join public.schedule_draft_quote_operations o on o.entry_id=s.id
        left join public.service_requests r on r.id=s.service_request_id and r.entity_id=s.entity_id
        left join public.work_items w on w.entity_id=o.entity_id and w.xero_tenant_id=o.tenant_id and w.xero_quote_id=o.external_id
        where t.employee_id=? and t.status='OUTSTANDING' order by t.created_at,t.entry_id limit 501
        """,(r,n)->new PreparationTask(r.getObject("id",UUID.class),r.getObject("entity_id",UUID.class),r.getString("entity_name"),r.getString("customer_name"),r.getString("description"),instant(r,"starts_at"),r.getString("draft_quote_status"),r.getString("draft_quote_error"),r.getString("request_reference"),r.getString("draft_quote_number"),r.getObject("service_request_id",UUID.class)),actor);
  }
  /** Open commitments (visits and work periods) the person is assigned to or responsible for, oldest first. Done or cancelled ones drop out. */
  public List<ScheduleEntry> assigned(UUID actor) {
    return jdbc.query(SELECT+"""
        join public.xero_entity_connections c on c.entity_id=s.entity_id
        where e.archived_at is null and s.status='SCHEDULED' and (s.kind<>'OPERATIONAL' or j.vwork_deleted or j.vwork_status<>'COMPLETED')
          and (s.responsible_id=? or exists(select 1 from public.schedule_assignments mine where mine.entry_id=s.id and mine.employee_id=?))
        order by s.starts_at,s.id limit 501
        """,ROW,actor,actor);
  }
  /** DEF-006: the job's earliest active work period, the one whose time is sent to vWork. */
  public record PushTarget(UUID entryId, UUID entityId, String vworkJobId, boolean jobClosed, Instant startsAt, Instant endsAt,
      int employeeCount, String workerId, int version) {}
  public Optional<PushTarget> pushTarget(UUID job) {
    return jdbc.query("""
        select s.id,s.entity_id,s.starts_at,s.ends_at,s.version,j.vwork_job_id,
          (select count(*) from public.schedule_assignments a where a.entry_id=s.id) employee_count,
          (select min(m.worker_id) from public.schedule_assignments a
            join public.vwork_employee_mappings m on m.entity_id=s.entity_id and m.employee_id=a.employee_id
            join public.staff_users u on u.id=a.employee_id and u.active and u.role<>'ADMIN'
            where a.entry_id=s.id) mapped_worker,
          (j.vwork_deleted or j.vwork_status in ('COMPLETED','CANCELED')) closed
        from public.schedule_entries s join public.vwork_jobs j on j.id=s.job_id and j.entity_id=s.entity_id
        where s.job_id=? and s.kind='OPERATIONAL' and s.status<>'CANCELLED' order by s.starts_at,s.id limit 1
        """,(r,n)->new PushTarget(r.getObject("id",UUID.class),r.getObject("entity_id",UUID.class),r.getString("vwork_job_id"),
        r.getBoolean("closed"),instant(r,"starts_at"),instant(r,"ends_at"),r.getInt("employee_count"),r.getString("mapped_worker"),r.getInt("version")),job).stream().findFirst();
  }
  public Optional<UUID> jobOf(UUID entry) {
    return jdbc.query("select job_id from public.schedule_entries where id=? and kind='OPERATIONAL' and job_id is not null",(r,n)->r.getObject("job_id",UUID.class),entry).stream().findFirst();
  }
  /**
   * DEF-006: records the push result without bumping the version, so an open form stays current. The first period's result is
   * kept only if its time is still the one sent; later periods are marked as not sent.
   */
  public void syncResult(UUID job,PushTarget sent,String status,String error) {
    jdbc.update("""
        update public.schedule_entries set
          sync_status=case when id=? then ? else 'FAILED' end,
          sync_error=case when id=? then ? else 'VWORK_LATER_PERIOD_NOT_SENT' end,
          last_synced_at=case when id=? and ?='SYNCED' then now() else last_synced_at end,updated_at=now()
        where job_id=? and kind='OPERATIONAL' and status<>'CANCELLED' and (id<>? or (starts_at=? and ends_at=? and version=?))
        """,sent.entryId(),status,sent.entryId(),error,sent.entryId(),status,job,sent.entryId(),Timestamp.from(sent.startsAt()),Timestamp.from(sent.endsAt()),sent.version());
  }
  public void event(UUID id,UUID actor,String type,ScheduleEntry before,ScheduleEntry after,String ack) {
    jdbc.update("insert into public.schedule_events(entry_id,actor_id,event_type,before_value,after_value,acknowledged_conflicts) values (?,?,?,cast(? as jsonb),cast(? as jsonb),?)",id,actor,type,json.writeValueAsString(before==null?Map.of():before),json.writeValueAsString(after),ack);
  }
  private static String marks(int n) { return String.join(",",Collections.nCopies(n,"?")); }
}
