package com.airconcepts.dashboard.web;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.servicerequests.*;
import com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import java.util.UUID;
import java.util.List;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
class ServiceRequestModuleAccessTest {
  @Test void def087_crossModuleChoicesAndLinksRequireTheRecordModule() {
    var users = mock(CurrentUserResolver.class);
    var requests = mock(ServiceRequestService.class);
    var permissions = mock(ModulePermissionService.class);
    var controller = new ServiceRequestController(users, requests, mock(ServiceRequestSettingsService.class),
        mock(ServiceRequestContactService.class), mock(ServiceRequestWorkloadService.class), permissions, mock(ServiceRequestQuoteService.class),
        mock(com.airconcepts.dashboard.servicerequests.QuotePreparationService.class));
    var jwt = mock(Jwt.class);
    var user = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);
    when(users.from(jwt)).thenReturn(user);
    for (var type : ServiceRequestRecordType.values()) {
      var module = switch (type) { case APPOINTMENT -> "scheduling"; case QUOTE -> "quotes"; case JOB -> "vwork_jobs"; };
      doThrow(new AccessDeniedException("denied")).when(permissions).require(user, module, false);
      var id = UUID.randomUUID();
      var action = new ServiceRequestLinkAction(0, type, id);
      assertThrows(AccessDeniedException.class, () -> controller.choices(jwt, id, type, ""));
      assertThrows(AccessDeniedException.class, () -> controller.recordLink(jwt, id, type, id.toString()));
      assertThrows(AccessDeniedException.class, () -> controller.link(jwt, id, action));
      assertThrows(AccessDeniedException.class, () -> controller.unlink(jwt, id, action));
    }
    verifyNoInteractions(requests);
  }
  @Test void def087_timelineExcludesRecordsFromInaccessibleModules() {
    var users = mock(CurrentUserResolver.class);
    var requests = mock(ServiceRequestService.class);
    var permissions = mock(ModulePermissionService.class);
    var controller = new ServiceRequestController(users, requests, mock(ServiceRequestSettingsService.class),
        mock(ServiceRequestContactService.class), mock(ServiceRequestWorkloadService.class), permissions, mock(ServiceRequestQuoteService.class),
        mock(com.airconcepts.dashboard.servicerequests.QuotePreparationService.class));
    var jwt = mock(Jwt.class);
    var user = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);
    var id = UUID.randomUUID();
    when(users.from(jwt)).thenReturn(user);
    when(permissions.effective(eq(user), anyString())).thenReturn(ModulePermission.NO_ACCESS);
    when(requests.timeline(user, id)).thenReturn(new ServiceRequestTimeline(List.of(
        new ServiceRequestTimelineEntry(Instant.EPOCH, "REQUEST", "CREATED", "A", "SR"),
        new ServiceRequestTimelineEntry(Instant.EPOCH, "QUOTE", "UPDATED", "A", "Q"),
        new ServiceRequestTimelineEntry(Instant.EPOCH, "JOB", "UPDATED", "A", "J"),
        new ServiceRequestTimelineEntry(Instant.EPOCH, "APPOINTMENT", "UPDATED", "A", "V")), false));
    var result = controller.timeline(jwt, id).getBody();
    assertEquals(List.of("REQUEST"), result.items().stream().map(ServiceRequestTimelineEntry::recordType).toList());
  }
}
