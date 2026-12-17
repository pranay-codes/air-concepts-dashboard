package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleLookup;
import com.airconcepts.dashboard.sync.WorkflowSyncService;
import com.airconcepts.dashboard.sync.WorkflowSyncViews;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class WorkflowSyncEndpointTest {
  @org.springframework.test.context.bean.override.mockito.MockitoBean
  com.airconcepts.dashboard.security.ModulePermissionService explicitModuleGrants;
  @org.junit.jupiter.api.BeforeEach
  void grantModulesForExistingWorkflowFixtures() {
    org.mockito.Mockito.when(explicitModuleGrants.effective(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.READ_WRITE);
  }

  private final UUID entity = UUID.randomUUID();
  private final String subject = UUID.randomUUID().toString();
  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder jwtDecoder;
  @MockitoBean RoleLookup roles;
  @MockitoBean WorkflowSyncService service;
  private String path() { return "/api/v1/entities/" + entity + "/sync"; }
  private String bearer() { return "Bearer " + TestJwts.TOKEN; }
  private void as(Role role) {
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.ofNullable(role));
  }
  private WorkflowSyncViews.Status running() {
    return new WorkflowSyncViews.Status(entity, WorkflowSyncViews.State.RUNNING, true, UUID.randomUUID(), null, null, null,
        List.of(new WorkflowSyncViews.StepResult(WorkflowSyncViews.Step.QUOTES, WorkflowSyncViews.StepState.PENDING, null)));
  }

  @Test void glSync10_startIsAcceptedAndStatusIsNotCached() throws Exception {
    as(Role.DIRECTOR);
    when(service.start(any(), eq(entity))).thenReturn(running());
    when(service.status(any(), eq(entity))).thenReturn(running());
    mvc.perform(post(path()).header("Authorization", bearer()))
        .andExpect(status().isAccepted()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.state").value("RUNNING")).andExpect(jsonPath("$.steps[0].step").value("QUOTES"))
        .andExpect(jsonPath("$.steps[0].code").doesNotExist());
    mvc.perform(get(path()).header("Authorization", bearer()))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.entityId").value(entity.toString()));
  }

  @Test void glSync10_inactiveAndUnauthenticatedUsersReachNothing() throws Exception {
    as(null);
    mvc.perform(get(path()).header("Authorization", bearer())).andExpect(status().isForbidden());
    mvc.perform(post(path()).header("Authorization", bearer())).andExpect(status().isForbidden());
    mvc.perform(get(path())).andExpect(status().isUnauthorized());
    mvc.perform(post(path())).andExpect(status().isUnauthorized());
    verifyNoInteractions(service);
  }

  @Test void glSync10_reportsRefusalsSafely() throws Exception {
    as(Role.STANDARD_USER);
    doThrow(new AccessDeniedException("You cannot sync this entity."))
        .doThrow(new ApiFailure(HttpStatus.TOO_MANY_REQUESTS, "SYNC_RATE_LIMITED", "Wait one minute before syncing again."))
        .when(service).start(any(), eq(entity));
    mvc.perform(post(path()).header("Authorization", bearer())).andExpect(status().isForbidden());
    mvc.perform(post(path()).header("Authorization", bearer()))
        .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("SYNC_RATE_LIMITED"));
  }
}
