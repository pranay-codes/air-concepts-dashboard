package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleLookup;
import com.airconcepts.dashboard.workitems.WorkItemReadService;
import com.airconcepts.dashboard.workitems.WorkItemActions;
import com.airconcepts.dashboard.workitems.WorkItemStage;
import java.time.Instant;
import java.util.List;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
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

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class WorkItemEndpointTest {
  @org.springframework.test.context.bean.override.mockito.MockitoBean
  com.airconcepts.dashboard.security.ModulePermissionService explicitModuleGrants;
  @org.junit.jupiter.api.BeforeEach
  void grantModulesForExistingWorkflowFixtures() {
    org.mockito.Mockito.when(explicitModuleGrants.effective(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.READ_WRITE);
  }

  private final UUID entity = UUID.randomUUID(), item = UUID.randomUUID();
  private final String subject = UUID.randomUUID().toString();
  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder jwtDecoder;
  @MockitoBean RoleLookup roles;
  @MockitoBean EntityService entities;
  @MockitoBean WorkItemReadService reads;
  @MockitoBean WorkItemActions actions;

  private void as(Role role) {
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.ofNullable(role));
    when(reads.get(any(), eq(entity), eq(item))).thenReturn(mock(WorkItemReadService.Detail.class));
    when(actions.edit(any(), any(), any(), anyInt(), anyBoolean(), any(), anyBoolean(), anyBoolean(), any(),
        anyBoolean(), any(), anyBoolean())).thenReturn(mock(WorkItemReadService.Detail.class));
  }
  private String path() { return "/api/v1/entities/" + entity + "/work-items/" + item; }
  private String auth() { return "Bearer " + TestJwts.TOKEN; }

  @Test void gl04_patchPassesOnlySuppliedFieldsAndReturnsNoStore() throws Exception {
    as(Role.STANDARD_USER);
    mvc.perform(patch(path()).header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"notes\":\"Call\"}"))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
    verify(entities).get(any(), eq(entity));
    verify(actions).edit(any(), eq(entity), eq(item), eq(2), eq(false), isNull(), eq(false), eq(true), eq("Call"),
        eq(false), isNull(), eq(false));
    mvc.perform(patch(path()).header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"followUpDate\":\"2026-11-25\",\"clearFollowUp\":true}"))
        .andExpect(status().isBadRequest());
    verify(actions, never()).edit(any(), any(), any(), anyInt(), eq(true), eq(LocalDate.of(2026,11,25)), eq(true), anyBoolean(), any(),
        anyBoolean(), any(), anyBoolean());
  }

  @Test void owner_passesAssignedOrClearedOwnerAndRejectsBoth() throws Exception {
    as(Role.DIRECTOR);
    var owner = java.util.UUID.fromString("00000000-0000-0000-0000-00000000abcd");
    mvc.perform(patch(path()).header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"ownerId\":\"" + owner + "\"}"))
        .andExpect(status().isOk());
    verify(actions).edit(any(), eq(entity), eq(item), eq(2), eq(false), isNull(), eq(false), eq(false), isNull(),
        eq(true), eq(owner), eq(false));
    mvc.perform(patch(path()).header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"clearOwner\":true}"))
        .andExpect(status().isOk());
    verify(actions).edit(any(), eq(entity), eq(item), eq(2), eq(false), isNull(), eq(false), eq(false), isNull(),
        eq(false), isNull(), eq(true));
    mvc.perform(patch(path()).header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"ownerId\":\"" + owner + "\",\"clearOwner\":true}"))
        .andExpect(status().isBadRequest());
  }

  @Test void gl05_and_gl20_financeActionsRequireRoleAndValidReason() throws Exception {
    as(Role.STANDARD_USER);
    mvc.perform(post(path()+"/close-lost").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":1,\"reason\":\"No charge\"}")).andExpect(status().isForbidden());
    verifyNoInteractions(actions);
    as(Role.FINANCIAL_ADMIN);
    mvc.perform(post(path()+"/close-lost").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":1,\"reason\":\" \"}")).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
    // GL-VJ-02: invoicing actions no longer exist on Service Jobs.
    mvc.perform(post(path()+"/no-invoice-needed").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":1,\"reason\":\"No charge\"}")).andExpect(status().is4xxClientError());
  }

  @Test void gl04_unknownFieldsAreStillRejectedRatherThanIgnored() throws Exception {
    as(Role.DIRECTOR);
    mvc.perform(patch(path()).header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"ownerName\":\"Someone\"}"))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    verifyNoInteractions(actions);
  }
  @Test void glvj02_markSentIsNoLongerAServiceJobsAction() throws Exception {
    as(Role.FINANCIAL_ADMIN);
    mvc.perform(post(path()+"/mark-sent").header("Authorization",auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2}")).andExpect(status().is4xxClientError());
    verifyNoInteractions(actions);
  }

  @Test void gl06_detailRequiresActiveUserAndEntityValidation() throws Exception {
    mvc.perform(get(path())).andExpect(status().isUnauthorized());
    as(null);
    mvc.perform(get(path()).header("Authorization", auth())).andExpect(status().isForbidden());
    verifyNoInteractions(entities, reads);
    as(Role.STANDARD_USER);
    mvc.perform(get(path()).header("Authorization", auth())).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"));
    verify(entities).get(any(), eq(entity));
    verify(reads).get(any(), eq(entity), eq(item));
  }

  @Test void gl01_detailOmitsOptionalNullFieldsForTheGeneratedClient() throws Exception {
    as(Role.STANDARD_USER);
    var summary = new WorkItemReadService.Summary(item, entity, "Example entity", UUID.randomUUID(), "Q-1", null, null,
        null, "SENT", null, null, WorkItemStage.QUOTED, null, null, null, Instant.EPOCH, 0,
        false, "FOLLOW_UP", Set.of(), Set.of(), 0);
    var view = new WorkItemReadService.Detail(summary, null, null,
        new WorkItemReadService.VworkPanel(null, null, null, null, null, null, null, "NOT_APPLICABLE", "NOT_CHECKED"),
        new WorkItemReadService.Links(null, null, null), List.of(), List.of(), Set.of());
    when(reads.get(any(), eq(entity), eq(item))).thenReturn(view);
    mvc.perform(get(path()).header("Authorization", auth())).andExpect(status().isOk())
        .andExpect(jsonPath("$.notes").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.vwork.jobId").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.invoice").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.links.xeroQuoteUrl").doesNotHaveJsonPath());
  }

  @Test void def087_quoteDetailExcludesDeniedJobAndInvoiceDetails() throws Exception {
    as(Role.STANDARD_USER);
    when(explicitModuleGrants.effective(any(), eq("vwork_jobs")))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    when(explicitModuleGrants.effective(any(), eq("invoices")))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    when(explicitModuleGrants.effective(any(), eq("requests")))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    var summary = new WorkItemReadService.Summary(item, entity, "Entity", UUID.randomUUID(), "Q-1", "secret-job", "123",
        "Customer", "SENT", null, null, WorkItemStage.QUOTED, null, null, null, Instant.EPOCH, 0,
        false, "FOLLOW_UP", Set.of(), Set.of(), 0, null, false, UUID.randomUUID());
    var view = new WorkItemReadService.Detail(summary, null, null,
        new WorkItemReadService.VworkPanel("123", "secret-job", "STARTED", "Worker", null, null, null, null, null),
        new WorkItemReadService.Links("quote-url", "invoice-url", "job-url"), List.of(), List.of(),
        Set.of(com.airconcepts.dashboard.workitems.WorkItemAction.CREATE_JOB));
    when(reads.get(any(), eq(entity), eq(item))).thenReturn(view);
    mvc.perform(get(path()).header("Authorization", auth())).andExpect(status().isOk())
        .andExpect(jsonPath("$.summary.jobId").doesNotExist())
        .andExpect(jsonPath("$.summary.serviceRequestId").doesNotExist())
        .andExpect(jsonPath("$.vwork").doesNotExist())
        .andExpect(jsonPath("$.links.xeroInvoiceUrl").doesNotExist())
        .andExpect(jsonPath("$.allowedActions.length()").value(0));
  }
}
