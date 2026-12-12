package com.airconcepts.dashboard.scheduling;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.airconcepts.dashboard.entities.*;
import com.airconcepts.dashboard.security.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;

class ScheduleServiceTest {
  final ScheduleRepository repo = mock(ScheduleRepository.class);
  final EntityService entities = mock(EntityService.class);
  final UUID actor = UUID.randomUUID(), entity = UUID.randomUUID(), id = UUID.randomUUID(), contact = UUID.randomUUID();
  final Instant now = Instant.parse("2026-12-10T00:00:00Z");
  final CurrentUser user = new CurrentUser(actor.toString(), Role.STANDARD_USER);
  final ScheduleRequestHooks hooks = mock(ScheduleRequestHooks.class);
  final ScheduleService service = new ScheduleService(repo, entities, Clock.fixed(now, ZoneOffset.UTC), hooks);
  /** A new quoting appointment is linked to a Xero contact, as the form requires when there is no service request. */
  ScheduleDraft draft(String ack) {
    return new ScheduleDraft(entity, "QUOTING", null, "Customer", "021 123", "Auckland", "Visit", "", now.plusSeconds(3600), now.plusSeconds(7200), List.of(actor), actor, -1, ack, contact);
  }
  ScheduleDraft unlinked() {
    return new ScheduleDraft(entity, "QUOTING", null, "Customer", "021 123", "Auckland", "Visit", "", now.plusSeconds(3600), now.plusSeconds(7200), List.of(actor), actor, -1, null);
  }
  ScheduleDraft forRequest(UUID request) {
    return new ScheduleDraft(entity, "QUOTING", null, "Customer", "021 123", "Auckland", "Visit", "", now.plusSeconds(3600), now.plusSeconds(7200), List.of(actor), actor, -1, null, null, request);
  }
  ScheduleEntry appointment(String status) {
    return new ScheduleEntry(id, entity, "A", "QUOTING", null, null, "Customer", "021 123", "Auckland", "Visit", "", now.minusSeconds(7200), now.minusSeconds(3600), List.of(actor), actor, status, null, null, null, null, null, 0, null, null, null,null,null);
  }
  @Test void ac10_newConflictRequiresExactAcknowledgement() {
    when(repo.connected(entity)).thenReturn(true);
    when(repo.employeesValid(List.of(actor),List.of())).thenReturn(true);
    when(entities.list(user)).thenReturn(List.of(new Entity(entity,"A")));
    when(repo.conflicts(any(), any(), any(), any())).thenReturn(List.of(new ScheduleConflict(UUID.randomUUID(), actor, "Worker", "Busy", now, now.plusSeconds(7200), 1)));
    var result = service.save(user, id, draft(null));
    assertThat(result.saved()).isFalse();
    verify(repo, never()).insert(any(), any(), any(), any());
    assertThat(service.save(user,id,draft("obsolete")).saved()).isFalse();
  }
  @Test void srFr12_aNewQuotingAppointmentNeedsAServiceRequestOrAContact() {
    when(repo.connected(entity)).thenReturn(true);
    when(repo.employeesValid(List.of(actor),List.of())).thenReturn(true);
    when(entities.list(user)).thenReturn(List.of(new Entity(entity,"A")));
    assertThatThrownBy(() -> service.save(user, id, unlinked())).hasMessage("Link a service request or a contact.");
    verify(repo, never()).insert(any(), any(), any(), any());
  }
  @Test void srFr12_aServiceRequestAloneIsEnoughAndIsCheckedForThisEntity() {
    var request = UUID.randomUUID();
    when(repo.connected(entity)).thenReturn(true);
    when(repo.employeesValid(List.of(actor),List.of())).thenReturn(true);
    when(entities.list(user)).thenReturn(List.of(new Entity(entity,"A")));
    doThrow(new IllegalStateException("checked")).when(hooks).requireLinkable(user, entity, request);
    assertThatThrownBy(() -> service.save(user, id, forRequest(request))).hasMessage("checked");
    verify(hooks).requireLinkable(user, entity, request);
  }
  @Test void ac04_repeatedCompletionKeepsOneTaskAndNoScheduleTimeEdit() {
    when(repo.find(id)).thenReturn(Optional.of(appointment("SCHEDULED")), Optional.of(appointment("AWAITING_QUOTE")));
    when(repo.connected(entity)).thenReturn(true);
    when(repo.workflow(id, "AWAITING_QUOTE", null, 0)).thenReturn(appointment("AWAITING_QUOTE"));
    service.complete(user,id,0);
    service.complete(user,id,0);
    verify(repo,times(1)).createTask(id, actor);
    verify(repo,never()).update(any(),any(),anyInt());
  }
  @Test void ac05_wrongEntityQuoteIsRejected() {
    when(repo.find(id)).thenReturn(Optional.of(appointment("AWAITING_QUOTE")));
    when(repo.connected(entity)).thenReturn(true);
    when(repo.validQuote(entity,id)).thenReturn(false);
    assertThatThrownBy(() -> service.linkQuote(user,this.id,0,this.id)).hasMessageContaining("same entity");
    verify(repo,never()).closeTask(any(),any());
  }
  @Test void ac14_managementCanRetainInactiveHistoricalAssignees() {
    var prior=appointment("SCHEDULED");var manager=new CurrentUser(actor.toString(),Role.DIRECTOR);
    when(repo.connected(entity)).thenReturn(true);when(repo.find(id)).thenReturn(Optional.of(prior));
    when(repo.employeesValid(List.of(actor),List.of(actor))).thenReturn(true);
    var d=new ScheduleDraft(entity,"QUOTING",null,"Customer","021","Auckland","Visit","History note",prior.startsAt(),prior.endsAt(),List.of(actor),actor,0,null);
    assertThat(service.save(manager,id,d).saved()).isTrue();
    verify(repo).employeesValid(List.of(actor),List.of(actor));
  }
}
