package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/** GL-COMPLETE-01: Directors map vWork groups to entities. */
class VworkGroupsServiceTest {
  private final VworkGroupsRepository groups = mock(VworkGroupsRepository.class);
  private final GreenLineSettingsRepository settings = mock(GreenLineSettingsRepository.class);
  private final VworkConnectionService connections = mock(VworkConnectionService.class);
  private final VworkClient client = mock(VworkClient.class);
  private final VworkGroupsService service = new VworkGroupsService(groups, settings, connections);
  private final UUID entity = UUID.randomUUID(), other = UUID.randomUUID(), actor = UUID.randomUUID();
  private final CurrentUser director = new CurrentUser(actor.toString(), Role.DIRECTOR);
  private final VworkGroupsRepository.Group hotas = new VworkGroupsRepository.Group("101", "HotAS Heat Pumps");

  @BeforeEach void setup() {
    when(settings.lockActor(actor)).thenReturn(Optional.of(Role.DIRECTOR));
    when(settings.lockEntity(entity)).thenReturn(true);
    when(groups.read(entity)).thenReturn(List.of(hotas));
  }

  @Test void gl_complete_01_directorSavesUnderTheSharedAssignmentLock() {
    assertThat(service.save(director, entity, List.of(hotas))).containsExactly(hotas);
    var order = inOrder(settings, groups);
    order.verify(settings).lockActor(actor);
    order.verify(groups).lockAssignments();
    order.verify(settings).lockEntity(entity);
    order.verify(groups).replace(entity, actor, List.of(hotas));
  }

  @Test void gl_complete_01_emptyListClearsTheMapping() {
    service.save(director, entity, List.of());
    verify(groups).replace(entity, actor, List.of());
  }

  @Test void gl_complete_01_rejectsDuplicateNonNumericAndOversizedInput() {
    var many = new ArrayList<VworkGroupsRepository.Group>();
    for (int i = 0; i < 21; i++) many.add(new VworkGroupsRepository.Group(String.valueOf(i), "G" + i));
    for (var input : List.of(List.of(hotas, hotas), List.of(new VworkGroupsRepository.Group("abc", "A")),
        List.of(new VworkGroupsRepository.Group("1", "x".repeat(161))), many)) {
      assertThatThrownBy(() -> service.save(director, entity, input)).isInstanceOfSatisfying(ApiFailure.class,
          failure -> assertThat(failure.code()).isEqualTo("VWORK_GROUPS_INVALID"));
    }
    verifyNoInteractions(groups);
  }

  @Test void gl_complete_01_onlyActiveDirectorsChangeTheMapping() {
    var admin = new CurrentUser(actor.toString(), Role.FINANCIAL_ADMIN);
    assertThatThrownBy(() -> service.save(admin, entity, List.of(hotas))).isInstanceOf(AccessDeniedException.class);
    when(settings.lockActor(actor)).thenReturn(Optional.of(Role.STANDARD_USER));
    assertThatThrownBy(() -> service.save(director, entity, List.of(hotas))).isInstanceOf(AccessDeniedException.class);
    verify(groups, never()).replace(any(), any(), any());
  }

  @Test void gl_complete_01_allRolesReadAnExistingEntitysMapping() {
    when(settings.entityExists(entity)).thenReturn(true);
    assertThat(service.get(new CurrentUser(actor.toString(), Role.STANDARD_USER), entity)).containsExactly(hotas);
    when(settings.entityExists(other)).thenReturn(false);
    assertThatThrownBy(() -> service.get(director, other)).isInstanceOf(ApiFailure.class);
  }

  @Test void gl_complete_01_directorSeesProviderGroupsWithCurrentOwners() {
    var credential = new VworkCredential("synthetic");
    when(connections.systemAccess()).thenReturn(new VworkConnectionService.Access("r", credential, client, false));
    when(client.groups(credential)).thenReturn(List.of(new VworkClient.Group("101", "HotAS Heat Pumps"), new VworkClient.Group("201", "Services")));
    when(groups.owners()).thenReturn(Map.of("101", entity));
    assertThat(service.available(director)).containsExactly(
        new VworkGroupsService.Available("101", "HotAS Heat Pumps", entity),
        new VworkGroupsService.Available("201", "Services", null));
    assertThatThrownBy(() -> service.available(new CurrentUser(actor.toString(), Role.FINANCIAL_ADMIN)))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test void gl_complete_01_providerFailureIsReportedWithoutDetail() {
    var credential = new VworkCredential("synthetic");
    when(connections.systemAccess()).thenReturn(new VworkConnectionService.Access("r", credential, client, false));
    when(client.groups(credential)).thenThrow(new VworkFailure("VWORK_UNAVAILABLE", "private detail", 0, null));
    assertThatThrownBy(() -> service.available(director)).isInstanceOfSatisfying(ApiFailure.class, failure -> {
      assertThat(failure.code()).isEqualTo("VWORK_GROUPS_UNAVAILABLE");
      assertThat(failure.getMessage()).doesNotContain("private");
    });
  }
}
