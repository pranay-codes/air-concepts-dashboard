package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.WorkItemReadService.StaffRef;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Entity-scoped reads of the vWork Jobs table. The caller has already checked access to the entity. */
@Service
public class VworkJobQueries {
  public enum Tab { ALL, COMPLETED_NOT_INVOICED, INVOICE_CREATED_NOT_SENT, INVOICED }
  public enum Sort { COMPLETED_AT, SCHEDULED_START, REFERENCE, CUSTOMER, UPDATED }
  public enum Direction { ASC, DESC }
  public record Query(Tab tab, InvoicingStatus invoicing, String vworkStatus, UUID ownerId, String search, Sort sort,
      Direction direction, int page, int pageSize) {
    public Query {
      tab = tab == null ? Tab.ALL : tab;
      search = search == null ? "" : search.strip();
      sort = sort == null ? Sort.COMPLETED_AT : sort;
      direction = direction == null ? Direction.DESC : direction;
      if (search.length() > 100 || page < 1 || page > 10000 || pageSize < 1 || pageSize > 100)
        throw new IllegalArgumentException("Invalid vWork job query");
      if (vworkStatus != null && !vworkStatus.isBlank()) {
        try { com.airconcepts.dashboard.vwork.VworkClient.Status.valueOf(vworkStatus); }
        catch (IllegalArgumentException invalid) { throw new IllegalArgumentException("Invalid vWork status"); }
      } else vworkStatus = null;
    }
  }
  private static final String BASE = """
      select j.*,e.display_name entity_name,o.display_name owner_name,
        w.id work_item_id,w.xero_quote_id,w.quote_number,w.xero_quote_status,w.stage work_stage,
        n.id note_id,n.kind note_kind,n.status note_status,n.attempts note_attempts,n.body note_body,n.last_error note_error,
        n.posted_at note_posted_at,n.next_attempt_at note_next_attempt_at
      from public.vwork_jobs j
      join public.entities e on e.id=j.entity_id and e.archived_at is null
      join public.green_line_entity_settings s on s.entity_id=j.entity_id and s.enabled
      left join public.work_items w on w.entity_id=j.entity_id and w.vwork_job_id=j.vwork_job_id
      left join public.staff_users o on o.id=j.owner_id
      left join lateral (select x.* from public.vwork_job_notes x where x.job_id=j.id order by x.created_at desc,x.id desc limit 1) n on true
      """;
  private final JdbcTemplate jdbc;
  private final ExternalLinks links;
  private final Clock clock;
  private final JobSheetRepository sheets;
  public VworkJobQueries(JdbcTemplate jdbc, ExternalLinks links, Clock clock, JobSheetRepository sheets) {
    this.jdbc = jdbc; this.links = links; this.clock = clock; this.sheets = sheets;
  }

  @Transactional(readOnly = true)
  public VworkJobViews.Page list(CurrentUser user, UUID entity, Query query) {
    return list(user, entity, query, true, true);
  }

  @Transactional(readOnly = true)
  public VworkJobViews.Page list(CurrentUser user, UUID entity, Query query, boolean quotes, boolean invoices) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    var where = new StringBuilder(" where j.entity_id=?");
    var args = new ArrayList<Object>(List.of(entity));
    switch (query.tab()) {
      case COMPLETED_NOT_INVOICED -> where.append(" and j.invoicing_status in ('READY_TO_INVOICE','NEEDS_REVIEW')");
      case INVOICE_CREATED_NOT_SENT -> where.append(" and j.invoicing_status='INVOICE_CREATED'");
      case INVOICED -> where.append(" and j.invoicing_status='INVOICED'");
      case ALL -> { }
    }
    if (query.invoicing() != null) { where.append(" and j.invoicing_status=?"); args.add(query.invoicing().name()); }
    if (query.vworkStatus() != null) { where.append(" and j.vwork_status=?"); args.add(query.vworkStatus()); }
    if (query.ownerId() != null) { where.append(" and j.owner_id=?"); args.add(query.ownerId()); }
    if (!query.search().isEmpty()) {
      String like = "%" + escape(query.search().toLowerCase(Locale.ROOT)) + "%";
      where.append(" and (lower(coalesce(j.reference,'')) like ? escape '\\' or lower(coalesce(j.customer_name,'')) like ? escape '\\'"
          + " or lower(coalesce(j.description,'')) like ? escape '\\' or lower(j.vwork_job_id) like ? escape '\\'");
      for (int i = 0; i < 4; i++) args.add(like);
      if (quotes) { where.append(" or lower(coalesce(w.quote_number,'')) like ? escape '\\'"); args.add(like); }
      if (invoices) { where.append(" or lower(coalesce(j.invoice_number,'')) like ? escape '\\'"); args.add(like); }
      where.append(")");
    }
    int count = jdbc.queryForObject("select count(*) from public.vwork_jobs j join public.entities e on e.id=j.entity_id and e.archived_at is null"
        + " join public.green_line_entity_settings s on s.entity_id=j.entity_id and s.enabled"
        + " left join public.work_items w on w.entity_id=j.entity_id and w.vwork_job_id=j.vwork_job_id" + where, Integer.class, args.toArray());
    String column = switch (query.sort()) {
      case COMPLETED_AT -> "j.completed_at"; case SCHEDULED_START -> "j.scheduled_start"; case REFERENCE -> "lower(j.reference)";
      case CUSTOMER -> "lower(j.customer_name)"; case UPDATED -> invoices ? "j.updated_at" : "j.completed_at";
    };
    var pageArgs = new ArrayList<>(args);
    pageArgs.add(query.pageSize());
    pageArgs.add((query.page() - 1) * query.pageSize());
    var items = jdbc.query(BASE + where + " order by " + column + (query.direction() == Direction.ASC ? " asc" : " desc")
        + " nulls last,j.id limit ? offset ?", (rs, n) -> job(rs, user.role()).forModules(quotes, invoices), pageArgs.toArray());
    return new VworkJobViews.Page(items, query.page(), query.pageSize(), Math.max(1, (count + query.pageSize() - 1) / query.pageSize()),
        count, clock.instant());
  }

  @Transactional(readOnly = true)
  public VworkJobViews.Detail detail(CurrentUser user, UUID entity, String vworkJobId) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    boolean masked = user.role() == Role.STANDARD_USER;
    var jobs = jdbc.query(BASE + " where j.entity_id=? and j.vwork_job_id=?", (rs, n) -> job(rs, user.role()), entity, vworkJobId);
    if (jobs.isEmpty()) throw new ApiFailure(HttpStatus.NOT_FOUND, "VWORK_JOB_NOT_FOUND", "This vWork job is unavailable.");
    var job = jobs.getFirst();
    var events = jdbc.query("""
        select ev.id,ev.at,ev.actor_id,a.display_name actor_name,ev.source,ev.event_type,ev.result
        from public.vwork_job_events ev join public.vwork_jobs j on j.id=ev.job_id and j.entity_id=ev.entity_id
        left join public.staff_users a on a.id=ev.actor_id
        where j.entity_id=? and j.vwork_job_id=? order by ev.at desc,ev.id desc limit 100
        """, (rs, n) -> new VworkJobViews.Event(rs.getLong("id"), instant(rs, "at"),
        rs.getObject("actor_id", UUID.class) == null ? null : new StaffRef(rs.getObject("actor_id", UUID.class), rs.getString("actor_name")),
        rs.getString("source"), rs.getString("event_type"), rs.getString("result")), entity, vworkJobId);
    var notes = jdbc.query("""
        select x.id,x.kind,x.status,x.attempts,x.body,x.last_error,x.posted_at,x.next_attempt_at
        from public.vwork_job_notes x join public.vwork_jobs j on j.id=x.job_id and j.entity_id=x.entity_id
        where j.entity_id=? and j.vwork_job_id=? order by x.created_at desc,x.id desc
        """, (rs, n) -> new VworkJobViews.Note(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("status"),
        rs.getInt("attempts"), rs.getString("body"), rs.getString("last_error"), instant(rs, "posted_at"),
        instant(rs, "next_attempt_at")), entity, vworkJobId);
    return new VworkJobViews.Detail(job, events, notes, masked ? null : sheets.view(entity, vworkJobId));
  }

  /** The user's outstanding invoicing actions. A Director also sees unassigned jobs and jobs needing review. */
  @Transactional(readOnly = true)
  public List<VworkJobViews.Job> myWork(CurrentUser user, UUID actor, UUID entity) {
    if (!user.hasFullAccess() && user.role() != Role.FINANCIAL_ADMIN) return List.of();
    return jdbc.query(BASE + """
        where (cast(? as uuid) is null or j.entity_id=?) and j.invoicing_status in ('READY_TO_INVOICE','INVOICE_CREATED','NEEDS_REVIEW')
          and (j.owner_id=? or (?='DIRECTOR' and (j.owner_id is null or j.invoicing_status='NEEDS_REVIEW')))
        order by j.completed_at nulls last,j.id limit 201
        """, (rs, n) -> job(rs, user.role()), entity, entity, actor, user.hasFullAccess() ? "DIRECTOR" : user.role().name());
  }

  private VworkJobViews.Job job(ResultSet rs, Role role) throws SQLException {
    boolean masked = role == Role.STANDARD_USER;
    UUID workItem = rs.getObject("work_item_id", UUID.class);
    var quote = workItem == null ? null : new VworkJobViews.Quote(workItem, rs.getObject("xero_quote_id", UUID.class),
        rs.getString("quote_number"), rs.getString("xero_quote_status"), rs.getString("work_stage"),
        // DEF-004: a Standard User (masked) sees the quote number without a Xero link.
        links.xeroQuote(rs.getObject("xero_quote_id", UUID.class), role));
    UUID invoiceId = rs.getObject("xero_invoice_id", UUID.class);
    var invoice = invoiceId == null ? null : new VworkJobViews.Invoice(invoiceId, rs.getString("invoice_number"), rs.getString("invoice_status"),
        rs.getObject("invoice_sent", Boolean.class), masked ? null : plain(rs, "invoice_total"), masked ? null : plain(rs, "invoice_amount_due"),
        rs.getObject("invoice_date", LocalDate.class), rs.getObject("invoice_due_date", LocalDate.class), rs.getString("invoice_reference"),
        rs.getString("invoice_origin"), links.xeroInvoice(invoiceId, role),
        instant(rs, "last_invoice_check_at"));
    UUID noteId = rs.getObject("note_id", UUID.class);
    var note = noteId == null ? null : new VworkJobViews.Note(noteId, rs.getString("note_kind"), rs.getString("note_status"),
        rs.getInt("note_attempts"), rs.getString("note_body"), rs.getString("note_error"), instant(rs, "note_posted_at"),
        instant(rs, "note_next_attempt_at"));
    UUID ownerId = rs.getObject("owner_id", UUID.class);
    var status = InvoicingStatus.valueOf(rs.getString("invoicing_status"));
    String id = rs.getString("vwork_job_id");
    return new VworkJobViews.Job(id, rs.getObject("entity_id", UUID.class), rs.getString("entity_name"), rs.getString("reference"),
        rs.getString("customer_name"), rs.getString("description"), rs.getString("vwork_status"), rs.getString("worker_name"),
        instant(rs, "scheduled_start"), instant(rs, "completed_at"), rs.getBoolean("vwork_deleted"), quote, invoice, status.name(),
        status.nextAction(), rs.getString("review_reason"), rs.getString("no_invoice_reason"),
        ownerId == null ? null : new StaffRef(ownerId, rs.getString("owner_name")), rs.getBoolean("historic"), note,
        instant(rs, "fetched_at"), rs.getInt("version"), links.vworkJob(id));
  }
  private static String plain(ResultSet rs, String name) throws SQLException {
    var value = rs.getBigDecimal(name); return value == null ? null : value.toPlainString();
  }
  private static Instant instant(ResultSet rs, String name) throws SQLException {
    var t = rs.getTimestamp(name); return t == null ? null : t.toInstant();
  }
  private static String escape(String value) { return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"); }
}
