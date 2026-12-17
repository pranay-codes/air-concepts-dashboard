package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleLookup;
import com.airconcepts.dashboard.vwork.VworkGroupsRepository.Group;
import com.airconcepts.dashboard.vwork.VworkGroupsService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** GL-COMPLETE-01: group mapping endpoints. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VworkGroupsEndpointTest {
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
  @MockitoBean JwtDecoder decoder;
  @MockitoBean RoleLookup roles;
  @MockitoBean VworkGroupsService service;
  private String path() { return "/api/v1/entities/" + entity + "/vwork-groups"; }
  private void as(Role role) {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.ofNullable(role));
  }
  private static String body() { return "{\"groups\":[{\"groupId\":\"101\",\"name\":\"HotAS Heat Pumps\"}]}"; }

  @Test void gl_complete_01_directorSavesAndListsGroups() throws Exception {
    as(Role.DIRECTOR);
    var items = List.of(new Group("101", "HotAS Heat Pumps"));
    when(service.save(any(), eq(entity), eq(items))).thenReturn(items);
    mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$[0].groupId").value("101")).andExpect(jsonPath("$[0].name").value("HotAS Heat Pumps"));
    when(service.available(any())).thenReturn(List.of(new VworkGroupsService.Available("101", "HotAS Heat Pumps", entity)));
    mvc.perform(get("/api/v1/vwork/groups").header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].entityId").value(entity.toString()));
  }

  @Test void gl_complete_01_otherRolesReadButCannotWriteOrListProviderGroups() throws Exception {
    when(service.get(any(), eq(entity))).thenReturn(List.of(new Group("101", "HotAS Heat Pumps")));
    for (var role : new Role[]{Role.FINANCIAL_ADMIN, Role.STANDARD_USER}) {
      as(role);
      mvc.perform(get(path()).header("Authorization", "Bearer " + TestJwts.TOKEN))
          .andExpect(status().isOk()).andExpect(jsonPath("$[0].groupId").value("101"));
      mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
          .contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isForbidden());
      mvc.perform(get("/api/v1/vwork/groups").header("Authorization", "Bearer " + TestJwts.TOKEN)).andExpect(status().isForbidden());
    }
    verify(service, never()).save(any(), any(), any());
    verify(service, never()).available(any());
    mvc.perform(get(path())).andExpect(status().isUnauthorized());
  }

  @Test void gl_complete_01_groupInUseIsAConflict() throws Exception {
    as(Role.DIRECTOR);
    when(service.save(any(), eq(entity), any())).thenThrow(new ApiFailure(HttpStatus.CONFLICT, "VWORK_GROUP_IN_USE", "Group in use."));
    mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content(body()))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VWORK_GROUP_IN_USE"));
    clearInvocations(service);
    mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content("{\"groups\":[{\"name\":\"No id\"}]}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(service);
  }
}
