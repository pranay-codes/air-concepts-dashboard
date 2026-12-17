package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleLookup;
import com.airconcepts.dashboard.workitems.MyWorkService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class MyWorkEndpointTest {
  @org.springframework.test.context.bean.override.mockito.MockitoBean
  com.airconcepts.dashboard.security.ModulePermissionService explicitModuleGrants;
  @org.junit.jupiter.api.BeforeEach
  void grantModulesForExistingWorkflowFixtures() {
    org.mockito.Mockito.when(explicitModuleGrants.effective(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.READ_WRITE);
  }

  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder jwtDecoder;
  @MockitoBean RoleLookup roles;
  @MockitoBean EntityService entities;
  @MockitoBean MyWorkService work;
  private final String subject = UUID.randomUUID().toString();

  @Test void def087_myWorkDoesNotExposeQueuesFromDeniedModules() throws Exception {
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(explicitModuleGrants.effective(any(),eq("quotes"))).thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    when(explicitModuleGrants.effective(any(),eq("vwork_jobs"))).thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    var quote=mock(com.airconcepts.dashboard.workitems.WorkItemReadService.Summary.class);
    var job=mock(com.airconcepts.dashboard.vworkjobs.VworkJobViews.Job.class);
    when(work.get(any(),isNull())).thenReturn(new MyWorkService.MyWork(List.of(quote),List.of(quote),List.of(quote),List.of(job),Instant.EPOCH,false));
    mvc.perform(get("/api/v1/work-items/my-work").header("Authorization","Bearer "+TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(jsonPath("$.needsAction.length()").value(0))
        .andExpect(jsonPath("$.waiting.length()").value(0)).andExpect(jsonPath("$.needsAttention.length()").value(0))
        .andExpect(jsonPath("$.vworkJobs.length()").value(0));
  }

  @Test void gl10_activeUserGetsBoundedNoStoreQueueAndOptionalEntityIsValidated() throws Exception {
    var entity = UUID.randomUUID();
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(work.get(any(), eq(entity))).thenReturn(new MyWorkService.MyWork(List.of(), List.of(), List.of(), List.of(), Instant.EPOCH, true));
    mvc.perform(get("/api/v1/work-items/my-work").param("entityId", entity.toString())
        .header("Authorization", "Bearer " + TestJwts.TOKEN)).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.truncated").value(true));
    verify(entities).get(any(), eq(entity));
    verify(work).get(any(), eq(entity));
  }

  @Test void gl06_unauthenticatedOrInactiveUserCannotRead() throws Exception {
    mvc.perform(get("/api/v1/work-items/my-work")).andExpect(status().isUnauthorized());
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.empty());
    mvc.perform(get("/api/v1/work-items/my-work").header("Authorization", "Bearer " + TestJwts.TOKEN))
        .andExpect(status().isForbidden());
    verifyNoInteractions(work, entities);
  }
  @Test void def087_jobInvoiceQueueRemainsAvailableWithoutQuoteAccess() throws Exception {
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(explicitModuleGrants.effective(any(),eq("quotes")))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    var quote = new com.airconcepts.dashboard.vworkjobs.VworkJobViews.Quote(
        UUID.randomUUID(), UUID.randomUUID(), "Q-SECRET", "SENT", "QUOTED", null);
    var job = new com.airconcepts.dashboard.vworkjobs.VworkJobViews.Job("123", UUID.randomUUID(), "Entity",
        "Job 123", "Customer", "Work", "COMPLETED", null, null, null, false, quote, null,
        "READY_TO_INVOICE", "CREATE_INVOICE", null, null, null, false, null, Instant.EPOCH, 0, null);
    when(work.get(any(),isNull())).thenReturn(new MyWorkService.MyWork(List.of(),List.of(),List.of(),List.of(job),Instant.EPOCH,false));
    mvc.perform(get("/api/v1/work-items/my-work").header("Authorization","Bearer "+TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(jsonPath("$.vworkJobs[0].id").value("123"))
        .andExpect(jsonPath("$.vworkJobs[0].quote").doesNotExist());
  }
}
