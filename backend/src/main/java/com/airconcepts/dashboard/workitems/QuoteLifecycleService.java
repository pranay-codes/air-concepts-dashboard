package com.airconcepts.dashboard.workitems;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.servicerequests.ServiceRequestRefresher;
import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.web.ApiFailure;
import java.time.Clock;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QuoteLifecycleService {
  private final WorkItemRepository repository;
  private final WorkItemReadService reads;
  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final ServiceRequestRefresher requests;

  public QuoteLifecycleService(WorkItemRepository repository, WorkItemReadService reads, JdbcTemplate jdbc, Clock clock,
      ServiceRequestRefresher requests) {
    this.repository = repository; this.reads = reads; this.jdbc = jdbc; this.clock = clock; this.requests = requests;
  }

  @Transactional
  public WorkItemReadService.Detail setArchived(CurrentUser user, UUID entity, UUID id, int version, boolean archive) {
    UUID actor;
    try { actor = UUID.fromString(user.subject()); }
    catch (IllegalArgumentException | NullPointerException bad) { throw new AccessDeniedException("Active user access is required."); }
    Role role = repository.lockActor(actor).orElseThrow(() -> new AccessDeniedException("Active user access is required."));
    var item = repository.lockItemIncludingArchived(entity, id).orElseThrow(() ->
        new ApiFailure(HttpStatus.NOT_FOUND, "WORK_ITEM_NOT_FOUND", "This work item is unavailable."));
    if (role != Role.DIRECTOR && role != Role.FINANCIAL_ADMIN && !actor.equals(item.ownerId()))
      throw new AccessDeniedException("Only the owner or finance can change this quote.");
    if (item.version() != version) throw changed();
    int updated = archive ? jdbc.update("""
        update public.work_items set dashboard_archived_at=now(),version=version+1,updated_at=now()
        where entity_id=? and id=? and version=? and dashboard_removed_at is null and dashboard_archived_at is null
          and xero_quote_status='SENT' and quote_expiry_date < ?
          and not exists(select 1 from public.external_operations op where op.entity_id=work_items.entity_id
            and op.work_item_id=work_items.id and op.status in ('PENDING','UNKNOWN'))
        """, entity, id, version, BusinessTime.today(clock)) : jdbc.update("""
        update public.work_items set dashboard_archived_at=null,version=version+1,updated_at=now()
        where entity_id=? and id=? and version=? and dashboard_removed_at is null and dashboard_archived_at is not null
        """, entity, id, version);
    if (updated != 1) throw new ApiFailure(HttpStatus.CONFLICT, "QUOTE_ARCHIVE_UNAVAILABLE", "Refresh this quote and check its status.");
    repository.auditEdit(entity, id, actor, archive ? "QUOTE_ARCHIVED" : "QUOTE_RESTORED", null, null);
    var requestIds = jdbc.query("select service_request_id from public.work_items where entity_id=? and id=? and service_request_id is not null",
        (r,n) -> r.getObject(1, UUID.class), entity, id);
    requests.refresh(requestIds);
    return reads.get(user, entity, id);
  }

  private static ApiFailure changed() {
    return new ApiFailure(HttpStatus.CONFLICT, "WORK_ITEM_CHANGED", "This work item changed. Refresh and try again.");
  }
}
