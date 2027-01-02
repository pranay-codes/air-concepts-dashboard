package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermission;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleEquivalentGrants;
import com.airconcepts.dashboard.vworkjobs.ExternalLinks;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.access.AccessDeniedException;

/** DEF-087 follow-up: New Request follows the Service Requests write grant, not the legacy role. */
class ServiceRequestCreateGrantTest {
  private final ServiceRequestRepository repo = mock(ServiceRequestRepository.class);
  private final EntityService entities = mock(EntityService.class);
  private final UUID entity = UUID.randomUUID(), unavailable = UUID.randomUUID(), id = UUID.randomUUID();

  private ServiceRequestService service(Map<String, ModulePermission> grants) {
    return new ServiceRequestService(RoleEquivalentGrants.of(grants), repo, mock(ServiceRequestRefresher.class), entities,
        ExternalLinks.withoutVwork(), Clock.fixed(Instant.parse("2027-01-03T00:00:00Z"), ZoneOffset.UTC));
  }

  private static CurrentUser user(Role role) { return new CurrentUser(UUID.randomUUID().toString(), role); }

  private static ServiceRequestDraft draft(UUID entity) {
    return new ServiceRequestDraft(entity, "Kiwi Cafe", "021 000 000", "1 Queen Street", "No cooling", null, null, null,
        null, null, null, -1);
  }

  @ParameterizedTest
  @EnumSource(value = Role.class, names = {"STANDARD_USER", "FINANCIAL_ADMIN"})
  void def087_aRequestsWriteGrantCreates(Role role) {
    when(entities.get(any(), any())).thenReturn(new Entity(entity, "Services"));
    when(repo.team(entity)).thenReturn(new ServiceRequestRepository.Team(null, null, 3));
    when(repo.nextReference(entity)).thenReturn("SR-0001");
    // Stop at the insert: reading the saved request back is covered by the existing service tests.
    doThrow(new IllegalStateException("inserted")).when(repo)
        .insert(any(), any(), any(), any(), any(), any(), any());

    assertThatThrownBy(() -> service(Map.of("requests", ModulePermission.READ_WRITE)).save(user(role), id, draft(entity)))
        .hasMessage("inserted");
  }

  @ParameterizedTest
  @EnumSource(value = Role.class, names = {"STANDARD_USER", "FINANCIAL_ADMIN"})
  void def087_withoutTheWriteGrantNothingIsCreated(Role role) {
    var readOnly = service(Map.of("requests", ModulePermission.READ_ONLY, "forecast", ModulePermission.READ_WRITE,
        "scheduling", ModulePermission.READ_WRITE));

    assertThatThrownBy(() -> readOnly.save(user(role), id, draft(entity))).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service(Map.of()).save(user(role), id, draft(entity)))
        .isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(repo);
  }

  @ParameterizedTest
  @EnumSource(value = Role.class, names = {"STANDARD_USER", "FINANCIAL_ADMIN"})
  void def087_theWriteGrantDoesNotReachAnUnavailableEntity(Role role) {
    when(entities.get(any(), any())).thenThrow(new AccessDeniedException("Entity unavailable."));

    assertThatThrownBy(() -> service(Map.of("requests", ModulePermission.READ_WRITE))
        .save(user(role), id, draft(unavailable))).isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(repo);
  }
}
