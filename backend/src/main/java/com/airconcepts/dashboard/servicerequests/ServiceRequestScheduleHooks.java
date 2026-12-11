package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestRecordType.*;

import com.airconcepts.dashboard.scheduling.ScheduleRequestHooks;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Keeps a service request in step with its appointments (SR-FR-07). */
@Component
public class ServiceRequestScheduleHooks implements ScheduleRequestHooks {
  private final ServiceRequestRepository repo;
  private final ServiceRequestRefresher refresher;

  public ServiceRequestScheduleHooks(ServiceRequestRepository repo, ServiceRequestRefresher refresher) {
    this.repo = repo;
    this.refresher = refresher;
  }

  @Override
  public void requireLinkable(CurrentUser user, UUID entity, UUID request) {
    var row = repo.find(request).filter(r -> r.entityId().equals(entity))
        .orElseThrow(() -> new ApiFailure(HttpStatus.NOT_FOUND, "RECORD_UNAVAILABLE", "Service request unavailable."));
    ServiceRequestPolicy.edit(user, repo.isServiceManager(entity, ServiceRequestService.actor(user)));
    if (row.closed()) {
      throw new ApiFailure(HttpStatus.CONFLICT, "SERVICE_REQUEST_CLOSED",
          "This request is closed. Reopen it before scheduling a visit.");
    }
  }

  @Override
  public void quoteLinked(CurrentUser user, UUID entity, UUID request, UUID quote) {
    var target = repo.record(QUOTE, quote).filter(r -> r.entityId().equals(entity))
        .orElseThrow(() -> new ApiFailure(HttpStatus.NOT_FOUND, "RECORD_UNAVAILABLE", "That quote is unavailable."));
    var chain = new ArrayList<ServiceRequestRepository.Linkable>();
    chain.add(target);
    if (target.vworkJobId() != null) repo.jobForQuote(entity, target.vworkJobId()).ifPresent(chain::add);
    if (chain.stream().anyMatch(r -> r.requestId() != null && !r.requestId().equals(request))) {
      throw new ApiFailure(HttpStatus.CONFLICT, "SERVICE_REQUEST_ALREADY_LINKED",
          "That quote, or its job, is already on another request.");
    }
    var added = chain.stream().filter(r -> r.requestId() == null).toList();
    for (var record : added) repo.setLink(record.type(), entity, record.id(), request);
    if (!added.isEmpty()) {
      repo.event(entity, request, ServiceRequestService.actor(user), "LINKED", Map.of(),
          Map.of("type", "QUOTE", "recordId", quote.toString()));
    }
    refresher.refresh(List.of(request));
  }

  @Override
  public void changed(UUID request) { refresher.refresh(List.of(request)); }
}
