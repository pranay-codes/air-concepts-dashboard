package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleLookup;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository.Settings;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsService;
import java.util.Optional;
import java.util.UUID;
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
class GreenLineSettingsEndpointTest {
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
  @MockitoBean GreenLineSettingsService settings;

  private void as(Role role) {
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.ofNullable(role));
  }
  private String path() { return "/api/v1/entities/" + entity + "/green-line/settings"; }
  private String body(int threshold) {
    return "{\"enabled\":true,\"lateThresholdWorkingDays\":" + threshold + ",\"backfillDays\":90}";
  }

  @Test void gl08_directorReadsFullSettingsAndSavesWithNoStore() throws Exception {
    as(Role.DIRECTOR);
    var data = new Settings(entity, true, UUID.randomUUID(), UUID.randomUUID(), 2, 90);
    when(settings.get(any(), eq(entity))).thenReturn(data);
    when(settings.save(any(), any())).thenAnswer(call -> call.getArgument(1));
    mvc.perform(get(path()).header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.defaultOwnerId").value(data.defaultOwnerId().toString()))
        .andExpect(jsonPath("$.lateThresholdWorkingDays").value(2));
    mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content(body(2)))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.entityId").value(entity.toString()));
    verify(settings).save(any(), eq(new Settings(entity, true, null, null, 2, 90, null, null, null, null, null)));
  }

  @Test void gl09_otherActiveRolesSeeOnlyEnabledAndCannotWrite() throws Exception {
    var data = new Settings(entity, true, UUID.randomUUID(), UUID.randomUUID(), 2, 90);
    when(settings.get(any(), eq(entity))).thenReturn(data);
    for (var role : new Role[]{Role.FINANCIAL_ADMIN, Role.STANDARD_USER}) {
      as(role);
      mvc.perform(get(path()).header("Authorization", "Bearer " + TestJwts.TOKEN))
          .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true))
          .andExpect(jsonPath("$.defaultOwnerId").doesNotExist())
          .andExpect(jsonPath("$.serviceManagerId").doesNotExist())
          .andExpect(jsonPath("$.lateThresholdWorkingDays").doesNotExist())
          .andExpect(jsonPath("$.invoiceRecheckMinutes").doesNotExist())
          .andExpect(jsonPath("$.autoDraftInvoiceEnabled").doesNotExist());
      mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
          .contentType(MediaType.APPLICATION_JSON).content(body(2))).andExpect(status().isForbidden());
    }
    verify(settings, never()).save(any(), any());
  }

  @Test void glAutoSync01_acceptsOneMinuteAndRejectsZero() throws Exception {
    as(Role.DIRECTOR);
    when(settings.save(any(), any())).thenAnswer(call -> call.getArgument(1));
    var prefix = "{\"enabled\":true,\"lateThresholdWorkingDays\":2,\"backfillDays\":90,\"automaticSyncEnabled\":true,\"automaticSyncIntervalMinutes\":";
    mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content(prefix + "1}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.automaticSyncIntervalMinutes").value(1));
    mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content(prefix + "0}"))
        .andExpect(status().isBadRequest());
    verify(settings, times(1)).save(any(), any());
  }

  @Test void glXb01_acceptsTheRecheckLimitsAndRejectsValuesOutsideThem() throws Exception {
    as(Role.DIRECTOR);
    when(settings.save(any(), any())).thenAnswer(call -> call.getArgument(1));
    var prefix = "{\"enabled\":true,\"lateThresholdWorkingDays\":2,\"backfillDays\":90,\"invoiceRecheckMinutes\":";
    mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content(prefix + "5}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.invoiceRecheckMinutes").value(5));
    for (var minutes : new String[]{"4}", "1441}"}) {
      mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
          .contentType(MediaType.APPLICATION_JSON).content(prefix + minutes)).andExpect(status().isBadRequest());
    }
    verify(settings, times(1)).save(any(), any());
  }

  @Test void quoteUer05_directorCanSetRetentionAndInvalidValuesAreRejected() throws Exception {
    as(Role.DIRECTOR);
    when(settings.save(any(), any())).thenAnswer(call -> call.getArgument(1));
    var prefix = "{\"enabled\":true,\"lateThresholdWorkingDays\":2,\"backfillDays\":90,\"quoteRetentionDays\":";
    mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
        .contentType(MediaType.APPLICATION_JSON).content(prefix + "120}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.quoteRetentionDays").value(120));
    for (var days : new String[]{"0}", "3651}"}) {
      mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
          .contentType(MediaType.APPLICATION_JSON).content(prefix + days)).andExpect(status().isBadRequest());
    }
    verify(settings, times(1)).save(any(), any());
  }

  @Test void glvj12_ac5_aDirectorReadsAndChangesAutomaticDraftInvoices() throws Exception {
    as(Role.DIRECTOR);
    when(settings.get(any(), eq(entity))).thenReturn(Settings.defaults(entity));
    when(settings.save(any(), any())).thenAnswer(call -> call.getArgument(1));
    mvc.perform(get(path()).header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(jsonPath("$.autoDraftInvoiceEnabled").value(true));
    mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN).contentType(MediaType.APPLICATION_JSON)
        .content("{\"enabled\":true,\"lateThresholdWorkingDays\":2,\"backfillDays\":90,\"autoDraftInvoiceEnabled\":false}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.autoDraftInvoiceEnabled").value(false));
    verify(settings).save(any(), eq(new Settings(entity, true, null, null, 2, 90, null, null, null, false, null)));
  }

  @Test void gl11_invalidThresholdAndMissingFieldsAreBadRequests() throws Exception {
    as(Role.DIRECTOR);
    for (var content : new String[]{body(0), body(31), "{\"enabled\":true}"}) {
      mvc.perform(put(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)
          .contentType(MediaType.APPLICATION_JSON).content(content)).andExpect(status().isBadRequest());
    }
    verify(settings, never()).save(any(), any());
  }

  @Test void gl06_inactiveAndUnauthenticatedUsersCannotRead() throws Exception {
    as(null);
    mvc.perform(get(path()).header("Authorization", "Bearer " + TestJwts.TOKEN)).andExpect(status().isForbidden());
    mvc.perform(get(path())).andExpect(status().isUnauthorized());
    verifyNoInteractions(settings);
  }
}
