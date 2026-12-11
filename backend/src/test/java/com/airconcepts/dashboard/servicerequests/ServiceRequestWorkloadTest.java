package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/** SR-FR-23, 29, AC-SR-15: the Director sees who holds which request, quote follow-up, job and invoice. */
class ServiceRequestWorkloadTest {
  /** Friday 11 December 2026 in Auckland. */
  static final Instant NOW = Instant.parse("2026-12-10T22:00:00Z");
  final ServiceRequestWorkloadRepository work = mock(ServiceRequestWorkloadRepository.class);
  final ServiceRequestRefresher refresher = mock(ServiceRequestRefresher.class);
  final EntityService entities = mock(EntityService.class);
  final ServiceRequestWorkloadService service =
      new ServiceRequestWorkloadService(work, refresher, entities, Clock.fixed(NOW, ZoneOffset.UTC));
  final CurrentUser director = new CurrentUser(UUID.randomUUID().toString(), Role.DIRECTOR);
  final UUID a = UUID.randomUUID(), b = UUID.randomUUID();
  final ServiceRequestPerson jay = new ServiceRequestPerson(UUID.randomUUID(), "Jay", true);
  final ServiceRequestPerson mere = new ServiceRequestPerson(UUID.randomUUID(), "Mere", true);

  ServiceRequestWorkloadRepository.Item item(ServiceRequestTaskKind kind, UUID owner, String sinceDay, String dueDay) {
    return new ServiceRequestWorkloadRepository.Item(kind, UUID.randomUUID(), a, "Services", kind.name(), "Kiwi Cafe",
        "Do it", owner, Instant.parse(sinceDay + "T00:00:00Z"), dueDay == null ? null : LocalDate.parse(dueDay), null, null, null);
  }

  @BeforeEach void setUp() {
    when(entities.list(director)).thenReturn(List.of(new Entity(a, "Services"), new Entity(b, "Commercial")));
    when(work.people()).thenReturn(Map.of(jay.id(), jay, mere.id(), mere));
    when(work.statusCounts(any())).thenReturn(Map.of(ServiceRequestStatus.NEW, 2, ServiceRequestStatus.QUOTE_OUT, 1));
  }

  @Test void srFr29_onlyADirectorMaySeeWorkload() {
    for (var role : new Role[] {Role.FINANCIAL_ADMIN, Role.STANDARD_USER}) {
      assertThatThrownBy(() -> service.get(new CurrentUser(UUID.randomUUID().toString(), role), null))
          .isInstanceOf(AccessDeniedException.class);
    }
    verifyNoInteractions(work, refresher);
  }

  @Test void srFr29_countsEachKindPerPersonAndPutsUnassignedFirst() {
    when(work.items(List.of(a, b), 1001)).thenReturn(List.of(
        item(ServiceRequestTaskKind.REQUEST, jay.id(), "2026-12-09", null),
        item(ServiceRequestTaskKind.QUOTE_FOLLOW_UP, jay.id(), "2026-12-01", "2026-12-10"),
        item(ServiceRequestTaskKind.JOB, mere.id(), "2026-12-09", "2026-12-11"),
        item(ServiceRequestTaskKind.INVOICE, null, "2026-12-09", null)));

    var result = service.get(director, null);

    assertThat(result.people()).extracting(p -> p.person() == null ? "Unassigned" : p.person().name())
        .containsExactly("Unassigned", "Jay", "Mere");
    var theirs = result.people().get(1);
    assertThat(List.of(theirs.requests(), theirs.quotes(), theirs.jobs(), theirs.invoices(), theirs.overdue()))
        .containsExactly(1, 1, 0, 0, 1);
    // Overdue work is listed first.
    assertThat(theirs.tasks()).extracting(ServiceRequestTask::kind)
        .containsExactly(ServiceRequestTaskKind.QUOTE_FOLLOW_UP, ServiceRequestTaskKind.REQUEST);
    assertThat(theirs.tasks().getFirst().ageDays()).isEqualTo(10);
    assertThat(result.unassigned()).isEqualTo(1);
    assertThat(result.overdue()).isEqualTo(1);
    assertThat(result.open()).isEqualTo(3);
    assertThat(result.byStatus()).extracting(ServiceRequestStatusCount::status)
        .containsExactly(ServiceRequestStatus.NEW, ServiceRequestStatus.QUOTE_OUT);
    assertThat(result.truncated()).isFalse();
  }

  @Test void srFr29_workDueTodayIsNotYetOverdue() {
    when(work.items(any(), org.mockito.ArgumentMatchers.anyInt()))
        .thenReturn(List.of(item(ServiceRequestTaskKind.JOB, jay.id(), "2026-12-09", "2026-12-11")));
    assertThat(service.get(director, null).overdue()).isZero();
  }

  @Test void srFr29_aLongListIsCutAndSaysSo() {
    var many = Collections.nCopies(1001, item(ServiceRequestTaskKind.REQUEST, jay.id(), "2026-12-09", null));
    when(work.items(List.of(a, b), 1001)).thenReturn(many);
    var result = service.get(director, null);
    assertThat(result.truncated()).isTrue();
    assertThat(result.people().getFirst().tasks()).hasSize(1000);
  }

  @Test void srInt03_oneEntityIsCheckedAndOnlyItIsRead() {
    when(entities.get(director, a)).thenReturn(new Entity(a, "Services"));
    service.get(director, a);
    verify(refresher).refreshEntities(List.of(a));
    verify(work).items(List.of(a), 1001);
    verify(entities, never()).list(any());
  }

  @Test void srInt03_anUnavailableEntityReturnsNothing() {
    when(entities.get(director, a)).thenThrow(new AccessDeniedException("no"));
    assertThatThrownBy(() -> service.get(director, a)).isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(work);
  }
}
