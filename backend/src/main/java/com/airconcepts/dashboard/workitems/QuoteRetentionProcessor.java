package com.airconcepts.dashboard.workitems;

import com.airconcepts.dashboard.servicerequests.ServiceRequestRefresher;
import com.airconcepts.dashboard.time.BusinessTime;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Removes eligible quote mirrors from normal dashboard work without writing to Xero. */
@Service
@ConditionalOnProperty(name = "dashboard.workflow.quote-retention.enabled", havingValue = "true", matchIfMissing = true)
public class QuoteRetentionProcessor {
  private record Candidate(UUID id, UUID entity, UUID request) {}
  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final ServiceRequestRefresher requests;

  public QuoteRetentionProcessor(JdbcTemplate jdbc, Clock clock, ServiceRequestRefresher requests) {
    this.jdbc = jdbc;
    this.clock = clock;
    this.requests = requests;
  }

  @Scheduled(fixedDelay = 3600000, initialDelay = 60000)
  @Transactional
  public void removeDueQuotes() {
    LocalDate today = BusinessTime.today(clock);
    jdbc.execute("select pg_advisory_xact_lock(150017)");
    // Lock quote rows first. Re-evaluate all eligibility conditions in a subsequent statement,
    // after any competing operation holding the quote lock has completed.
    var candidates = jdbc.query("""
        select w.id,w.entity_id,w.service_request_id from public.work_items w
        join public.green_line_entity_settings s on s.entity_id=w.entity_id and s.enabled
        join public.entities e on e.id=w.entity_id and e.archived_at is null
        join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
        where w.dashboard_removed_at is null and w.xero_quote_status='SENT'
          and w.quote_expiry_date is not null and w.quote_expiry_date + s.quote_retention_days <= ?
          and w.vwork_job_id is null and w.xero_invoice_id is null
          and not exists (select 1 from public.external_operations op where op.entity_id=w.entity_id
            and op.work_item_id=w.id and op.status in ('PENDING','UNKNOWN'))
        order by w.quote_expiry_date,w.id limit 100 for update of w skip locked
        """, (r, n) -> new Candidate(r.getObject("id", UUID.class), r.getObject("entity_id", UUID.class),
        r.getObject("service_request_id", UUID.class)), today);
    var changedRequests = new LinkedHashSet<UUID>();
    for (var candidate : candidates) {
      int count = jdbc.update("""
          update public.work_items w set dashboard_removed_at=now(),version=version+1,updated_at=now()
          from public.green_line_entity_settings s
          where w.id=? and w.entity_id=? and s.entity_id=w.entity_id and s.enabled
            and w.dashboard_removed_at is null and w.xero_quote_status='SENT'
            and w.quote_expiry_date is not null and w.quote_expiry_date + s.quote_retention_days <= ?
            and w.vwork_job_id is null and w.xero_invoice_id is null
            and not exists (select 1 from public.external_operations op where op.entity_id=w.entity_id
              and op.work_item_id=w.id and op.status in ('PENDING','UNKNOWN'))
          """, candidate.id(), candidate.entity(), today);
      if (count == 0) continue;
      jdbc.update("""
          insert into public.work_item_events(entity_id,work_item_id,source,event_type)
          values (?,?,'SYSTEM','QUOTE_REMOVED_FROM_DASHBOARD')
          """, candidate.entity(), candidate.id());
      if (candidate.request() != null) changedRequests.add(candidate.request());
    }
    requests.refresh(changedRequests.stream().toList());
  }
}
