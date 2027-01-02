package com.airconcepts.dashboard.web;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityRepository;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleLookup;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EntityEndpointTest {
  @org.springframework.test.context.bean.override.mockito.MockitoBean
  com.airconcepts.dashboard.security.ModulePermissionService explicitModuleGrants;
  @org.junit.jupiter.api.BeforeEach
  void grantModulesForExistingWorkflowFixtures() {
    org.mockito.Mockito.when(explicitModuleGrants.effective(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.READ_WRITE);
  }

  private static final String SUBJECT = UUID.randomUUID().toString();
  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder jwtDecoder;
  @MockitoBean RoleLookup roles;
  @MockitoBean EntityRepository entities;

  private void as(Role role) {
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(SUBJECT));
    when(roles.findRole(SUBJECT)).thenReturn(Optional.ofNullable(role));
  }

  @Test
  void frUc15_12_30_allActiveRolesCanListZeroOrMoreThanThreeEntities() throws Exception {
    var four = List.of(new Entity(UUID.randomUUID(), "One"), new Entity(UUID.randomUUID(), "Two"),
        new Entity(UUID.randomUUID(), "Three"), new Entity(UUID.randomUUID(), "Additional"));
    when(entities.findAll()).thenReturn(List.of(), four);
    as(Role.STANDARD_USER);
    mvc.perform(get("/api/v1/entities").header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(get("/api/v1/entities").header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4))
        .andExpect(jsonPath("$[3].displayName").value("Additional"));
  }

  @Test
  void frUc15_01_directorCanCreateEntityAndReceivesLocation() throws Exception {
    as(Role.DIRECTOR);
    var id = UUID.randomUUID();
    when(entities.create("New business")).thenReturn(new Entity(id, "New business"));
    mvc.perform(post("/api/v1/entities").header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"  New business  \"}"))
        .andExpect(status().isCreated()).andExpect(header().string("Location", "/api/v1/entities/" + id))
        .andExpect(jsonPath("$.id").value(id.toString()));
    verify(entities).create("New business");
  }

  @Test
  void frUc15_01_otherRolesCannotCreateEvenWithValidJwt() throws Exception {
    for (var role : List.of(Role.STANDARD_USER, Role.FINANCIAL_ADMIN)) {
      as(role);
      mvc.perform(post("/api/v1/entities").header("Authorization", "Bearer " + TestJwts.TOKEN)
          .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"New\"}"))
          .andExpect(status().isForbidden());
    }
    verifyNoInteractions(entities);
  }

  @Test
  void frUc15_18_inactiveAndUnknownUsersCannotReadEntities() throws Exception {
    as(null);
    mvc.perform(get("/api/v1/entities").header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isForbidden());
    verifyNoInteractions(entities);
  }

  @Test
  void frUc15_30_entityDetailChecksExistenceAndUsesStableUuid() throws Exception {
    as(Role.FINANCIAL_ADMIN);
    var id = UUID.randomUUID();
    when(entities.findById(id)).thenReturn(Optional.of(new Entity(id, "New entity")), Optional.empty());
    mvc.perform(get("/api/v1/entities/" + id).header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.id").value(id.toString()));
    mvc.perform(get("/api/v1/entities/" + id).header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isNotFound());
  }

  @Test
  void frUc15_01_18_noBearerCannotListOrCreate() throws Exception {
    mvc.perform(get("/api/v1/entities")).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/v1/entities").contentType(MediaType.APPLICATION_JSON)
        .content("{\"displayName\":\"New\"}")).andExpect(status().isUnauthorized());
    verifyNoInteractions(entities);
  }

  @Test
  void frUc15_02_invalidDisplayNameNeverReachesRepository() throws Exception {
    as(Role.DIRECTOR);
    for (String name : List.of("", " ", "a".repeat(161))) {
      mvc.perform(post("/api/v1/entities").header("Authorization", "Bearer " + TestJwts.TOKEN)
          .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"" + name + "\"}"))
          .andExpect(status().isBadRequest());
    }
    verifyNoInteractions(entities);
  }

  @Test
  void frUc15_01_directorCanRenameAnEntityAndNameIsStripped() throws Exception {
    as(Role.DIRECTOR);
    var id = UUID.randomUUID();
    when(entities.rename(id, "Renamed")).thenReturn(Optional.of(new Entity(id, "Renamed")));
    mvc.perform(patch("/api/v1/entities/" + id).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"  Renamed  \"}"))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.displayName").value("Renamed"));
    verify(entities).rename(id, "Renamed");
  }

  @Test
  void frUc15_01_renameOfUnknownOrArchivedEntityIsNotFound() throws Exception {
    as(Role.DIRECTOR);
    var id = UUID.randomUUID();
    when(entities.rename(id, "Name")).thenReturn(Optional.empty());
    mvc.perform(patch("/api/v1/entities/" + id).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Name\"}"))
        .andExpect(status().isNotFound());
  }

  @Test
  void frUc15_01_otherRolesCannotRenameOrArchive() throws Exception {
    var id = UUID.randomUUID();
    for (var role : List.of(Role.STANDARD_USER, Role.FINANCIAL_ADMIN)) {
      as(role);
      mvc.perform(patch("/api/v1/entities/" + id).header("Authorization", "Bearer " + TestJwts.TOKEN)
          .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Name\"}"))
          .andExpect(status().isForbidden());
      mvc.perform(post("/api/v1/entities/" + id + "/archive").header("Authorization", "Bearer " + TestJwts.TOKEN))
          .andExpect(status().isForbidden());
    }
    verifyNoInteractions(entities);
  }

  @Test
  void frUc15_02_invalidRenameNeverReachesRepository() throws Exception {
    as(Role.DIRECTOR);
    var id = UUID.randomUUID();
    for (String name : List.of("", " ", "a".repeat(161))) {
      mvc.perform(patch("/api/v1/entities/" + id).header("Authorization", "Bearer " + TestJwts.TOKEN)
          .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"" + name + "\"}"))
          .andExpect(status().isBadRequest());
    }
    verifyNoInteractions(entities);
  }

  @Test
  void frUc15_01_directorArchivesEntityAndRepeatedArchiveSucceeds() throws Exception {
    as(Role.DIRECTOR);
    var active = UUID.randomUUID();
    var archived = UUID.randomUUID();
    when(entities.archive(active)).thenReturn(true);
    when(entities.archive(archived)).thenReturn(false);
    when(entities.exists(archived)).thenReturn(true);
    mvc.perform(post("/api/v1/entities/" + active + "/archive").header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isNoContent());
    mvc.perform(post("/api/v1/entities/" + archived + "/archive").header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isNoContent());
    verify(entities).archive(active);
  }

  private org.springframework.test.web.servlet.ResultActions putColour(UUID id, String body) throws Exception {
    return mvc.perform(put("/api/v1/entities/" + id + "/calendar-colour")
        .header("Authorization", "Bearer " + TestJwts.TOKEN).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  @Test
  void schedCal03_directorSetsAndClearsACalendarColour() throws Exception {
    as(Role.DIRECTOR);
    var id = UUID.randomUUID();
    when(entities.setCalendarColour(id, "#ab12ef")).thenReturn(Optional.of(new Entity(id, "One", "#ab12ef")));
    when(entities.setCalendarColour(id, null)).thenReturn(Optional.of(new Entity(id, "One")));
    putColour(id, "{\"colour\":\"#AB12EF\"}").andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.calendarColour").value("#ab12ef"));
    putColour(id, "{\"colour\":null}").andExpect(status().isOk())
        .andExpect(jsonPath("$.calendarColour").value(org.hamcrest.Matchers.nullValue()));
    verify(entities).setCalendarColour(id, "#ab12ef");
    verify(entities).setCalendarColour(id, null);
  }

  @Test
  void schedCal03_otherRolesCannotSetACalendarColour() throws Exception {
    for (var role : List.of(Role.STANDARD_USER, Role.FINANCIAL_ADMIN)) {
      as(role);
      putColour(UUID.randomUUID(), "{\"colour\":\"#000000\"}").andExpect(status().isForbidden());
    }
    verifyNoInteractions(entities);
  }

  @Test
  void schedCal03_invalidColourNeverReachesRepository() throws Exception {
    as(Role.DIRECTOR);
    for (String value : List.of("\"\"", "\"red\"", "\"#fff\"", "\"245e9b\"", "\"#12345g\"", "\"#1234567\"")) {
      putColour(UUID.randomUUID(), "{\"colour\":" + value + "}").andExpect(status().isBadRequest());
    }
    verifyNoInteractions(entities);
  }

  @Test
  void schedCal03_colourOfUnknownOrArchivedEntityIsNotFound() throws Exception {
    as(Role.DIRECTOR);
    var id = UUID.randomUUID();
    when(entities.setCalendarColour(id, "#000000")).thenReturn(Optional.empty());
    putColour(id, "{\"colour\":\"#000000\"}").andExpect(status().isNotFound());
  }

  @Test
  void schedCal03_listCarriesTheSavedColour() throws Exception {
    as(Role.STANDARD_USER);
    when(entities.findAll()).thenReturn(List.of(new Entity(UUID.randomUUID(), "One", "#245e9b")));
    mvc.perform(get("/api/v1/entities").header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].calendarColour").value("#245e9b"));
  }

  @Test
  void frUc15_01_archiveOfUnknownEntityIsNotFound() throws Exception {
    as(Role.DIRECTOR);
    var unknown = UUID.randomUUID();
    when(entities.archive(unknown)).thenReturn(false);
    when(entities.exists(unknown)).thenReturn(false);
    mvc.perform(post("/api/v1/entities/" + unknown + "/archive").header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isNotFound());
  }
}
