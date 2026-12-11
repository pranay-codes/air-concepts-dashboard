package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestRecordType.*;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/** SR-FR-07, SR-INT-02: what scheduling may do to a request. */
class ServiceRequestScheduleHooksTest {
  final ServiceRequestRepository repo = mock(ServiceRequestRepository.class);
  final ServiceRequestRefresher refresher = mock(ServiceRequestRefresher.class);
  final ServiceRequestScheduleHooks hooks = new ServiceRequestScheduleHooks(repo, refresher);
  final UUID entity = UUID.randomUUID(), request = UUID.randomUUID(), quote = UUID.randomUUID();
  final CurrentUser finance = new CurrentUser(UUID.randomUUID().toString(), Role.FINANCIAL_ADMIN);
  final CurrentUser standard = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);

  void request(UUID owningEntity, String status) {
    var row = mock(ServiceRequestRepository.Row.class);
    when(row.entityId()).thenReturn(owningEntity);
    when(row.closed()).thenReturn("CLOSED".equals(status));
    when(repo.find(request)).thenReturn(Optional.of(row));
  }

  @Test void srInt02_aRequestOfAnotherEntityOrAClosedOneIsRefused() {
    request(UUID.randomUUID(), "NEW");
    assertThatThrownBy(() -> hooks.requireLinkable(finance, entity, request)).hasMessageContaining("unavailable");
    request(entity, "CLOSED");
    assertThatThrownBy(() -> hooks.requireLinkable(finance, entity, request)).hasMessageContaining("closed");
  }

  @Test void srInt07_onlyThoseWhoMayLinkCanScheduleOntoARequest() {
    request(entity, "NEW");
    assertThatThrownBy(() -> hooks.requireLinkable(standard, entity, request)).isInstanceOf(AccessDeniedException.class);
    when(repo.isServiceManager(entity, UUID.fromString(standard.subject()))).thenReturn(true);
    hooks.requireLinkable(standard, entity, request);
  }

  @Test void srFr07_aLinkedQuoteAndItsJobJoinTheRequest() {
    var job = UUID.randomUUID();
    when(repo.record(QUOTE, quote)).thenReturn(Optional.of(
        new ServiceRequestRepository.Linkable(QUOTE, quote, entity, null, null, null, "9001", true)));
    when(repo.jobForQuote(entity, "9001")).thenReturn(Optional.of(
        new ServiceRequestRepository.Linkable(JOB, job, entity, null, null, null, "9001", true)));
    hooks.quoteLinked(finance, entity, request, quote);
    verify(repo).setLink(QUOTE, entity, quote, request);
    verify(repo).setLink(JOB, entity, job, request);
    verify(refresher).refresh(List.of(request));
  }

  @Test void srFr07_aQuoteOnAnotherRequestIsRefused() {
    when(repo.record(QUOTE, quote)).thenReturn(Optional.of(
        new ServiceRequestRepository.Linkable(QUOTE, quote, entity, UUID.randomUUID(), null, null, null, true)));
    assertThatThrownBy(() -> hooks.quoteLinked(finance, entity, request, quote)).hasMessageContaining("another request");
    verify(repo, never()).setLink(any(), any(), any(), any());
  }
}
