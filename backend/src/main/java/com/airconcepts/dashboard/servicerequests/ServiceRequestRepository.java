package com.airconcepts.dashboard.servicerequests;

import com.airconcepts.dashboard.scheduling.ScheduleRepository;
import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** JDBC persistence, called inside the service transaction. All SQL values are bound; entity scope is explicit. */
@Repository
public class ServiceRequestRepository {
  public record Row(UUID id, UUID entityId, String entityName, String reference, String customerName, String contactDetails,
      String siteAddress, String issueDescription, String notes, String source, String equipmentNote, LocalDate preferredDate,
      UUID xeroContactId, UUID contactTenantId, String contactName, String shortCode, ServiceRequestPerson owner,
      ServiceRequestPerson actionOwner, String status, String nextAction, Set<String> attention, int otherQuotes,
      int otherJobs, Instant statusEnteredAt, LocalDate overdueAfter, String closeReason, String closingNote,
      Instant closedAt, Instant createdAt, int version, ServiceRequestContactFields contactFields) {
    public boolean closed() { return "CLOSED".equals(status); }
  }

  /** What derivation needs to know about one open request. */
  public record State(UUID id, UUID entityId, UUID ownerId, String status, String nextAction, UUID actionOwnerId,
      Set<String> attention, int otherQuotes, int otherJobs, Instant statusEnteredAt, LocalDate overdueAfter,
      boolean autoCloseDisabled, UUID assigneeOverrideId, String assigneeOverrideStep) {
    public State(UUID id, UUID entityId, UUID ownerId, String status, String nextAction, UUID actionOwnerId,
        Set<String> attention, int otherQuotes, int otherJobs, Instant statusEnteredAt, LocalDate overdueAfter,
        boolean autoCloseDisabled) {
      this(id, entityId, ownerId, status, nextAction, actionOwnerId, attention, otherQuotes, otherJobs, statusEnteredAt,
          overdueAfter, autoCloseDisabled, null, null);
    }
  }

  public record Team(UUID serviceManagerId, UUID financialAdminId, int overdueWorkingDays) {}

  /** A linkable record. quoteItemId, jobId and vworkJobId let a link carry its related records with it. */
  public record Linkable(ServiceRequestRecordType type, UUID id, UUID entityId, UUID requestId, UUID quoteItemId, UUID jobId,
      String vworkJobId, boolean usable) {}

  public record Counts(int open, int needsMe, int unassigned, int overdue) {}

  /** A request's entity and version, whether or not it has been deleted. */
  public record Lifecycle(UUID entityId, String reference, int version, boolean deleted) {}

  /** Records that stop a request being deleted. */
  public record Usage(int appointments, int quotes, int jobs, int invoices, boolean draftQuotePending, boolean contactPending) {}

  public record Quote(UUID id, String quoteNumber, String xeroStatus, String stage, LocalDate expiry, LocalDate followUp,
      ServiceRequestPerson owner, String total, String currency, UUID xeroQuoteId, boolean removed, boolean archived, String vworkJobIssue,
      String description) {
    public Quote(UUID id, String quoteNumber, String xeroStatus, String stage, LocalDate expiry, LocalDate followUp,
        ServiceRequestPerson owner, String total, String currency, UUID xeroQuoteId, boolean removed, boolean archived, String vworkJobIssue) {
      this(id, quoteNumber, xeroStatus, stage, expiry, followUp, owner, total, currency, xeroQuoteId, removed, archived, vworkJobIssue, null);
    }
    public Quote(UUID id, String quoteNumber, String xeroStatus, String stage, LocalDate expiry, LocalDate followUp,
        ServiceRequestPerson owner, String total, String currency, UUID xeroQuoteId, boolean removed, boolean archived) {
      this(id, quoteNumber, xeroStatus, stage, expiry, followUp, owner, total, currency, xeroQuoteId, removed, archived, null);
    }
    public Quote(UUID id, String quoteNumber, String xeroStatus, String stage, LocalDate expiry, LocalDate followUp,
        ServiceRequestPerson owner, String total, String currency, UUID xeroQuoteId) {
      this(id, quoteNumber, xeroStatus, stage, expiry, followUp, owner, total, currency, xeroQuoteId, false, false);
    }
  }

  private final JdbcTemplate jdbc;
  private final JsonMapper json = JsonMapper.builder().build();

  public ServiceRequestRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  private static final String SELECT = """
      select r.*,e.display_name entity_name,
        o.display_name owner_name,o.active owner_active,
        a.display_name action_owner_name,a.active action_owner_active,
        contact.name xero_contact_name,
        case when c.tenant_id=r.contact_tenant_id then c.xero_short_code end short_code
      from public.service_requests r
      join public.entities e on e.id=r.entity_id
      left join public.staff_users o on o.id=r.owner_id
      left join public.staff_users a on a.id=r.action_owner_id
      left join public.schedule_xero_contacts contact on contact.entity_id=r.entity_id
        and contact.tenant_id=r.contact_tenant_id and contact.contact_id=r.xero_contact_id
      left join public.xero_entity_connections c on c.entity_id=r.entity_id
      """;

  private static final RowMapper<Row> ROW = (r, n) -> new Row(uuid(r, "id"), uuid(r, "entity_id"), r.getString("entity_name"),
      r.getString("reference"), r.getString("customer_name"), r.getString("contact_details"), r.getString("site_address"),
      r.getString("issue_description"), r.getString("notes"), r.getString("source"), r.getString("equipment_note"),
      date(r, "preferred_date"), uuid(r, "xero_contact_id"), uuid(r, "contact_tenant_id"), r.getString("xero_contact_name"),
      r.getString("short_code"), person(r, "owner_id", "owner_name", "owner_active"),
      person(r, "action_owner_id", "action_owner_name", "action_owner_active"), r.getString("status"),
      r.getString("next_action"), codes(r, "attention_codes"), r.getInt("other_quotes"), r.getInt("other_jobs"),
      instant(r, "status_entered_at"), date(r, "overdue_after"), r.getString("close_reason"), r.getString("closing_note"),
      instant(r, "closed_at"), instant(r, "created_at"), r.getInt("version"),
      new ServiceRequestContactFields(r.getString("contact_name"), r.getString("contact_email"), r.getString("contact_phone"),
          r.getString("contact_mobile")));

  /** Empty for a deleted request, so it behaves like a missing one everywhere. */
  public Optional<Row> find(UUID id) {
    return jdbc.query(SELECT + " where r.id=? and r.deleted_at is null", ROW, id).stream().findFirst();
  }

  // ---- deletion

  public Optional<Lifecycle> lifecycle(UUID id) {
    return jdbc.query("select entity_id,reference,version,deleted_at from public.service_requests where id=?",
        (r, n) -> new Lifecycle(uuid(r, "entity_id"), r.getString("reference"), r.getInt("version"),
            r.getTimestamp("deleted_at") != null), id).stream().findFirst();
  }

  /** Cancelled appointments hold no work, so they do not count. Invoices are held on the linked jobs. */
  public Usage usage(UUID entity, UUID request) {
    return jdbc.queryForObject("""
        with t as (select cast(? as uuid) entity_id,cast(? as uuid) request_id)
        select
          (select count(*) from public.schedule_entries s where s.entity_id=t.entity_id and s.service_request_id=t.request_id
            and s.status<>'CANCELLED') appointments,
          (select count(*) from public.work_items w where w.entity_id=t.entity_id and w.service_request_id=t.request_id) quotes,
          (select count(*) from public.vwork_jobs j where j.entity_id=t.entity_id and j.service_request_id=t.request_id) jobs,
          (select count(*) from public.vwork_jobs j where j.entity_id=t.entity_id and j.service_request_id=t.request_id
            and (j.xero_invoice_id is not null or j.invoice_number is not null)) invoices,
          exists(select 1 from public.schedule_draft_quote_operations o where o.entity_id=t.entity_id
            and o.request_id=t.request_id and o.status in ('QUEUED','PENDING','CONFIRMED','UNKNOWN'))
          or exists(select 1 from public.service_request_quote_operations m where m.entity_id=t.entity_id
            and m.request_id=t.request_id and m.status in ('PENDING','CONFIRMED','UNKNOWN')) draft_quote,
          exists(select 1 from public.service_request_operations p where p.entity_id=t.entity_id
            and p.request_id=t.request_id and p.status in ('PENDING','UNKNOWN')) contact
        from t
        """, (r, n) -> new Usage(r.getInt("appointments"), r.getInt("quotes"), r.getInt("jobs"), r.getInt("invoices"),
        r.getBoolean("draft_quote"), r.getBoolean("contact")), entity, request);
  }

  public int softDelete(UUID id, UUID actor, Instant at, int version) {
    return jdbc.update("""
        update public.service_requests set deleted_at=?,deleted_by=?,version=version+1,updated_at=now()
        where id=? and version=? and deleted_at is null
        """, Timestamp.from(at), actor, id, version);
  }

  // ---- lists

  public List<Row> list(List<UUID> entities, ServiceRequestFilter filter, ServiceRequestStatus status, String search,
      UUID actor, LocalDate today, ServiceRequestSort sort, ServiceRequestSortDirection direction, int limit,
      int offset) {
    var args = new ArrayList<Object>(entities);
    var where = new StringBuilder(" where r.deleted_at is null and r.entity_id in (" + marks(entities.size()) + ")");
    switch (filter) {
      case OPEN -> where.append(" and r.status<>'CLOSED'");
      case NEEDS_ME -> { where.append(" and r.status<>'CLOSED' and r.action_owner_id=?"); args.add(actor); }
      case UNASSIGNED -> where.append(" and r.status<>'CLOSED' and 'UNASSIGNED'=any(r.attention_codes)");
      case OVERDUE -> { where.append(" and r.status<>'CLOSED' and r.overdue_after<?"); args.add(Date.valueOf(today)); }
      case CLOSED -> where.append(" and r.status='CLOSED'");
      case ALL -> { }
      case UNSCHEDULED -> where.append("""
          and r.status<>'CLOSED'
          and not exists (select 1 from public.schedule_entries s
            where s.entity_id=r.entity_id and s.service_request_id=r.id and s.status<>'CANCELLED')
          and not exists (select 1 from public.work_items w
            where w.entity_id=r.entity_id and w.service_request_id=r.id)
          and not exists (select 1 from public.vwork_jobs j
            where j.entity_id=r.entity_id and j.service_request_id=r.id)
          """);
    }
    if (status != null) { where.append(" and r.status=?"); args.add(status.name()); }
    if (!search.isEmpty()) {
      where.append(" and (lower(r.customer_name) like ? or lower(r.reference) like ? or lower(r.site_address) like ?)");
      var like = like(search);
      args.add(like); args.add(like); args.add(like);
    }
    args.add(limit); args.add(offset);
    return jdbc.query(SELECT + where + " order by " + order(sort, direction) + ",r.id limit ? offset ?", ROW,
        args.toArray());
  }

  /** Built only from enum values. Open requests stay ahead of closed ones when ordered by waiting time. */
  private static String order(ServiceRequestSort sort, ServiceRequestSortDirection direction) {
    boolean descending = direction == ServiceRequestSortDirection.DESC;
    String way = descending ? " desc" : " asc";
    return switch (sort) {
      // The longest wait is the earliest entry time, so the timestamp runs the opposite way.
      case WAITING -> "(r.status='CLOSED'),r.status_entered_at" + (descending ? " asc" : " desc");
      case CUSTOMER -> "lower(r.customer_name)" + way;
      // By length first, so SR-10000 follows SR-9999.
      case REFERENCE -> "length(r.reference)" + way + ",r.reference" + way;
    };
  }

  public Counts counts(List<UUID> entities, UUID actor, LocalDate today) {
    var args = new ArrayList<Object>();
    args.add(actor); args.add(Date.valueOf(today)); args.addAll(entities);
    return jdbc.queryForObject("""
        select count(*) open_count,count(*) filter (where action_owner_id=?) needs_me,
          count(*) filter (where 'UNASSIGNED'=any(attention_codes)) unassigned,
          count(*) filter (where overdue_after<?) overdue
        from public.service_requests where deleted_at is null and status<>'CLOSED' and entity_id in (
        """ + marks(entities.size()) + ")",
        (r, n) -> new Counts(r.getInt("open_count"), r.getInt("needs_me"), r.getInt("unassigned"), r.getInt("overdue")),
        args.toArray());
  }

  /** The actor's own actions, plus unassigned and to-be-arranged requests in the entities they coordinate. */
  public List<Row> myWork(List<UUID> entities, List<UUID> coordinated, UUID actor, int limit) {
    var args = new ArrayList<Object>(entities);
    args.add(actor);
    String coordinating = "";
    if (!coordinated.isEmpty()) {
      coordinating = " or (r.entity_id in (" + marks(coordinated.size()) + ") and (r.action_owner_id is null"
          + " or 'UNASSIGNED'=any(r.attention_codes) or r.next_action in ('ARRANGE_ASSESSMENT','BOOK_VISIT')))";
      args.addAll(coordinated);
    }
    args.add(limit);
    return jdbc.query(SELECT + " where r.deleted_at is null and r.status<>'CLOSED' and r.entity_id in (" + marks(entities.size())
        + ") and (r.action_owner_id=?" + coordinating + ") order by r.status_entered_at,r.id limit ?", ROW, args.toArray());
  }

  /** Quotes and jobs on open requests, so My Work can show which request each row belongs to. */
  public List<ServiceRequestRecordLink> openRecordLinks(List<UUID> entities) {
    var args = new ArrayList<Object>(entities);
    args.addAll(entities);
    String in = marks(entities.size());
    return jdbc.query("""
        select w.id record_id,w.id::text external_id,'QUOTE' type,r.id request_id,r.reference,r.customer_name
        from public.work_items w join public.service_requests r on r.id=w.service_request_id and r.entity_id=w.entity_id
        where r.status<>'CLOSED' and r.entity_id in (""" + in + """
        )
        union all
        select j.id,j.vwork_job_id,'JOB',r.id,r.reference,r.customer_name
        from public.vwork_jobs j join public.service_requests r on r.id=j.service_request_id and r.entity_id=j.entity_id
        where r.status<>'CLOSED' and r.entity_id in (""" + in + ") limit 2000",
        (r, n) -> new ServiceRequestRecordLink(uuid(r, "record_id"), r.getString("external_id"),
            ServiceRequestRecordType.valueOf(r.getString("type")), uuid(r, "request_id"), r.getString("reference"),
            r.getString("customer_name"), false),
        args.toArray());
  }

  // ---- writes

  /** Serialises retries of one create, so a double submit cannot take two reference numbers. */
  public void lockCreate(UUID id) {
    jdbc.query("select pg_advisory_xact_lock(150018,hashtext(?))", r -> { }, id.toString());
  }

  /** The organisation a remembered contact belongs to, only while the entity is still connected to it. */
  public Optional<UUID> contactTenant(UUID entity, UUID contact) {
    return jdbc.query("""
        select s.tenant_id from public.schedule_xero_contacts s
        join public.xero_entity_connections c on c.entity_id=s.entity_id and c.tenant_id=s.tenant_id
        where s.entity_id=? and s.contact_id=?
        """, (r, n) -> uuid(r, "tenant_id"), entity, contact).stream().findFirst();
  }

  public String nextReference(UUID entity) {
    Integer number = jdbc.queryForObject("""
        insert into public.service_request_counters as c(entity_id,last_number) values (?,1)
        on conflict(entity_id) do update set last_number=c.last_number+1 returning last_number
        """, Integer.class, entity);
    return "SR-" + String.format("%04d", number);
  }

  public void insert(UUID id, ServiceRequestDraft d, String reference, UUID owner, UUID contactTenant, UUID actor, String hash) {
    jdbc.update("""
        insert into public.service_requests(id,entity_id,reference,customer_name,contact_details,site_address,issue_description,
          notes,source,equipment_note,preferred_date,xero_contact_id,contact_tenant_id,owner_id,action_owner_id,created_by,request_hash,
          contact_name,contact_email,contact_phone,contact_mobile)
        values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """, id, d.entityId(), reference, d.customerName(), d.contactDetails(), d.siteAddress(), d.issueDescription(), d.notes(),
        d.source().name(), d.equipmentNote(), sqlDate(d.preferredDate()), d.xeroContactId(), contactTenant, owner, owner, actor, hash,
        d.contactFields().name(), d.contactFields().email(), d.contactFields().phone(), d.contactFields().mobile());
  }

  public boolean sameCreate(UUID id, UUID actor, String hash) {
    return Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists(select 1 from public.service_requests where id=? and created_by=? and request_hash=?)",
        Boolean.class, id, actor, hash));
  }

  public int update(UUID id, ServiceRequestDraft d, UUID owner, UUID contactTenant, int version) {
    return jdbc.update("""
        update public.service_requests set customer_name=?,contact_details=?,site_address=?,issue_description=?,notes=?,source=?,
          equipment_note=?,preferred_date=?,xero_contact_id=?,contact_tenant_id=?,owner_id=?,contact_name=?,contact_email=?,
          contact_phone=?,contact_mobile=?,version=version+1,updated_at=now()
        where id=? and version=?
        """, d.customerName(), d.contactDetails(), d.siteAddress(), d.issueDescription(), d.notes(), d.source().name(),
        d.equipmentNote(), sqlDate(d.preferredDate()), d.xeroContactId(), contactTenant, owner,
        d.contactFields().name(), d.contactFields().email(), d.contactFields().phone(), d.contactFields().mobile(), id, version);
  }

  public int linkContact(UUID id, UUID contact, UUID tenant) {
    return jdbc.update("""
        update public.service_requests set xero_contact_id=?,contact_tenant_id=?,version=version+1,updated_at=now() where id=?
        """, contact, tenant, id);
  }

  public int bump(UUID id, int version) {
    return jdbc.update("update public.service_requests set version=version+1,updated_at=now() where id=? and version=?", id, version);
  }

  public void close(UUID id, ServiceRequestCloseReason reason, String note, Instant at) {
    jdbc.update("""
        update public.service_requests set status='CLOSED',close_reason=?,closing_note=?,closed_at=?,status_entered_at=?,
          next_action='NONE',action_owner_id=null,assignee_override_id=null,assignee_override_step=null,attention_codes='{}',other_quotes=0,other_jobs=0,overdue_after=null,
          version=version+1,updated_at=now()
        where id=? and status<>'CLOSED'
        """, reason.name(), note, Timestamp.from(at), Timestamp.from(at), id);
  }

  public int closeIfVersion(UUID id, ServiceRequestCloseReason reason, String note, Instant at, int version) {
    return jdbc.update("""
        update public.service_requests set status='CLOSED',close_reason=?,closing_note=?,closed_at=?,status_entered_at=?,
          next_action='NONE',action_owner_id=null,assignee_override_id=null,assignee_override_step=null,attention_codes='{}',other_quotes=0,other_jobs=0,overdue_after=null,
          version=version+1,updated_at=now()
        where id=? and status<>'CLOSED' and version=?
        """, reason.name(), note, Timestamp.from(at), Timestamp.from(at), id, version);
  }

  public void reopen(UUID id, Instant at) {
    jdbc.update("""
        update public.service_requests set status='NEW',close_reason=null,closing_note=null,closed_at=null,
          auto_close_disabled=true,status_entered_at=?,next_action='ARRANGE_ASSESSMENT',action_owner_id=owner_id,assignee_override_id=null,assignee_override_step=null,
          version=version+1,updated_at=now()
        where id=? and status='CLOSED'
        """, Timestamp.from(at), id);
  }

  /** Derived columns do not change the version, so a background refresh never invalidates someone's open form. */
  public void applyDerived(UUID id, String status, String action, UUID actionOwner, Set<String> attention, int otherQuotes,
      int otherJobs, Instant statusEnteredAt, LocalDate overdueAfter) {
    jdbc.update("""
        update public.service_requests set status=?,next_action=?,action_owner_id=?,attention_codes=string_to_array(?,','),
          other_quotes=?,other_jobs=?,status_entered_at=?,overdue_after=?,updated_at=now()
        where id=? and status<>'CLOSED'
        """, status, action, actionOwner, String.join(",", new TreeSet<>(attention)), otherQuotes, otherJobs,
        Timestamp.from(statusEnteredAt), sqlDate(overdueAfter), id);
  }

  /** Holds the assignee for the step the request is at; the recalculation drops it once the step moves on. */
  public int setAssignee(UUID id, UUID assignee, String step, int version) {
    return jdbc.update("""
        update public.service_requests set assignee_override_id=?,assignee_override_step=?,action_owner_id=?,
          version=version+1,updated_at=now()
        where id=? and version=? and status<>'CLOSED'
        """, assignee, step, assignee, id, version);
  }

  /** Derived, so like applyDerived it does not change the version. */
  public void clearAssignee(UUID id) {
    jdbc.update("update public.service_requests set assignee_override_id=null,assignee_override_step=null where id=?", id);
  }

  public void event(UUID entity, UUID request, UUID actor, String type, Map<String, ?> before, Map<String, ?> after) {
    jdbc.update("""
        insert into public.service_request_events(entity_id,request_id,actor_id,source,event_type,before_value,after_value)
        values (?,?,?,?,?,cast(? as jsonb),cast(? as jsonb))
        """, entity, request, actor, actor == null ? "SYSTEM" : "USER", type, json.writeValueAsString(before),
        json.writeValueAsString(after));
  }

  // ---- people and settings

  public Team team(UUID entity) {
    return jdbc.query("""
        select service_manager_id,default_owner_id,request_overdue_working_days
        from public.green_line_entity_settings where entity_id=?
        """, (r, n) -> new Team(uuid(r, "service_manager_id"), uuid(r, "default_owner_id"),
        r.getInt("request_overdue_working_days")), entity).stream().findFirst().orElse(new Team(null, null, 3));
  }

  public Set<UUID> activeStaff() {
    return new HashSet<>(jdbc.queryForList("select id from public.staff_users where active and role<>'ADMIN'", UUID.class));
  }

  public List<ServiceRequestPerson> staff() {
    return jdbc.query("select id,display_name,active from public.staff_users where active and role<>'ADMIN' order by lower(display_name),id",
        (r, n) -> new ServiceRequestPerson(uuid(r, "id"), r.getString("display_name"), r.getBoolean("active")));
  }

  public boolean isServiceManager(UUID entity, UUID actor) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from public.green_line_entity_settings g
          join public.staff_users u on u.id=g.service_manager_id and u.active
          where g.entity_id=? and g.service_manager_id=?)
        """, Boolean.class, entity, actor));
  }

  public List<UUID> serviceManagerEntities(UUID actor) {
    return jdbc.queryForList("select entity_id from public.green_line_entity_settings where service_manager_id=?", UUID.class, actor);
  }

  public String shortCode(UUID entity) {
    return jdbc.query("select xero_short_code from public.xero_entity_connections where entity_id=?",
        (r, n) -> Optional.ofNullable(r.getString(1)), entity).stream().findFirst().flatMap(v -> v).orElse(null);
  }

  /** False when the entity has no Xero connection to attach the short code to. */
  public boolean saveShortCode(UUID entity, String shortCode) {
    return jdbc.update("update public.xero_entity_connections set xero_short_code=? where entity_id=?", shortCode, entity) == 1;
  }

  public void saveOverdueDays(UUID entity, int days, UUID actor) {
    jdbc.update("""
        insert into public.green_line_entity_settings(entity_id,request_overdue_working_days,updated_by) values (?,?,?)
        on conflict(entity_id) do update set request_overdue_working_days=excluded.request_overdue_working_days,
          updated_by=excluded.updated_by,updated_at=now()
        """, entity, days, actor);
    jdbc.update("""
        insert into public.work_item_events(entity_id,actor_id,source,event_type,after)
        values (?,?,'USER','SERVICE_REQUEST_SETTINGS',jsonb_build_object('overdueWorkingDays',cast(? as integer)))
        """, entity, actor, days);
  }

  /** Days a new draft quote stays valid (DEF-096). */
  public int quoteExpiryDays(UUID entity) {
    var days = jdbc.queryForList("select request_quote_expiry_days from public.green_line_entity_settings where entity_id=?",
        Integer.class, entity);
    return days.isEmpty() ? 14 : days.getFirst();
  }

  public void saveQuoteExpiryDays(UUID entity, int days, UUID actor) {
    jdbc.update("""
        insert into public.green_line_entity_settings(entity_id,request_quote_expiry_days,updated_by) values (?,?,?)
        on conflict(entity_id) do update set request_quote_expiry_days=excluded.request_quote_expiry_days,
          updated_by=excluded.updated_by,updated_at=now()
        """, entity, days, actor);
  }

  public boolean quoteWritePending(UUID request) {
    return Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists(select 1 from public.service_request_quote_operations where request_id=? and status='PENDING')",
        Boolean.class, request));
  }

  // ---- derivation inputs

  /** Serialise appointment matching with the scheduling workflow. */
  public void lockScheduling() { jdbc.execute("select pg_advisory_xact_lock(150017)"); }

  /** A directly linked quote can satisfy one unambiguous assessment; never guess between visits. */
  public void matchOnlyAwaitingVisit(UUID entity, UUID request, UUID quote, UUID actor) {
    var visits = jdbc.queryForList("""
        select id from public.schedule_entries
        where entity_id=? and service_request_id=? and kind='QUOTING' and status='AWAITING_QUOTE'
        order by id for update
        """, UUID.class, entity, request);
    if (visits.size() != 1) return;
    UUID visit = visits.getFirst();
    // A synced unrelated quote may belong to this request, but must not settle a visit with a confirmed draft under review.
    if (actor==null && Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.schedule_draft_quote_operations where entry_id=? and status='CONFIRMED')",Boolean.class,visit))) return;
    if (Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.schedule_draft_quote_operations where entry_id=? and (status='PENDING' or (status='CONFIRMED' and (error_code is null or error_code in ('QUOTE_LINK_RETRY','QUOTE_LINK_BUDGET_PAUSED')))))",Boolean.class,visit)))
      throw new com.airconcepts.dashboard.web.ApiFailure(org.springframework.http.HttpStatus.CONFLICT,"DRAFT_QUOTE_IN_PROGRESS",
          "The draft quote is being created. Wait for the result before linking another quote.");
    if (!Boolean.TRUE.equals(jdbc.queryForObject("""
        select not exists(select 1 from public.schedule_draft_quote_operations o where o.entry_id=? and o.status='CONFIRMED' and (o.error_code is distinct from 'QUOTE_LINK_REVIEW_REQUIRED' or cast(? as uuid) is null)
          and not exists(select 1 from public.work_items w where w.id=? and w.entity_id=o.entity_id and w.xero_tenant_id=o.tenant_id and w.xero_quote_id=o.external_id))
        """,Boolean.class,visit,actor,quote)))
      throw new com.airconcepts.dashboard.web.ApiFailure(org.springframework.http.HttpStatus.CONFLICT,"DRAFT_QUOTE_MISMATCH",
          "Link the confirmed draft created for this appointment.");
    int changed = jdbc.update("""
        update public.schedule_entries set status='QUOTED',quote_item_id=?,version=version+1,updated_at=now()
        where id=? and status='AWAITING_QUOTE'
          and not exists (select 1 from public.schedule_entries where entity_id=? and quote_item_id=?)
        """, quote, visit, entity, quote);
    if (changed == 0) return;
    jdbc.update("update public.schedule_draft_quote_operations set status='FAILED',error_code='MANUAL_ACTION',updated_at=now() where entry_id=? and status='QUEUED'",visit);
    jdbc.update("""
        update public.schedule_draft_quote_operations o set status='LINKED',error_code=null,updated_at=now()
        where o.entry_id=? and o.status='CONFIRMED' and exists
          (select 1 from public.work_items w where w.id=? and w.entity_id=o.entity_id and w.xero_tenant_id=o.tenant_id and w.xero_quote_id=o.external_id)
        """,visit,quote);
    if (actor!=null) jdbc.update("update public.schedule_draft_quote_operations set status='RESOLVED',error_code='MANUAL_REPLACEMENT',updated_at=now() where entry_id=? and status='CONFIRMED' and error_code='QUOTE_LINK_REVIEW_REQUIRED'",visit);
    jdbc.update("update public.schedule_preparation_tasks set status='COMPLETED',closed_at=now() where entry_id=? and status='OUTSTANDING'", visit);
    jdbc.update("""
        insert into public.schedule_events(entry_id,actor_id,source,event_type,before_value,after_value)
        values (?,?,?,'QUOTE_LINKED',jsonb_build_object('status','AWAITING_QUOTE'),
          jsonb_build_object('status','QUOTED','quoteItemId',cast(? as text)))
        """, visit, actor, actor == null ? "SYSTEM" : "USER", quote);
  }

  /** QP-05: visits whose saved lines were put on the quote by hand. Only visits of this request still waiting change. */
  public void matchAwaitingVisits(UUID entity, UUID request, UUID quote, UUID actor, List<UUID> visits) {
    for (var visit : visits) {
      int changed = jdbc.update("""
          update public.schedule_entries set status='QUOTED',quote_item_id=?,version=version+1,updated_at=now()
          where id=? and entity_id=? and service_request_id=? and kind='QUOTING' and status='AWAITING_QUOTE'
          """, quote, visit, entity, request);
      if (changed == 0) continue;
      jdbc.update("update public.schedule_draft_quote_operations set status='RESOLVED',error_code='MANUAL_REPLACEMENT',updated_at=now() where entry_id=? and status='CONFIRMED' and error_code='QUOTE_LINK_REVIEW_REQUIRED'", visit);
      jdbc.update("update public.schedule_preparation_tasks set status='COMPLETED',closed_at=now() where entry_id=? and status='OUTSTANDING'", visit);
      jdbc.update("""
          insert into public.schedule_events(entry_id,actor_id,source,event_type,before_value,after_value)
          values (?,?,'USER','QUOTE_LINKED',jsonb_build_object('status','AWAITING_QUOTE'),
            jsonb_build_object('status','QUOTED','quoteItemId',cast(? as text)))
          """, visit, actor, quote);
    }
  }

  /** Removing a quote restores the preparation task of visits that referred to that quote. */
  public void detachQuoteFromVisits(UUID entity, UUID request, UUID quote) {
    var visits = jdbc.queryForList("""
        update public.schedule_entries set status='AWAITING_QUOTE',quote_item_id=null,version=version+1,updated_at=now()
        where entity_id=? and service_request_id=? and status='QUOTED' and quote_item_id=? returning id
        """, UUID.class, entity, request, quote);
    for (UUID visit : visits) jdbc.update("""
        update public.schedule_preparation_tasks set status='OUTSTANDING',closed_at=null
        where entry_id=? and status='COMPLETED'
        """, visit);
  }

  /** Carries a quote's request onto its vWork job, and a job's request onto its work periods (SR-FR-07). */
  public void inherit(List<UUID> entities) {
    String in = marks(entities.size());
    jdbc.update("""
        update public.vwork_jobs j set service_request_id=w.service_request_id from public.work_items w
        where w.entity_id=j.entity_id and w.vwork_job_id=j.vwork_job_id and w.service_request_id is not null
          and j.service_request_id is null and j.entity_id in (
        """ + in + ")", entities.toArray());
    jdbc.update("""
        update public.schedule_entries s set service_request_id=j.service_request_id from public.vwork_jobs j
        where j.id=s.job_id and j.entity_id=s.entity_id and j.service_request_id is not null
          and s.service_request_id is null and s.entity_id in (
        """ + in + ")", entities.toArray());
  }

  /** QUOTE_EXPIRED applies only to quotes on a request; other quotes behave as before (SR-FR-10). */
  public void markExpiredQuotes(List<UUID> entities, LocalDate today) {
    var args = new ArrayList<Object>(entities);
    args.add(Date.valueOf(today));
    String in = marks(entities.size());
    jdbc.update("""
        update public.work_items set attention_codes=array_append(attention_codes,'QUOTE_EXPIRED'),updated_at=now()
        where entity_id in (""" + in + """
        ) and service_request_id is not null and stage='QUOTED' and xero_quote_status='SENT'
          and quote_expiry_date<? and not ('QUOTE_EXPIRED'=any(attention_codes))
        """, args.toArray());
    jdbc.update("""
        update public.work_items set attention_codes=array_remove(attention_codes,'QUOTE_EXPIRED'),updated_at=now()
        where entity_id in (""" + in + """
        ) and 'QUOTE_EXPIRED'=any(attention_codes) and (service_request_id is null or stage<>'QUOTED'
          or xero_quote_status<>'SENT' or quote_expiry_date is null or quote_expiry_date>=?)
        """, args.toArray());
  }

  private static final RowMapper<State> STATE = (r, n) -> new State(uuid(r, "id"), uuid(r, "entity_id"), uuid(r, "owner_id"),
      r.getString("status"), r.getString("next_action"), uuid(r, "action_owner_id"), codes(r, "attention_codes"),
      r.getInt("other_quotes"), r.getInt("other_jobs"), instant(r, "status_entered_at"), date(r, "overdue_after"),
      r.getBoolean("auto_close_disabled"), uuid(r, "assignee_override_id"), r.getString("assignee_override_step"));

  public List<UUID> entitiesOf(List<UUID> requests) {
    return jdbc.queryForList("select distinct entity_id from public.service_requests where id in (" + marks(requests.size()) + ")",
        UUID.class, requests.toArray());
  }

  /** Open requests locked for recalculation. */
  public List<State> lockOpen(List<UUID> requests) {
    return jdbc.query("select * from public.service_requests where deleted_at is null and status<>'CLOSED' and id in (" + marks(requests.size())
        + ") order by id for update", STATE, requests.toArray());
  }

  /** As lockOpen for whole entities; rows another transaction is changing are left for it to recalculate. */
  public List<State> lockOpenIn(List<UUID> entities) {
    return jdbc.query("select * from public.service_requests where deleted_at is null and status<>'CLOSED' and entity_id in (" + marks(entities.size())
        + ") order by id for update skip locked", STATE, entities.toArray());
  }

  public Map<UUID, List<ServiceRequestDerivation.Visit>> visits(List<UUID> requests) {
    var result = new HashMap<UUID, List<ServiceRequestDerivation.Visit>>();
    jdbc.query("""
        select s.service_request_id,s.status,s.outcome,s.chargeable,s.responsible_id,s.starts_at,
          case when v.status in ('FAILED','UNKNOWN') then 'REVIEW' when v.status='CREATED' then coalesce(i.status,v.invoice_status) end visit_invoice
        from public.schedule_entries s
        left join public.schedule_visit_invoice_operations v on v.entry_id=s.id and v.entity_id=s.entity_id
        left join public.xero_sales_invoices i on i.entity_id=v.entity_id and i.tenant_id=v.tenant_id and i.invoice_id=v.invoice_id
        where s.kind='QUOTING' and s.service_request_id in (
        """ + marks(requests.size()) + ")", r -> {
      result.computeIfAbsent(uuid(r, "service_request_id"), k -> new ArrayList<>()).add(new ServiceRequestDerivation.Visit(
          r.getString("status"), r.getString("outcome"), r.getBoolean("chargeable"), uuid(r, "responsible_id"),
          instant(r, "starts_at"), r.getString("visit_invoice")));
    }, requests.toArray());
    return result;
  }

  public Map<UUID, List<ServiceRequestDerivation.QuoteBranch>> quoteBranches(List<UUID> requests) {
    var result = new HashMap<UUID, List<ServiceRequestDerivation.QuoteBranch>>();
    jdbc.query("""
        select w.service_request_id,w.xero_quote_status,w.stage,w.close_reason,w.owner_id,w.quote_expiry_date,
          w.vwork_job_id is not null has_job,
          exists(select 1 from public.schedule_entries s where s.entity_id=w.entity_id and s.service_request_id=w.service_request_id
            and s.quote_item_id=w.id and s.status='QUOTED') linked_visit,
          exists(select 1 from public.vwork_jobs j where j.entity_id=w.entity_id and j.vwork_job_id=w.vwork_job_id
            and j.service_request_id=w.service_request_id) job_known
        from public.work_items w where w.service_request_id in (
        """ + marks(requests.size()) + ")", r -> {
      result.computeIfAbsent(uuid(r, "service_request_id"), k -> new ArrayList<>()).add(new ServiceRequestDerivation.QuoteBranch(
          r.getString("xero_quote_status"), r.getString("stage"), r.getString("close_reason"), r.getBoolean("has_job"),
          r.getBoolean("job_known"), uuid(r, "owner_id"), date(r, "quote_expiry_date"), r.getBoolean("linked_visit")));
    }, requests.toArray());
    return result;
  }

  private static final String PENDING_BOOKING = """
      from public.schedule_job_operations o where o.status<>'SUCCEEDED'
        and exists(select 1 from public.schedule_entries s where s.job_operation_id=o.id and s.status<>'CANCELLED')
      """;

  /** Prefer the refreshed invoice copy; fall back to the job's cached status when no copy is available. */
  private static final String JOB_COLUMNS = """
      coalesce(i.status,j.invoice_status) paid_status,
      exists(select 1 from public.schedule_entries s where s.job_id=j.id and s.status<>'CANCELLED') scheduled
      """;
  private static final String JOB_FROM = """
      from public.vwork_jobs j left join public.xero_sales_invoices i on i.entity_id=j.entity_id
        and i.tenant_id=j.invoice_tenant_id and i.invoice_id=j.xero_invoice_id
      """;

  public Map<UUID, List<ServiceRequestDerivation.JobBranch>> jobBranches(List<UUID> requests) {
    var result = new HashMap<UUID, List<ServiceRequestDerivation.JobBranch>>();
    jdbc.query("select j.service_request_id,j.vwork_status,j.vwork_deleted,j.invoicing_status,j.owner_id,"
        + "(select a.employee_id from public.schedule_entries s join public.schedule_assignments a on a.entry_id=s.id"
        + " where s.job_id=j.id and s.status<>'CANCELLED' order by s.starts_at limit 1) worker_id,"
        + JOB_COLUMNS + JOB_FROM + " where j.service_request_id in (" + marks(requests.size()) + ")", r -> {
      result.computeIfAbsent(uuid(r, "service_request_id"), k -> new ArrayList<>()).add(new ServiceRequestDerivation.JobBranch(
          r.getString("vwork_status"), r.getBoolean("vwork_deleted"), r.getString("invoicing_status"),
          r.getString("paid_status"), uuid(r, "owner_id"), r.getBoolean("scheduled"), uuid(r, "worker_id")));
    }, requests.toArray());
    // FR-01: a booked breakdown or maintenance job that vWork does not have yet.
    jdbc.query("select distinct o.id,o.request_id " + PENDING_BOOKING + " and o.request_id in (" + marks(requests.size()) + ")", r -> {
      result.computeIfAbsent(uuid(r, "request_id"), k -> new ArrayList<>()).add(new ServiceRequestDerivation.JobBranch(
          ServiceRequestDerivation.NOT_CREATED, false, "NOT_COMPLETED", null, null, true, null));
    }, requests.toArray());
    return result;
  }

  /** An open request has a sent invoice that neither the job nor the changed-invoices copy shows as settled. */
  public boolean awaitingPayment(UUID entity) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from public.vwork_jobs j
          join public.service_requests r on r.id=j.service_request_id and r.status<>'CLOSED'
          left join public.xero_sales_invoices i on i.entity_id=j.entity_id and i.tenant_id=j.invoice_tenant_id
            and i.invoice_id=j.xero_invoice_id
          where j.entity_id=? and not j.vwork_deleted and j.invoicing_status='INVOICED'
            and coalesce(i.status,j.invoice_status,'') not in ('PAID','VOIDED','DELETED'))
          or exists(select 1 from public.schedule_visit_invoice_operations v
          join public.service_requests r on r.id=v.request_id and r.status<>'CLOSED'
          left join public.xero_sales_invoices i on i.entity_id=v.entity_id and i.tenant_id=v.tenant_id and i.invoice_id=v.invoice_id
          where v.entity_id=? and v.status='CREATED' and coalesce(i.status,v.invoice_status,'') not in ('PAID','VOIDED','DELETED'))
        """, Boolean.class, entity, entity));
  }

  public boolean hasUnfinishedJob(UUID request) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from public.vwork_jobs where service_request_id=? and not vwork_deleted and vwork_status<>'CANCELED'
          and invoicing_status in ('NOT_COMPLETED','READY_TO_INVOICE','NEEDS_REVIEW','INVOICE_CREATED'))
          or exists(select 1
        """ + PENDING_BOOKING + " and o.request_id=?)", Boolean.class, request, request));
  }

  // ---- linked record detail

  public List<ServiceRequestAppointment> appointments(UUID entity, UUID request) {
    return jdbc.query("select " + ScheduleRepository.EFFECTIVE_STATUS + " effective_status," + """
        s.*,u.id person_id,u.display_name person_name,u.active person_active,
          array(select su.display_name from public.schedule_assignments a join public.staff_users su on su.id=a.employee_id
            where a.entry_id=s.id order by su.display_name) employee_names,
          booking.status booking_status,v.status visit_invoice_state,v.error_code visit_invoice_error,v.invoice_id visit_invoice_id,
          coalesce(i.invoice_number,v.invoice_number) visit_invoice_number,coalesce(i.status,v.invoice_status) visit_invoice_status
        from public.schedule_entries s left join public.staff_users u on u.id=s.responsible_id
        left join public.vwork_jobs j on j.id=s.job_id and j.entity_id=s.entity_id
        left join public.schedule_job_operations booking on booking.id=s.job_operation_id and booking.entity_id=s.entity_id
        left join public.schedule_visit_invoice_operations v on v.entry_id=s.id and v.entity_id=s.entity_id
        left join public.xero_sales_invoices i on i.entity_id=v.entity_id and i.tenant_id=v.tenant_id and i.invoice_id=v.invoice_id
        where s.entity_id=? and s.service_request_id=? order by s.starts_at,s.id
        """, (r, n) -> new ServiceRequestAppointment(uuid(r, "id"), r.getString("kind"), r.getString("effective_status"),
        instant(r, "starts_at"), instant(r, "ends_at"), person(r, "person_id", "person_name", "person_active"),
        List.of((String[]) r.getArray("employee_names").getArray()), r.getString("outcome"), r.getString("findings"),
        r.getBoolean("chargeable"), uuid(r, "quote_item_id"), uuid(r, "job_id"), r.getString("sync_status"),
        r.getString("sync_error"), r.getString("job_type"), uuid(r, "job_operation_id"), r.getString("booking_status"),
        r.getString("visit_invoice_state") == null ? null : new ServiceRequestVisitInvoice(r.getString("visit_invoice_state"),
            r.getString("visit_invoice_error"), uuid(r, "visit_invoice_id"), r.getString("visit_invoice_number"),
            r.getString("visit_invoice_status"), null)), entity, request);
  }

  public List<Quote> quotes(UUID entity, UUID request) {
    return jdbc.query("""
        select w.id,w.quote_number,w.xero_quote_status,w.stage,w.quote_expiry_date,w.follow_up_date,w.quote_total,w.quote_currency,
          w.xero_quote_id,w.dashboard_removed_at,w.dashboard_archived_at,w.quote_description,
          case when w.vwork_job_id is null or w.vwork_job_issue='STEP_ADDRESSES_NOT_SET' then w.vwork_job_issue end vwork_job_issue,
          u.id person_id,u.display_name person_name,u.active person_active
        from public.work_items w left join public.staff_users u on u.id=w.owner_id
        where w.entity_id=? and w.service_request_id=? order by w.created_at,w.id
        """, (r, n) -> new Quote(uuid(r, "id"), r.getString("quote_number"), r.getString("xero_quote_status"), r.getString("stage"),
        date(r, "quote_expiry_date"), date(r, "follow_up_date"), person(r, "person_id", "person_name", "person_active"),
        r.getBigDecimal("quote_total") == null ? null : r.getBigDecimal("quote_total").toPlainString(),
        r.getString("quote_currency"), uuid(r, "xero_quote_id"), r.getTimestamp("dashboard_removed_at") != null,
        r.getTimestamp("dashboard_archived_at") != null, r.getString("vwork_job_issue"), r.getString("quote_description")), entity, request);
  }

  public List<ServiceRequestJob> jobs(UUID entity, UUID request) {
    return jdbc.query("select j.id,j.vwork_job_id,j.reference,j.vwork_status,j.invoicing_status,j.worker_name,j.invoice_number,"
        + JOB_COLUMNS + JOB_FROM + " where j.entity_id=? and j.service_request_id=? order by j.created_at,j.id",
        (r, n) -> new ServiceRequestJob(uuid(r, "id"), r.getString("vwork_job_id"), r.getString("reference"),
            r.getString("vwork_status"), r.getString("invoicing_status"), r.getBoolean("scheduled"), r.getString("worker_name"),
            r.getString("invoice_number"), r.getString("paid_status"), null), entity, request);
  }

  /**
   * DEF-011: the Xero invoice of each of the request's jobs, by job ID. Only invoices of the organisation the entity is
   * connected to now are returned (SR-INT-02).
   */
  public Map<UUID, UUID> currentInvoiceIds(UUID entity, UUID request) {
    var result = new HashMap<UUID, UUID>();
    jdbc.query("""
        select j.id,j.xero_invoice_id from public.vwork_jobs j
        join public.xero_entity_connections c on c.entity_id=j.entity_id and c.tenant_id=j.invoice_tenant_id
        where j.entity_id=? and j.service_request_id=? and j.xero_invoice_id is not null
        """, r -> { result.put(uuid(r, "id"), uuid(r, "xero_invoice_id")); }, entity, request);
    return result;
  }

  /** Other requests for the same Xero contact in the same entity (SR-FR-25). */
  public List<ServiceRequestHistoryItem> history(UUID entity, UUID tenant, UUID contact, UUID exclude) {
    return jdbc.query("""
        select id,reference,issue_description,status,created_at from public.service_requests
        where deleted_at is null and entity_id=? and contact_tenant_id=? and xero_contact_id=? and id<>? order by created_at desc,id limit 20
        """, (r, n) -> new ServiceRequestHistoryItem(uuid(r, "id"), r.getString("reference"), r.getString("issue_description"),
        ServiceRequestStatus.valueOf(r.getString("status")), instant(r, "created_at")), entity, tenant, contact, exclude);
  }

  public List<ServiceRequestDuplicate> duplicates(UUID entity, String site, UUID contact, UUID exclude) {
    return jdbc.query("""
        select id,reference,customer_name,site_address,status from public.service_requests
        where deleted_at is null and entity_id=? and status<>'CLOSED' and (cast(? as uuid) is null or id<>?)
          and ((cast(? as uuid) is not null and xero_contact_id=?)
            or (? <> '' and lower(btrim(site_address))=lower(?)))
        order by created_at desc,id limit 10
        """, (r, n) -> new ServiceRequestDuplicate(uuid(r, "id"), r.getString("reference"), r.getString("customer_name"),
        r.getString("site_address"), ServiceRequestStatus.valueOf(r.getString("status"))),
        entity, exclude, exclude, contact, contact, site, site);
  }

  public List<ServiceRequestTimelineEntry> timeline(UUID request, int limit) {
    return jdbc.query("""
        select * from (
          select ev.at,'REQUEST' record_type,ev.event_type,u.display_name actor_name,r.reference record_label
          from public.service_request_events ev join public.service_requests r on r.id=ev.request_id
          left join public.staff_users u on u.id=ev.actor_id where ev.request_id=?
          union all
          select ev.at,'APPOINTMENT',ev.event_type,u.display_name,
            case when s.kind='QUOTING' then 'Assessment visit' else 'Work period' end
          from public.schedule_events ev join public.schedule_entries s on s.id=ev.entry_id
          left join public.staff_users u on u.id=ev.actor_id where s.service_request_id=?
          union all
          select ev.at,'QUOTE',ev.event_type,u.display_name,w.quote_number
          from public.work_item_events ev join public.work_items w on w.id=ev.work_item_id and w.entity_id=ev.entity_id
          left join public.staff_users u on u.id=ev.actor_id where w.service_request_id=?
          union all
          select ev.at,'JOB',ev.event_type,u.display_name,coalesce(j.reference,j.vwork_job_id)
          from public.vwork_job_events ev join public.vwork_jobs j on j.id=ev.job_id and j.entity_id=ev.entity_id
          left join public.staff_users u on u.id=ev.actor_id where j.service_request_id=?
        ) merged order by at desc limit ?
        """, (r, n) -> new ServiceRequestTimelineEntry(instant(r, "at"), r.getString("record_type"), r.getString("event_type"),
        r.getString("actor_name"), r.getString("record_label")), request, request, request, request, limit);
  }

  // ---- linking

  private static final String APPOINTMENT_RECORD = """
      select id,entity_id,service_request_id,quote_item_id,job_id,cast(null as text) vwork_job_id,status<>'CANCELLED' usable
      from public.schedule_entries where
      """;
  private static final String QUOTE_RECORD = """
      select w.id,w.entity_id,w.service_request_id,cast(null as uuid) quote_item_id,cast(null as uuid) job_id,w.vwork_job_id,
        w.xero_quote_status<>'DELETED' and exists(select 1 from public.xero_entity_connections c
          where c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id) usable
      from public.work_items w where
      """;
  private static final String JOB_RECORD = """
      select id,entity_id,service_request_id,cast(null as uuid) quote_item_id,cast(null as uuid) job_id,vwork_job_id,
        not vwork_deleted usable
      from public.vwork_jobs where
      """;

  private static RowMapper<Linkable> record(ServiceRequestRecordType type) {
    return (r, n) -> new Linkable(type, uuid(r, "id"), uuid(r, "entity_id"), uuid(r, "service_request_id"),
        uuid(r, "quote_item_id"), uuid(r, "job_id"), r.getString("vwork_job_id"), r.getBoolean("usable"));
  }

  /** The record, locked, whatever its entity; the caller must compare entities. */
  public boolean activeQuote(UUID entity, UUID id) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from public.work_items where entity_id=? and id=?
          and dashboard_removed_at is null and dashboard_archived_at is null)
        """, Boolean.class, entity, id));
  }

  public Optional<Linkable> record(ServiceRequestRecordType type, UUID id) {
    String sql = switch (type) {
      case APPOINTMENT -> APPOINTMENT_RECORD + " id=? for update";
      case QUOTE -> QUOTE_RECORD + " w.id=? for update of w";
      case JOB -> JOB_RECORD + " id=? for update";
    };
    return jdbc.query(sql, record(type), id).stream().findFirst();
  }

  public Optional<Linkable> quoteForJob(UUID entity, String vworkJobId) {
    return jdbc.query(QUOTE_RECORD + " w.entity_id=? and w.vwork_job_id=? for update of w",
        record(ServiceRequestRecordType.QUOTE), entity, vworkJobId).stream().findFirst();
  }

  public Optional<Linkable> jobForQuote(UUID entity, String vworkJobId) {
    return jdbc.query(JOB_RECORD + " entity_id=? and vwork_job_id=? for update",
        record(ServiceRequestRecordType.JOB), entity, vworkJobId).stream().findFirst();
  }

  public void setLink(ServiceRequestRecordType type, UUID entity, UUID record, UUID request) {
    String table = switch (type) {
      case APPOINTMENT -> "public.schedule_entries";
      case QUOTE -> "public.work_items";
      case JOB -> "public.vwork_jobs";
    };
    jdbc.update("update " + table + " set service_request_id=?,updated_at=now() where entity_id=? and id=?", request, entity, record);
  }

  // BUG-02: release the request link only for the listed outcomes that confirm no invoice was created.
  // A failed or ambiguous invoice lookup does not establish that there is no invoice.
  private static final String LOCKED_VISIT = """
      exists (select 1 from public.schedule_visit_invoice_operations v
        where v.entity_id=s.entity_id and v.entry_id=s.id
        and (v.status<>'FAILED' or v.invoice_id is not null or coalesce(v.error_code,'') not in
          ('AUTOMATIC_INVOICES_OFF','INVOICE_CREATE_UNAVAILABLE','XERO_CONTACT_REQUIRED','XERO_INVOICE_REJECTED')))
      """;
  public boolean visitInvoiceLocksRequest(UUID entity, UUID entry) {
    return Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists (select 1 from public.schedule_entries s where s.entity_id=? and s.id=? and " + LOCKED_VISIT + ")",
        Boolean.class, entity, entry));
  }

  /** FR-01: a breakdown or maintenance booking whose vWork job does not exist yet. */
  public boolean awaitingJob(UUID entity, UUID entry) {
    return Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists(select 1 from public.schedule_entries where entity_id=? and id=? and job_operation_id is not null and job_id is null)",
        Boolean.class, entity, entry));
  }
  public void unlinkWorkPeriods(UUID entity, UUID job, UUID request) {
    jdbc.update("""
        update public.schedule_entries set service_request_id=null,updated_at=now()
        where entity_id=? and job_id=? and service_request_id=?
        """, entity, job, request);
  }

  /** Records of one entity that are not on any request. */
  public List<ServiceRequestChoice> choices(UUID entity, ServiceRequestRecordType type, String search, int limit) {
    String like = like(search);
    String sql = switch (type) {
      case QUOTE -> """
          select w.id,w.quote_number label,coalesce(w.customer_name,'') customer_name,w.xero_quote_status detail
          from public.work_items w join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
          where w.entity_id=? and w.service_request_id is null and w.xero_quote_status<>'DELETED'
            and w.dashboard_removed_at is null and w.dashboard_archived_at is null
            and (lower(w.quote_number) like ? or lower(coalesce(w.customer_name,'')) like ?)
          order by w.created_at desc,w.id limit ?
          """;
      case JOB -> """
          select id,coalesce(reference,vwork_job_id) label,coalesce(customer_name,'') customer_name,vwork_status detail
          from public.vwork_jobs where entity_id=? and service_request_id is null and not vwork_deleted
            and (lower(coalesce(reference,vwork_job_id)) like ? or lower(coalesce(customer_name,'')) like ?)
          order by created_at desc,id limit ?
          """;
      case APPOINTMENT -> """
          select id,to_char(starts_at at time zone 'Pacific/Auckland','DD Mon YYYY HH24:MI') label,customer_name,status detail
          from public.schedule_entries s where entity_id=? and service_request_id is null and kind='QUOTING' and status<>'CANCELLED'
            and not (""" + LOCKED_VISIT + """
            )
            and (lower(site_address) like ? or lower(customer_name) like ?)
          order by starts_at desc,id limit ?
          """;
    };
    return jdbc.query(sql, (r, n) -> new ServiceRequestChoice(uuid(r, "id"), r.getString("label"), r.getString("customer_name"),
        r.getString("detail")), entity, like, like, limit);
  }

  /** Looks a record up by our ID, or for jobs by the vWork job ID the vWork screens use. */
  public Optional<ServiceRequestRecordLink> recordLink(UUID entity, ServiceRequestRecordType type, String id) {
    String from = switch (type) {
      case APPOINTMENT -> "select x.id record_id,x.id::text external_id,x.service_request_id from public.schedule_entries x where x.entity_id=? and (x.id::text=? or x.id::text=?)";
      case QUOTE -> "select x.id record_id,x.id::text external_id,x.service_request_id from public.work_items x where x.entity_id=? and (x.id::text=? or x.id::text=?)";
      case JOB -> "select x.id record_id,x.vwork_job_id external_id,x.service_request_id from public.vwork_jobs x where x.entity_id=? and (x.id::text=? or x.vwork_job_id=?)";
    };
    return jdbc.query("select t.record_id,t.external_id,r.id request_id,r.reference,r.customer_name from (" + from
        + ") t left join public.service_requests r on r.id=t.service_request_id and r.deleted_at is null limit 1",
        (r, n) -> new ServiceRequestRecordLink(uuid(r, "record_id"), r.getString("external_id"), type, uuid(r, "request_id"),
            r.getString("reference"), r.getString("customer_name"), false),
        entity, id, id).stream().findFirst();
  }

  // ---- mapping helpers

  static String marks(int n) { return String.join(",", Collections.nCopies(n, "?")); }

  private static String like(String search) {
    return "%" + search.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
  }

  private static UUID uuid(ResultSet r, String column) throws SQLException { return r.getObject(column, UUID.class); }

  private static Instant instant(ResultSet r, String column) throws SQLException {
    var value = r.getTimestamp(column);
    return value == null ? null : value.toInstant();
  }

  private static LocalDate date(ResultSet r, String column) throws SQLException { return r.getObject(column, LocalDate.class); }

  private static Date sqlDate(LocalDate value) { return value == null ? null : Date.valueOf(value); }

  private static Set<String> codes(ResultSet r, String column) throws SQLException {
    var array = r.getArray(column);
    return array == null ? Set.of() : Set.of((String[]) array.getArray());
  }

  private static ServiceRequestPerson person(ResultSet r, String id, String name, String active) throws SQLException {
    var value = uuid(r, id);
    return value == null ? null : new ServiceRequestPerson(value, r.getString(name), r.getBoolean(active));
  }
}
