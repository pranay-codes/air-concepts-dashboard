package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.security.ModulePermission;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleLookup;
import com.airconcepts.dashboard.sync.WorkflowSyncService;
import com.airconcepts.dashboard.sync.WorkflowSyncViews;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** DEF-087 follow-up: direct API calls to the combined sync pass the security filter only with a sync write grant. */
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class WorkflowSyncAccessEndpointTest {
  private final UUID entity = UUID.randomUUID();
  private final String subject = UUID.randomUUID().toString();
  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder jwtDecoder;
  @MockitoBean RoleLookup roles;
  @MockitoBean WorkflowSyncService service;
  @MockitoBean ModulePermissionService permissions;

  @BeforeEach void noGrants() {
    when(permissions.effective(any(), anyString())).thenReturn(ModulePermission.NO_ACCESS);
    var status = new WorkflowSyncViews.Status(entity, WorkflowSyncViews.State.IDLE, true, null, null, null, null, List.of());
    when(service.start(any(), eq(entity))).thenReturn(status);
    when(service.status(any(), eq(entity))).thenReturn(status);
  }

  private void as(Role role) {
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.of(role));
  }
  private String path() { return "/api/v1/entities/" + entity + "/sync"; }
  private String bearer() { return "Bearer " + TestJwts.TOKEN; }

  @ParameterizedTest
  @CsvSource({"STANDARD_USER,requests", "FINANCIAL_ADMIN,requests", "STANDARD_USER,forecast", "FINANCIAL_ADMIN,forecast"})
  void def087_eitherWriteGrantStartsAndReadsTheSync(Role role, String module) throws Exception {
    as(role);
    when(permissions.effective(any(), eq(module))).thenReturn(ModulePermission.READ_WRITE);
    mvc.perform(post(path()).header("Authorization", bearer())).andExpect(status().isAccepted());
    mvc.perform(get(path()).header("Authorization", bearer())).andExpect(status().isOk());
  }

  @ParameterizedTest
  @EnumSource(value = Role.class, names = {"STANDARD_USER", "FINANCIAL_ADMIN"})
  void def087_readOnlyAndSettingsGrantsAreRefused(Role role) throws Exception {
    as(role);
    when(permissions.effective(any(), eq("requests"))).thenReturn(ModulePermission.READ_ONLY);
    when(permissions.effective(any(), eq("forecast"))).thenReturn(ModulePermission.READ_ONLY);
    when(permissions.effective(any(), eq("settings"))).thenReturn(ModulePermission.READ_WRITE);
    mvc.perform(post(path()).header("Authorization", bearer())).andExpect(status().isForbidden());
    mvc.perform(get(path()).header("Authorization", bearer())).andExpect(status().isForbidden());
    verifyNoInteractions(service);
  }
}
