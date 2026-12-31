package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.addresses.AddressLookup;
import com.airconcepts.dashboard.security.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class AddressEndpointTest {
  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder decoder;
  @MockitoBean RoleLookup roles;
  @MockitoBean ModulePermissionService permissions;
  @MockitoBean AddressLookup addresses;
  final String subject = UUID.randomUUID().toString();
  static final String URL = "/api/v1/service-requests/addresses";
  static final String BEARER = "Bearer " + TestJwts.TOKEN;

  private void signIn(Role role, ModulePermission requests) {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.ofNullable(role));
    when(permissions.effective(any(), anyString())).thenReturn(ModulePermission.READ_WRITE);
    when(permissions.effective(any(), eq("requests"))).thenReturn(requests);
  }

  @Test void srAddr04_needsSignInARoleAndRequestsAccess() throws Exception {
    mvc.perform(get(URL).param("search", "12 Queen")).andExpect(status().isUnauthorized());
    signIn(null, ModulePermission.READ_WRITE);
    mvc.perform(get(URL).param("search", "12 Queen").header("Authorization", BEARER)).andExpect(status().isForbidden());
    signIn(Role.STANDARD_USER, ModulePermission.NO_ACCESS);
    mvc.perform(get(URL).param("search", "12 Queen").header("Authorization", BEARER)).andExpect(status().isForbidden());
    verifyNoInteractions(addresses);
  }

  @Test void srAddr01_returnsSuggestions() throws Exception {
    signIn(Role.STANDARD_USER, ModulePermission.READ_ONLY);
    when(addresses.search("12 Queen")).thenReturn(List.of("12 Queen Street, Blenheim"));
    mvc.perform(get(URL).param("search", "12 Queen").header("Authorization", BEARER)).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$[0]").value("12 Queen Street, Blenheim"));
  }
}
