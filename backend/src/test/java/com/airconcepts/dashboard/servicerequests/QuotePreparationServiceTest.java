package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.scheduling.QuotePreparationRepository;
import com.airconcepts.dashboard.scheduling.ScheduleService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** QP-03: saved quote details are scoped to their request and never overwrite a newer save. */
class QuotePreparationServiceTest {
  final QuotePreparationRepository preparations = mock(QuotePreparationRepository.class);
  final ServiceRequestRepository requests = mock(ServiceRequestRepository.class);
  final QuotePreparationService service = new QuotePreparationService(preparations, requests, mock(EntityService.class),
      mock(ScheduleService.class));
  final UUID entity = UUID.randomUUID(), request = UUID.randomUUID(), visit = UUID.randomUUID();
  final CurrentUser user = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);
  final ServiceRequestRepository.Row row = mock(ServiceRequestRepository.Row.class);
  final QuotePreparationSave body = new QuotePreparationSave(0, List.of(new QuoteLineDraft("Heat pump", null, null)));

  @BeforeEach void ready() {
    when(row.entityId()).thenReturn(entity);
    when(requests.find(request)).thenReturn(Optional.of(row));
    when(preparations.forRequest(entity, request))
        .thenReturn(List.of(new QuotePreparation(visit, Instant.EPOCH, List.of(), 0, Instant.EPOCH)));
  }

  @Test void qp03_aVisitThatIsNotOnTheRequestCannotBeWritten() {
    assertThatThrownBy(() -> service.saveForRequest(user, request, UUID.randomUUID(), body)).hasMessageContaining("unavailable");
    verify(preparations, never()).save(any(), any(), any(), anyInt(), any(), any());
  }

  @Test void qp03_aStaleSaveIsAConflict() {
    assertThatThrownBy(() -> service.saveForRequest(user, request, visit, body)).hasMessageContaining("changed");
  }

  @Test void qp03_aClosedRequestIsReadOnly() {
    when(row.closed()).thenReturn(true);
    assertThatThrownBy(() -> service.saveForRequest(user, request, visit, body)).hasMessageContaining("closed");
    verify(preparations, never()).save(any(), any(), any(), anyInt(), any(), any());
  }

  @Test void qv05_detailsAreLockedOnceTheRequestHasAQuote() {
    when(preparations.forRequest(entity, request)).thenReturn(List.of(new QuotePreparation(visit, Instant.EPOCH, List.of(), 0,
        Instant.EPOCH, true, UUID.randomUUID(), "QU-1")));
    assertThatThrownBy(() -> service.saveForRequest(user, request, visit, body)).hasMessageContaining("has a quote");
    verify(preparations, never()).save(any(), any(), any(), anyInt(), any(), any());
  }
}
