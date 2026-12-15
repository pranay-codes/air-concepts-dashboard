package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;

import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.time.WorkingDays;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Open work by holder, read from local records. A request is held by its action owner, a quote by its owner, an
 * unfinished job by its scheduled worker (else the entity's Service Manager) and an invoice by the job's owner.
 */
@Repository
public class ServiceRequestWorkloadRepository {
  /** dueDay is the last day the task is on time; null when it has no deadline. */
  public record Item(ServiceRequestTaskKind kind, UUID id, UUID entityId, String entityName, String label, String customerName,
      String action, UUID ownerId, Instant since, LocalDate dueDay, UUID requestId, String requestReference, String externalId) {}

  private final JdbcTemplate jdbc;

  public ServiceRequestWorkloadRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public List<Item> items(List<UUID> entities, int limit) {
    String in = ServiceRequestRepository.marks(entities.size());
    String sql = """
        select * from (
          select 'REQUEST' kind,r.id,r.entity_id,e.display_name entity_name,r.reference label,r.customer_name,r.next_action action,
            r.action_owner_id owner_id,r.status_entered_at since,r.overdue_after due_day,null::int grace_days,
            r.id request_id,r.reference request_reference,null::text external_id
          from public.service_requests r join public.entities e on e.id=r.entity_id and e.archived_at is null
          where r.entity_id in (%1$s) and r.status<>'CLOSED' and r.deleted_at is null
          union all
          select 'QUOTE_FOLLOW_UP',w.id,w.entity_id,e.display_name,w.quote_number,w.customer_name,
            case when w.stage='TO_SCHEDULE' then 'CREATE_JOB'
                 when w.service_request_id is not null and w.xero_quote_status='DRAFT' then 'PREPARE_QUOTE'
                 else 'FOLLOW_UP_QUOTE' end,
            w.owner_id,w.stage_entered_at,case when w.stage='QUOTED' then w.follow_up_date end,null::int,r.id,r.reference,null::text
          from public.work_items w
          join public.entities e on e.id=w.entity_id and e.archived_at is null
          join public.green_line_entity_settings g on g.entity_id=w.entity_id and g.enabled
          join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
          left join public.service_requests r on r.id=w.service_request_id
          where w.entity_id in (%1$s) and w.dashboard_removed_at is null and w.dashboard_archived_at is null
            and w.stage in ('QUOTED','TO_SCHEDULE')
          union all
          select 'JOB',j.id,j.entity_id,e.display_name,coalesce(j.reference,j.vwork_job_id),j.customer_name,
            case when j.scheduled_start is null and not exists(select 1 from public.schedule_entries s
              where s.job_id=j.id and s.status<>'CANCELLED') then 'SCHEDULE_JOB' else 'COMPLETE_JOB' end,
            coalesce((select a.employee_id from public.schedule_entries s join public.schedule_assignments a on a.entry_id=s.id
              where s.job_id=j.id and s.status<>'CANCELLED' order by s.starts_at limit 1),g.service_manager_id),
            j.created_at,(j.scheduled_start at time zone 'Pacific/Auckland')::date,null::int,r.id,r.reference,j.vwork_job_id
          from public.vwork_jobs j
          join public.entities e on e.id=j.entity_id and e.archived_at is null
          left join public.green_line_entity_settings g on g.entity_id=j.entity_id
          left join public.service_requests r on r.id=j.service_request_id
          where j.entity_id in (%1$s) and not j.vwork_deleted and not j.historic
            and j.vwork_status not in ('COMPLETED','CANCELED') and j.invoicing_status='NOT_COMPLETED'
          union all
          select 'INVOICE',j.id,j.entity_id,e.display_name,coalesce(j.invoice_number,j.reference,j.vwork_job_id),j.customer_name,
            case j.invoicing_status when 'READY_TO_INVOICE' then 'CREATE_INVOICE' when 'INVOICE_CREATED' then 'SEND_INVOICE'
              else 'REVIEW_INVOICE' end,
            j.owner_id,coalesce(j.completed_at,j.created_at),null::date,coalesce(g.request_overdue_working_days,3),
            r.id,r.reference,j.vwork_job_id
          from public.vwork_jobs j
          join public.entities e on e.id=j.entity_id and e.archived_at is null
          left join public.green_line_entity_settings g on g.entity_id=j.entity_id
          left join public.service_requests r on r.id=j.service_request_id
          where j.entity_id in (%1$s) and not j.vwork_deleted
            and j.invoicing_status in ('READY_TO_INVOICE','INVOICE_CREATED','NEEDS_REVIEW')
        ) open_work
        order by due_day nulls last,since,id limit ?
        """.formatted(in);
    var args = new ArrayList<Object>();
    for (int part = 0; part < 4; part++) args.addAll(entities);
    args.add(limit);
    var workingDays = new WorkingDays(Set.of());
    return jdbc.query(sql, (r, n) -> {
      Instant since = r.getTimestamp("since").toInstant();
      var due = r.getObject("due_day", LocalDate.class);
      var grace = (Integer) r.getObject("grace_days");
      if (grace != null) due = workingDays.addWorkingDays(BusinessTime.dateOf(since), grace);
      return new Item(ServiceRequestTaskKind.valueOf(r.getString("kind")), r.getObject("id", UUID.class),
          r.getObject("entity_id", UUID.class), r.getString("entity_name"), r.getString("label"), r.getString("customer_name"),
          r.getString("action"), r.getObject("owner_id", UUID.class), since, due, r.getObject("request_id", UUID.class),
          r.getString("request_reference"), r.getString("external_id"));
    }, args.toArray());
  }

  public Map<ServiceRequestStatus, Integer> statusCounts(List<UUID> entities) {
    var counts = new EnumMap<ServiceRequestStatus, Integer>(ServiceRequestStatus.class);
    jdbc.query("select status,count(*) total from public.service_requests where deleted_at is null and status<>'CLOSED' and entity_id in ("
        + ServiceRequestRepository.marks(entities.size()) + ") group by status",
        r -> { counts.put(ServiceRequestStatus.valueOf(r.getString("status")), r.getInt("total")); }, entities.toArray());
    return counts;
  }

  /** Includes inactive staff, so work they still hold is shown under their name. */
  public Map<UUID, ServiceRequestPerson> people() {
    var people = new HashMap<UUID, ServiceRequestPerson>();
    jdbc.query("select id,display_name,active from public.staff_users", r -> {
      var id = r.getObject("id", UUID.class);
      people.put(id, new ServiceRequestPerson(id, r.getString("display_name"), r.getBoolean("active")));
    });
    return people;
  }
}
