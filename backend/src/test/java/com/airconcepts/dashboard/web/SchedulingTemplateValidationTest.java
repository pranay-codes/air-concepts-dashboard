package com.airconcepts.dashboard.web;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.scheduling.*;
import com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.vwork.VworkConnectionService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class SchedulingTemplateValidationTest {
  final CurrentUserResolver users = mock(CurrentUserResolver.class);
  final ScheduleService service = mock(ScheduleService.class);
  final VworkConnectionService vwork = mock(VworkConnectionService.class);
  final ModulePermissionService permissions = mock(ModulePermissionService.class);
  final SchedulingController controller = new SchedulingController(users, service, mock(VworkSchedulePush.class), vwork, permissions,
      mock(com.airconcepts.dashboard.servicerequests.QuotePreparationService.class), mock(ScheduledJobCreator.class));
  final Jwt jwt = mock(Jwt.class);
  final UUID id = UUID.randomUUID(), entity = UUID.randomUUID();
  final CurrentUser user = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);

  @Test void def005_missingChoiceAllowsManualRecoveryWhenTemplatesAreUnavailable() {
    when(users.from(jwt)).thenReturn(user);
    var entry = mock(ScheduleEntry.class);
    when(permissions.effective(eq(user), anyString())).thenReturn(ModulePermission.READ_WRITE);
    when(entry.forRole(any())).thenReturn(entry);
    when(entry.forModules(anyBoolean(), anyBoolean(), anyBoolean())).thenReturn(entry);
    when(entry.serviceRequestId()).thenReturn(UUID.randomUUID());
    when(entry.status()).thenReturn("SCHEDULED");
    when(service.get(user, id)).thenReturn(entry);
    when(service.complete(user, id, 0, "QUOTE_NEEDED", "Leak", false, null, null)).thenReturn(entry);
    controller.complete(jwt, id, new ScheduleAction(0, null, "QUOTE_NEEDED", "Leak", false, null));
    verify(service).complete(user, id, 0, "QUOTE_NEEDED", "Leak", false, null, null);
    verify(permissions, never()).require(user, "quotes", true);
    verifyNoInteractions(vwork);
  }

  @Test void def005_unavailableTemplateCannotBeStored() {
    when(users.from(jwt)).thenReturn(user);
    var entry = mock(ScheduleEntry.class);
    when(entry.entityId()).thenReturn(entity);
    when(service.get(user, id)).thenReturn(entry);
    when(service.vworkTemplates(eq(user), eq(entity), any())).thenReturn(List.of(new ScheduleVworkTemplate("101", "Install", false)));
    assertThatThrownBy(() -> controller.complete(jwt, id, new ScheduleAction(0, null, "QUOTE_NEEDED", "Leak", false, "999")))
        .isInstanceOf(ApiFailure.class).hasMessageContaining("available vWork job type");
    verify(service, never()).complete(any(), any(), anyInt(), any(), any(), anyBoolean(), any(), any());
  }

  @Test void qp02_aVisitWithoutARequestStillNeedsQuotesWrite() {
    when(users.from(jwt)).thenReturn(user);
    when(service.get(user, id)).thenReturn(mock(ScheduleEntry.class));
    doThrow(new org.springframework.security.access.AccessDeniedException("denied")).when(permissions).require(user, "quotes", true);
    assertThatThrownBy(() -> controller.complete(jwt, id, new ScheduleAction(0, null, "QUOTE_NEEDED", "Leak", false, null)))
        .hasMessage("denied");
    verify(service, never()).complete(any(), any(), anyInt(), any(), any(), anyBoolean(), any(), any());
  }
}
