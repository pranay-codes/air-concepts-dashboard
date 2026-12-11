package com.airconcepts.dashboard.servicerequests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.util.*;
import org.junit.jupiter.api.Test;

/** SR-FR-30: open requests with unpaid invoices keep the invoice read going. */
class ServiceRequestPaymentWatchTest {
  final ServiceRequestRepository repo = mock(ServiceRequestRepository.class);
  final ServiceRequestRefresher refresher = mock(ServiceRequestRefresher.class);
  final ServiceRequestPaymentWatch watch = new ServiceRequestPaymentWatch(repo, refresher);

  @Test void srFr30_asksLocallyAndRecalculatesOnlyThatEntity() {
    var entity = UUID.randomUUID();
    when(repo.awaitingPayment(entity)).thenReturn(true);
    assertThat(watch.awaiting(entity)).isTrue();
    watch.checked(entity);
    verify(refresher).refreshEntities(List.of(entity));
  }
}
