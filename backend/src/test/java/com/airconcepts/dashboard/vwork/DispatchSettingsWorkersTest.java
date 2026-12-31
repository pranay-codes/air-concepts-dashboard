package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.DispatchSettingsController;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

/** DEF-006: a Director maps an employee to a worker vWork actually offers the entity. */
class DispatchSettingsWorkersTest {
  final UUID entity = UUID.randomUUID();
  final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  final VworkConnectionService connections = mock(VworkConnectionService.class);
  final EntityService entities = mock(EntityService.class);
  final VworkClient client = mock(VworkClient.class);
  final VworkCredential credential = new VworkCredential("synthetic");
  final VworkConnectionService.Access access = new VworkConnectionService.Access("r", credential, client, true);
  final DispatchSettings settings = new DispatchSettings(jdbc, connections, entities, mock(GreenLineSettingsRepository.class));
  final CurrentUser director = new CurrentUser(UUID.randomUUID().toString(), Role.DIRECTOR);

  @BeforeEach void setUp() {
    groups("9");
    when(connections.syncAccess()).thenReturn(access);
    when(client.workers(credential, Set.of("9"))).thenReturn(List.of(new VworkClient.Worker("42", "Alex")));
  }
  void groups(String... ids) { when(jdbc.queryForList(anyString(), eq(String.class), eq(entity))).thenReturn(List.of(ids)); }

  @Test void def006_listsTheWorkersOfTheEntitysOwnGroups() {
    assertThat(settings.availableWorkers(director, entity)).containsExactly(new VworkClient.Worker("42", "Alex"));
    verify(entities).get(director, entity);
  }
  @Test void def006_onlyADirectorMayListWorkers() {
    for (var role : List.of(Role.FINANCIAL_ADMIN, Role.STANDARD_USER))
      assertThatThrownBy(() -> settings.availableWorkers(new CurrentUser(director.subject(), role), entity)).isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(client, connections);
  }
  @Test void def006_anEntityTheDirectorCannotUseIsRefusedBeforeVworkIsRead() {
    when(entities.get(director, entity)).thenThrow(new AccessDeniedException("other entity"));
    assertThatThrownBy(() -> settings.availableWorkers(director, entity)).isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(client, connections);
  }
  @Test void def006_aMissingGroupOrAProviderFailureIsExplained() {
    var failure = new VworkFailure("VWORK_RATE_LIMITED", "limited", 429, 60);
    when(client.workers(any(), any())).thenThrow(failure);
    assertThatThrownBy(() -> settings.availableWorkers(director, entity)).isInstanceOfSatisfying(ApiFailure.class,
        f -> assertThat(f.code()).isEqualTo("VWORK_WORKERS_UNAVAILABLE"));
    verify(connections).recordRateLimit(access, failure);
    groups();
    assertThatThrownBy(() -> settings.availableWorkers(director, entity)).isInstanceOfSatisfying(ApiFailure.class,
        f -> assertThat(f.code()).isEqualTo("VWORK_GROUP_REQUIRED"));
  }
  @Test void def006_savingChecksTheWorkerFirstAndClearingNeedsNoProviderRead() {
    var service = mock(DispatchSettings.class);
    var users = mock(CurrentUserResolver.class);
    when(users.from(any())).thenReturn(director);
    var controller = new DispatchSettingsController(service, users);
    UUID employee = UUID.randomUUID();
    doThrow(new ApiFailure(org.springframework.http.HttpStatus.BAD_REQUEST, "VWORK_WORKER_INVALID", "no")).when(service).requireAvailable(director, entity, "99");
    assertThatThrownBy(() -> controller.save(null, entity, new DispatchSettingsController.WorkerAssignment(employee, "99"))).isInstanceOf(ApiFailure.class);
    verify(service, never()).save(any(), any(), any(), any());
    controller.save(null, entity, new DispatchSettingsController.WorkerAssignment(employee, null));
    verify(service).save(director, entity, employee, null);
    assertThatThrownBy(() -> settings.requireAvailable(director, entity, "99")).isInstanceOfSatisfying(ApiFailure.class,
        f -> assertThat(f.code()).isEqualTo("VWORK_WORKER_INVALID"));
    assertThatCode(() -> settings.requireAvailable(director, entity, "42")).doesNotThrowAnyException();
  }
}
