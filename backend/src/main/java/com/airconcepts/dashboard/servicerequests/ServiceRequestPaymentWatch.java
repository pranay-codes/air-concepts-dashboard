package com.airconcepts.dashboard.servicerequests;

import com.airconcepts.dashboard.vworkjobs.PaymentWatch;
import com.airconcepts.dashboard.workitems.sync.AfterSync;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Connects the existing sync and invoice refresh to service requests (SR-FR-07, SR-FR-30). */
@Component
public class ServiceRequestPaymentWatch implements PaymentWatch, AfterSync {
  private final ServiceRequestRepository repo;
  private final ServiceRequestRefresher refresher;

  public ServiceRequestPaymentWatch(ServiceRequestRepository repo, ServiceRequestRefresher refresher) {
    this.repo = repo;
    this.refresher = refresher;
  }

  @Override public boolean awaiting(UUID entity) { return repo.awaitingPayment(entity); }

  @Override public void checked(UUID entity) { refresher.refreshEntities(List.of(entity)); }

  @Override public void synced(UUID entity) { refresher.refreshEntities(List.of(entity)); }
}
