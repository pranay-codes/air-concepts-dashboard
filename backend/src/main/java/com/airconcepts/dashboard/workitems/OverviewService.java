package com.airconcepts.dashboard.workitems;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.time.BusinessTime;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Director overview (GL-24, GL-DIR-01 to 06). Reads stored mirrors only; no provider calls and no writes. */
@Service
public class OverviewService {
  static final int LIMIT = 500;

  public record OverviewMoney(@JsonInclude(JsonInclude.Include.NON_NULL) String currency, String amount) {}
  public record OverviewStageTotal(WorkItemStage stage, int count, List<OverviewMoney> totals) {}
  public record OverviewClosedTotal(String reason, int count) {}
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record OverviewItem(WorkItemReadService.Summary summary) {}
  /** A completed vWork job waiting on finance (GL-VJ-03). It may have no quote, so it is not a work-item summary. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record OverviewJob(UUID entityId, String entityName, String vworkJobId, String reference, String customerName,
      Instant completedAt, String invoicingStatus, boolean historic, WorkItemReadService.StaffRef owner, String invoiceNumber,
      UUID invoiceId) {}
  /** A null id is the "Unattributed" owner, or a technician, who is identified by name only. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record OverviewPersonCount(UUID id, String name, int count) {}
  public record Overview(Instant generatedAt, LocalDate from, LocalDate to, List<OverviewStageTotal> stages,
      List<OverviewClosedTotal> closed, List<OverviewItem> openItems, boolean openTruncated,
      List<OverviewJob> uninvoiced, boolean uninvoicedTruncated, List<OverviewJob> unsent, boolean unsentTruncated,
      List<OverviewMetrics.OverviewCycleTime> cycleTimes, int completedTotal, List<OverviewPersonCount> completedByTechnician) {}

  private record Row(WorkItemReadService.Detail detail, boolean backfilled, LocalDate quoteDate, boolean hidden) {
    WorkItemReadService.Summary summary() { return detail.summary(); }
  }
  private record Measured(Row row, OverviewMetrics.Milestones milestones) {}

  /** Same visibility rules as My Work: live organisation, workflow enabled and the current Xero tenant. */
  private static final String VISIBLE = """
      from public.work_items w
      join public.entities e on e.id=w.entity_id and e.archived_at is null
      join public.green_line_entity_settings s on s.entity_id=w.entity_id and s.enabled
      join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
      """;
  /** Quote work still open (Quoted, To schedule), plus any item that changed inside the period. */
  private static final String IN_SCOPE = """
      (cast(? as uuid) is null or w.entity_id=?) and ((w.dashboard_removed_at is null and w.dashboard_archived_at is null
        and w.stage in ('QUOTED','TO_SCHEDULE'))
        or exists(select 1 from public.work_item_events recent where recent.entity_id=w.entity_id
          and recent.work_item_id=w.id and recent.at>=? and recent.at<?))
      """;

  private final JdbcTemplate jdbc;
  private final WorkItemReadService views;
  private final Clock clock;
  public OverviewService(JdbcTemplate jdbc, WorkItemReadService views, Clock clock) {
    this.jdbc = jdbc; this.views = views; this.clock = clock;
  }

  @Transactional
  public Overview get(CurrentUser user, UUID entity, LocalDate from, LocalDate to) {
    user.requireRole(Role.DIRECTOR);
    var period = OverviewMetrics.period(from, to, BusinessTime.today(clock));
    TenantProvenance.requireValid(jdbc, entity);
    var start = Timestamp.from(period.from().atStartOfDay(BusinessTime.ZONE).toInstant());
    var end = Timestamp.from(period.to().plusDays(1).atStartOfDay(BusinessTime.ZONE).toInstant());
    Object[] scope = {entity, entity, start, end};

    var rows = jdbc.query("""
        select w.*,e.display_name entity_name,owner.display_name owner_name,
          exists(select 1 from public.work_items other where other.entity_id=w.entity_id
            and other.id<>w.id and lower(other.job_id)=lower(w.job_id)) duplicate_job_id
        """ + VISIBLE + " left join public.staff_users owner on owner.id=w.owner_id where " + IN_SCOPE
        + " order by w.stage_entered_at,w.id", (rs, n) -> {
          return new Row(views.row(rs, user), "BACKFILL".equals(rs.getString("origin")), rs.getObject("quote_date", LocalDate.class),
              rs.getTimestamp("dashboard_removed_at") != null || rs.getTimestamp("dashboard_archived_at") != null);
        }, scope);

    var events = new HashMap<UUID, List<OverviewMetrics.Event>>();
    var names = new HashMap<UUID, String>();
    jdbc.query("""
        select ev.work_item_id,ev.at,ev.source,ev.from_stage,ev.to_stage,ev.from_owner_id,previous.display_name
        """ + VISIBLE + """
        join public.work_item_events ev on ev.entity_id=w.entity_id and ev.work_item_id=w.id
        left join public.staff_users previous on previous.id=ev.from_owner_id
        where """ + " " + IN_SCOPE + " order by ev.work_item_id,ev.at,ev.id", rs -> {
          var owner = rs.getObject("from_owner_id", UUID.class);
          if (owner != null) names.put(owner, rs.getString("display_name"));
          events.computeIfAbsent(rs.getObject("work_item_id", UUID.class), id -> new ArrayList<>())
              .add(new OverviewMetrics.Event(rs.getTimestamp("at").toInstant(), rs.getString("source"),
                  rs.getString("from_stage"), rs.getString("to_stage"), owner));
        }, scope);

    var measured = rows.stream().map(row -> new Measured(row, OverviewMetrics.milestones(
        events.getOrDefault(row.summary().id(), List.of())))).toList();
    var jobs = jobs(entity, start, end);
    return assemble(period, measured, jobs);
  }

  private record JobRows(List<OverviewJob> uninvoiced, boolean uninvoicedTruncated, List<OverviewJob> unsent,
      boolean unsentTruncated, int completed, Map<String, Integer> byTechnician) {}

  /** GL-VJ-03: completed jobs awaiting an invoice or its sending come from the vWork Jobs table. */
  private JobRows jobs(UUID entity, Timestamp start, Timestamp end) {
    var waiting = new HashMap<String, List<OverviewJob>>();
    jdbc.query("""
        select j.entity_id,e.display_name entity_name,j.vwork_job_id,j.reference,j.customer_name,j.completed_at,j.invoicing_status,
          j.historic,j.invoice_number,case when c.tenant_id=j.invoice_tenant_id then j.xero_invoice_id end xero_invoice_id,o.id owner_id,o.display_name owner_name
        from public.vwork_jobs j
        join public.entities e on e.id=j.entity_id and e.archived_at is null
        join public.green_line_entity_settings s on s.entity_id=j.entity_id and s.enabled
        join public.xero_entity_connections c on c.entity_id=j.entity_id
        left join public.staff_users o on o.id=j.owner_id
        where (cast(? as uuid) is null or j.entity_id=?) and j.invoicing_status in ('READY_TO_INVOICE','INVOICE_CREATED')
        order by j.completed_at nulls last,j.id limit 1002
        """, rs -> {
          var ts = rs.getTimestamp("completed_at");
          var ownerId = rs.getObject("owner_id", UUID.class);
          var job = new OverviewJob(rs.getObject("entity_id", UUID.class), rs.getString("entity_name"), rs.getString("vwork_job_id"),
              rs.getString("reference"), rs.getString("customer_name"), ts == null ? null : ts.toInstant(),
              rs.getString("invoicing_status"), rs.getBoolean("historic"),
              ownerId == null ? null : new WorkItemReadService.StaffRef(ownerId, rs.getString("owner_name")), rs.getString("invoice_number"),
              rs.getObject("xero_invoice_id", UUID.class));
          waiting.computeIfAbsent(job.invoicingStatus(), key -> new ArrayList<>()).add(job);
        }, entity, entity);
    var byTechnician = new TreeMap<String, Integer>();
    var completed = new int[1];
    jdbc.query("""
        select coalesce(nullif(btrim(j.worker_name),''),'') worker,count(*) n
        from public.vwork_jobs j
        join public.entities e on e.id=j.entity_id and e.archived_at is null
        join public.green_line_entity_settings s on s.entity_id=j.entity_id and s.enabled
        where (cast(? as uuid) is null or j.entity_id=?) and j.vwork_status='COMPLETED' and j.completed_at>=? and j.completed_at<?
        group by 1
        """, rs -> { byTechnician.put(rs.getString("worker"), rs.getInt("n")); completed[0] += rs.getInt("n"); },
        entity, entity, start, end);
    var ready = waiting.getOrDefault("READY_TO_INVOICE", List.of());
    var created = waiting.getOrDefault("INVOICE_CREATED", List.of());
    return new JobRows(ready.stream().limit(LIMIT).toList(), ready.size() > LIMIT, created.stream().limit(LIMIT).toList(),
        created.size() > LIMIT, completed[0], byTechnician);
  }

  private Overview assemble(OverviewMetrics.Period period, List<Measured> all, JobRows jobs) {
    var open = all.stream().filter(m -> !m.row().hidden() && (m.row().summary().stage() == WorkItemStage.QUOTED
        || m.row().summary().stage() == WorkItemStage.TO_SCHEDULE)).toList();
    var stages = Arrays.stream(WorkItemStage.values()).filter(stage -> stage == WorkItemStage.QUOTED
        || stage == WorkItemStage.TO_SCHEDULE).map(stage -> {
      var inStage = open.stream().filter(m -> m.row().summary().stage() == stage).toList();
      return new OverviewStageTotal(stage, inStage.size(), totals(inStage, m -> m.row().summary().quoteTotal()));
    }).toList();
    var closed = new TreeMap<String, Integer>();
    for (var m : all)
      if (m.row().summary().stage() == WorkItemStage.CLOSED && period.contains(m.milestones().closed()))
        closed.merge(m.row().summary().closeReason(), 1, Integer::sum);
    var cycles = OverviewMetrics.cycleTimes(all.stream().map(m -> new OverviewMetrics.Item(m.row().backfilled(),
        m.row().quoteDate(), m.milestones())).toList(), period);
    var byTechnician = jobs.byTechnician().entrySet().stream()
        .map(e -> new OverviewPersonCount(null, e.getKey().isEmpty() ? "Not recorded" : e.getKey(), e.getValue()))
        .sorted(Comparator.comparingInt(OverviewPersonCount::count).reversed().thenComparing(OverviewPersonCount::name)).toList();
    return new Overview(clock.instant(), period.from(), period.to(), stages,
        closed.entrySet().stream().map(e -> new OverviewClosedTotal(e.getKey(), e.getValue())).toList(),
        items(open), open.size() > LIMIT, jobs.uninvoiced(), jobs.uninvoicedTruncated(), jobs.unsent(), jobs.unsentTruncated(),
        cycles, jobs.completed(), byTechnician);
  }

  private static List<OverviewItem> items(List<Measured> list) {
    return list.stream().limit(LIMIT).map(m -> new OverviewItem(m.row().summary())).toList();
  }

  /** Amounts in different currencies are never added together. Items without an amount are left out. */
  private static List<OverviewMoney> totals(List<Measured> list, Function<Measured, String> amount) {
    var sums = new TreeMap<String, BigDecimal>();
    for (var m : list) {
      var value = amount.apply(m);
      if (value != null) sums.merge(Objects.toString(m.row().summary().currency(), ""), new BigDecimal(value), BigDecimal::add);
    }
    return sums.entrySet().stream().map(e -> new OverviewMoney(e.getKey().isEmpty() ? null : e.getKey(),
        e.getValue().toPlainString())).toList();
  }
}
