package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.servicerequests.ServiceRequestService;
import com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestDeletion;
import java.util.*;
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
class ServiceRequestDeletionEndpointTest {
  @org.springframework.test.context.bean.override.mockito.MockitoBean
  com.airconcepts.dashboard.security.ModulePermissionService explicitModuleGrants;
  @org.junit.jupiter.api.BeforeEach
  void grantModulesForExistingWorkflowFixtures() {
    org.mockito.Mockito.when(explicitModuleGrants.effective(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.READ_WRITE);
  }

  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder decoder;
  @MockitoBean RoleLookup roles;
  @MockitoBean ServiceRequestService requests;
  final String subject = UUID.randomUUID().toString();
  final UUID id = UUID.randomUUID();
  final String url = "/api/v1/service-requests/" + id;
  static final String BEARER = "Bearer " + TestJwts.TOKEN;

  private void signIn(Role role) {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.ofNullable(role));
  }

  @Test void def010_signedOutAndInactiveUsersCannotDelete() throws Exception {
    mvc.perform(delete(url).param("version", "3")).andExpect(status().isUnauthorized());
    signIn(null);
    mvc.perform(delete(url).param("version", "3").header("Authorization", BEARER)).andExpect(status().isForbidden());
    verifyNoInteractions(requests);
  }

  @Test void def010_deleteReturnsNoContentAndPassesTheVersion() throws Exception {
    signIn(Role.DIRECTOR);
    mvc.perform(delete(url).param("version", "3").header("Authorization", BEARER))
        .andExpect(status().isNoContent()).andExpect(header().string("Cache-Control", "no-store"));
    verify(requests).delete(new CurrentUser(subject, Role.DIRECTOR), id, 3);
  }

  @Test void def010_deleteNeedsAVersion() throws Exception {
    signIn(Role.DIRECTOR);
    mvc.perform(delete(url).header("Authorization", BEARER)).andExpect(status().isBadRequest());
    verifyNoInteractions(requests);
  }

  @Test void def010_refusalsKeepTheirStatusAndCode() throws Exception {
    signIn(Role.STANDARD_USER);
    doThrow(new AccessDeniedException("No.")).when(requests).delete(any(), eq(id), eq(3));
    mvc.perform(delete(url).param("version", "3").header("Authorization", BEARER)).andExpect(status().isForbidden());
    doThrow(new ApiFailure(HttpStatus.CONFLICT, "SERVICE_REQUEST_NOT_DELETABLE", "It has a quote."))
        .when(requests).delete(any(), eq(id), eq(3));
    mvc.perform(delete(url).param("version", "3").header("Authorization", BEARER))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SERVICE_REQUEST_NOT_DELETABLE"));
  }

  @Test void def010_theEligibilityCheckReturnsTheReasons() throws Exception {
    signIn(Role.FINANCIAL_ADMIN);
    when(requests.deletion(any(), eq(id)))
        .thenReturn(new ServiceRequestDeletion("SR-0001", 3, false, List.of("1 vWork job is linked.")));
    mvc.perform(get(url + "/deletion").header("Authorization", BEARER))
        .andExpect(status().isOk()).andExpect(jsonPath("$.deletable").value(false))
        .andExpect(jsonPath("$.blockers[0]").value("1 vWork job is linked."));
  }
}
