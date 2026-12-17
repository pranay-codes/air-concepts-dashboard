package com.airconcepts.dashboard.servicerequests;

import com.airconcepts.dashboard.workitems.sync.QuoteSync;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroQuoteClient;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Links a synced quote only when its reference and provider creation history identify one request. */
@Service
public class QuoteRequestAutoLink implements QuoteSync.AutoLink {
  private static final Pattern REFERENCE = Pattern.compile("(?i)(?<![a-z0-9])SR-?([0-9]{4,9})(?![a-z0-9])");
  private record Candidate(UUID request, UUID item, Instant created, String job) {}
  private final JdbcTemplate jdbc;
  private final XeroQuoteClient quotes;
  private final ServiceRequestRepository requests;
  private final ServiceRequestRefresher refresher;
  private final TransactionTemplate transactions;

  public QuoteRequestAutoLink(JdbcTemplate jdbc, XeroQuoteClient quotes, ServiceRequestRepository requests,
      ServiceRequestRefresher refresher, TransactionTemplate transactions) {
    this.jdbc = jdbc; this.quotes = quotes; this.requests = requests; this.refresher = refresher; this.transactions = transactions;
  }

  static Optional<String> reference(String value) {
    if (value == null) return Optional.empty();
    var matcher = REFERENCE.matcher(value);
    if (!matcher.find()) return Optional.empty();
    String result = "SR-" + matcher.group(1);
    return matcher.find() ? Optional.empty() : Optional.of(result);
  }
  static Optional<Instant> createdAt(List<Instant> events) {
    return events.size() == 1 ? Optional.ofNullable(events.getFirst()) : Optional.empty();
  }

  @Override public void link(Supplier<TenantAccess> resolve, XeroQuoteClient.Quote quote) {
    var ref = reference(quote.reference());
    if (ref.isEmpty()) return;
    var access = resolve.get();
    var initial = candidates(access, quote, ref.get(), false);
    if (initial.size() != 1) return;
    var created = createdAt(quotes.creationEvents(access, quote.id()));
    if (created.isEmpty() || !created.get().isAfter(initial.getFirst().created())) return;
    var current = resolve.get();
    if (!access.entityId().equals(current.entityId()) || !access.tenantId().equals(current.tenantId())
        || !access.grantId().equals(current.grantId())) return;
    transactions.executeWithoutResult(status -> {
      requests.lockScheduling();
      var found = candidates(current, quote, ref.get(), true);
      if (found.size() != 1 || !created.get().isAfter(found.getFirst().created())) return;
      var candidate = found.getFirst();
      if (candidate.job() != null) {
        var job = requests.jobForQuote(current.entityId(), candidate.job());
        if (job.isPresent() && (!job.get().usable() || (job.get().requestId() != null
            && !job.get().requestId().equals(candidate.request())))) return;
        job.filter(j -> j.requestId() == null).ifPresent(j -> requests.setLink(j.type(), current.entityId(), j.id(), candidate.request()));
      }
      requests.setLink(ServiceRequestViews.ServiceRequestRecordType.QUOTE, current.entityId(), candidate.item(), candidate.request());
      requests.matchOnlyAwaitingVisit(current.entityId(), candidate.request(), candidate.item(), null);
      requests.event(current.entityId(), candidate.request(), null, "LINKED", Map.of(),
          Map.of("type", "QUOTE", "recordId", candidate.item().toString()));
      jdbc.update("update public.service_requests set version=version+1,updated_at=now() where entity_id=? and id=?", current.entityId(), candidate.request());
      refresher.refresh(List.of(candidate.request()));
    });
  }

  private List<Candidate> candidates(TenantAccess access, XeroQuoteClient.Quote quote, String ref, boolean lock) {
    String sql = """
        select r.id request_id,w.id item_id,r.created_at,w.vwork_job_id
        from public.service_requests r
        join public.work_items w on w.entity_id=r.entity_id
        join public.xero_entity_connections c on c.entity_id=w.entity_id and c.tenant_id=w.xero_tenant_id
        where r.entity_id=? and r.reference=? and r.status<>'CLOSED' and r.deleted_at is null
          and w.xero_quote_id=? and w.xero_quote_reference=? and w.service_request_id is null
          and w.xero_quote_status<>'DELETED' and w.dashboard_removed_at is null and w.dashboard_archived_at is null
          and c.tenant_id=? and c.grant_id=?
          and not exists (select 1 from public.schedule_draft_quote_operations o
            where o.request_id=r.id and (o.status='PENDING' or (o.status='CONFIRMED' and o.external_id=w.xero_quote_id)))
          and not exists (select 1 from public.service_request_quote_operations m
            where m.request_id=r.id and (m.status='PENDING' or (m.status='CONFIRMED' and m.external_id=w.xero_quote_id)))
          and not exists (select 1 from public.service_request_events e
            where e.entity_id=w.entity_id and e.event_type='UNLINKED' and e.before_value->>'type'='QUOTE'
              and e.before_value->>'recordId'=w.id::text)
        """ + (lock ? " for update of r,w for share of c" : "");
    return jdbc.query(sql, (r,n) -> new Candidate(r.getObject("request_id", UUID.class), r.getObject("item_id", UUID.class),
        r.getTimestamp("created_at").toInstant(), r.getString("vwork_job_id")), access.entityId(), ref, quote.id(),
        quote.reference(), access.tenantId(), access.grantId());
  }
}
