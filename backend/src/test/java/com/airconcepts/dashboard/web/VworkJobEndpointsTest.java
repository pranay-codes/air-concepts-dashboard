package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleLookup;
import com.airconcepts.dashboard.vworkjobs.*;
import java.time.Instant;
import java.util.List;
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

/** GL-VJ-03, GL-VJ-06: the vWork Jobs API checks role and entity on every request and validates what it accepts. */
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class VworkJobEndpointsTest {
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
  @MockitoBean VworkJobQueries queries;
  @MockitoBean JobSheetRepository sheets;
  @MockitoBean VworkJobActions actions;
  @MockitoBean VworkJobInvoiceService invoices;
  @MockitoBean MarkInvoicedService marking;
  private final String subject = UUID.randomUUID().toString();
  private final UUID entity = UUID.randomUUID();

  private void as(Role role) {
    when(jwtDecoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.ofNullable(role));
  }
  private String base() { return "/api/v1/entities/" + entity + "/vwork-jobs"; }
  private String auth() { return "Bearer " + TestJwts.TOKEN; }
  private VworkJobViews.Detail detail() { return new VworkJobViews.Detail(null, List.of(), List.of(), null); }

  @Test void jobSheetRetryRequiresFinanceAndReturnsJobDetail() throws Exception {
    String path = base() + "/55/job-sheet/retry";
    as(Role.STANDARD_USER);
    mvc.perform(post(path).header("Authorization", auth())).andExpect(status().isForbidden());
    verifyNoInteractions(sheets);
    as(Role.FINANCIAL_ADMIN);
    when(sheets.retry(entity, "55")).thenReturn(true);
    when(queries.detail(any(), eq(entity), eq("55"))).thenReturn(detail());
    mvc.perform(post(path).header("Authorization", auth()))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
    verify(entities).get(any(), eq(entity));
    verifyNoInteractions(invoices);
  }

  @Test void glVjCreateAndRecreateRequireFinanceAndExplicitIntent() throws Exception {
    String path = base() + "/55/job-sheet";
    as(Role.STANDARD_USER);
    mvc.perform(post(path).header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"action\":\"CREATE\",\"invoiceId\":\"" + entity + "\"}")).andExpect(status().isForbidden());
    verifyNoInteractions(sheets);
    as(Role.FINANCIAL_ADMIN);
    when(sheets.request(entity, "55", entity, JobSheetRepository.Action.CREATE)).thenReturn(true);
    when(queries.detail(any(), eq(entity), eq("55"))).thenReturn(detail());
    mvc.perform(post(path).header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"action\":\"CREATE\",\"invoiceId\":\"" + entity + "\"}")).andExpect(status().isOk());
    mvc.perform(post(path).header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"action\":\"RECREATE\",\"invoiceId\":\"" + entity + "\"}")).andExpect(status().isConflict());
  }

  @Test void glvj03_listRequiresAnActiveUserValidatesTheEntityAndIsNeverCached() throws Exception {
    mvc.perform(get(base())).andExpect(status().isUnauthorized());
    as(null);
    mvc.perform(get(base()).header("Authorization", auth())).andExpect(status().isForbidden());
    verifyNoInteractions(queries);
    as(Role.STANDARD_USER);
    when(queries.list(any(), eq(entity), any(), anyBoolean(), anyBoolean())).thenReturn(new VworkJobViews.Page(List.of(), 1, 25, 1, 0, Instant.EPOCH));
    mvc.perform(get(base()).header("Authorization", auth()).param("tab", "COMPLETED_NOT_INVOICED"))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
    verify(entities).get(any(), eq(entity));
    verify(queries).list(any(), eq(entity), argThat(query -> query.tab() == VworkJobQueries.Tab.COMPLETED_NOT_INVOICED && query.pageSize() == 25), eq(true), eq(true));
  }

  @Test void glvj03_aBadQueryIsRejectedBeforeReading() throws Exception {
    as(Role.DIRECTOR);
    mvc.perform(get(base()).header("Authorization", auth()).param("pageSize", "5000")).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_VWORK_JOB_QUERY"));
    mvc.perform(get(base()).header("Authorization", auth()).param("vworkStatus", "NOT_A_STATUS")).andExpect(status().isBadRequest());
    mvc.perform(get(base()).header("Authorization", auth()).param("tab", "EVERYTHING")).andExpect(status().isBadRequest());
    verifyNoInteractions(queries);
  }

  @Test void glvj03_aJobIdThatIsNotASafeTokenIsRejected() throws Exception {
    as(Role.DIRECTOR);
    mvc.perform(get(base() + "/55%20or%201=1").header("Authorization", auth())).andExpect(status().isBadRequest());
    verifyNoInteractions(queries);
  }

  @Test void glvj06_markInvoicedNeedsFinanceAndBoundsTheSelection() throws Exception {
    as(Role.STANDARD_USER);
    mvc.perform(post(base() + "/mark-invoiced").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"jobIds\":[\"1\"]}")).andExpect(status().isForbidden());
    verifyNoInteractions(marking);
    as(Role.FINANCIAL_ADMIN);
    mvc.perform(post(base() + "/mark-invoiced").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"jobIds\":[]}")).andExpect(status().isBadRequest());
    mvc.perform(post(base() + "/mark-invoiced").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"jobIds\":[\"1\"],\"extra\":true}")).andExpect(status().isBadRequest());
    var summary = new VworkJobViews.MarkSummary(1, 1, 0, 0, 0, List.of(new VworkJobViews.MarkResult("1", "J-1", "UPDATED", null)));
    when(marking.markInvoiced(any(), eq(entity), eq(List.of("1")))).thenReturn(summary);
    mvc.perform(post(base() + "/mark-invoiced").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"jobIds\":[\"1\"]}")).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.updated").value(1)).andExpect(jsonPath("$.results[0].outcome").value("UPDATED"));
    verify(entities, atLeastOnce()).get(any(), eq(entity));
  }

  @Test void glvj05_creatingAnInvoiceNeedsFinanceAVersionAndTheFingerprint() throws Exception {
    as(Role.STANDARD_USER);
    mvc.perform(post(base() + "/55/invoice").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":1,\"fingerprint\":\"" + "a".repeat(64) + "\"}")).andExpect(status().isForbidden());
    as(Role.DIRECTOR);
    mvc.perform(post(base() + "/55/invoice").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":1,\"fingerprint\":\"short\"}")).andExpect(status().isBadRequest());
    when(invoices.create(any(), eq(entity), eq("55"), eq(1), eq("a".repeat(64)), isNull()))
        .thenReturn(new VworkJobInvoiceService.Result(UUID.randomUUID(), "CREATED"));
    mvc.perform(post(base() + "/55/invoice").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":1,\"fingerprint\":\"" + "a".repeat(64) + "\"}")).andExpect(status().isOk())
        .andExpect(jsonPath("$.outcome").value("CREATED"));
  }

  @Test void glvj05_theReviewAcceptsAnOptionalBillingBody() throws Exception {
    as(Role.FINANCIAL_ADMIN);
    when(invoices.review(any(), eq(entity), eq("55"), isNull())).thenReturn(new VworkJobInvoiceService.Review("55", "BILLING", true, null, null, "J-55", null, null, null, null));
    mvc.perform(post(base() + "/55/invoice-review").header("Authorization", auth())).andExpect(status().isOk())
        .andExpect(jsonPath("$.billingRequired").value(true));
  }

  @Test void glvj07_unlinkAndNoInvoiceNeedAReasonAndReturnTheRefreshedJob() throws Exception {
    as(Role.FINANCIAL_ADMIN);
    when(queries.detail(any(), eq(entity), eq("55"))).thenReturn(detail());
    mvc.perform(post(base() + "/55/invoice-unlink").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"reason\":\"Wrong customer\"}")).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
    verify(actions).unlinkInvoice(any(), eq(entity), eq("55"), eq(2), eq("Wrong customer"));
    mvc.perform(post(base() + "/55/no-invoice-needed").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"reason\":\"Warranty\"}")).andExpect(status().isOk());
    verify(actions).markNoInvoiceNeeded(any(), eq(entity), eq("55"), eq(2), eq("Warranty"));
    mvc.perform(post(base() + "/55/invoice-unlink").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2}")).andExpect(status().isBadRequest());
  }

  @Test void glvj07_linkingNeedsAnInvoiceIdAndFinance() throws Exception {
    var invoice = UUID.randomUUID();
    as(Role.STANDARD_USER);
    mvc.perform(post(base() + "/55/invoice-link").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"invoiceId\":\"" + invoice + "\"}")).andExpect(status().isForbidden());
    as(Role.FINANCIAL_ADMIN);
    when(queries.detail(any(), eq(entity), eq("55"))).thenReturn(detail());
    mvc.perform(post(base() + "/55/invoice-link").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"invoiceId\":\"not-a-uuid\"}")).andExpect(status().isBadRequest());
    mvc.perform(post(base() + "/55/invoice-link").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":2,\"invoiceId\":\"" + invoice + "\"}")).andExpect(status().isOk());
    verify(actions).linkInvoice(any(), eq(entity), eq("55"), eq(2), eq(invoice));
  }

  @Test void glvj08_assignmentRefreshAndNoteRetryAreFinanceOnlyAndEntityScoped() throws Exception {
    var owner = UUID.randomUUID(); var note = UUID.randomUUID();
    as(Role.STANDARD_USER);
    mvc.perform(patch(base() + "/55/assignment").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":1,\"ownerId\":\"" + owner + "\"}")).andExpect(status().isForbidden());
    mvc.perform(post(base() + "/55/refresh").header("Authorization", auth())).andExpect(status().isForbidden());
    verifyNoInteractions(actions);
    as(Role.DIRECTOR);
    when(queries.detail(any(), eq(entity), eq("55"))).thenReturn(detail());
    mvc.perform(patch(base() + "/55/assignment").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":1,\"ownerId\":\"" + owner + "\"}")).andExpect(status().isOk());
    verify(actions).assign(any(), eq(entity), eq("55"), eq(1), eq(owner));
    mvc.perform(post(base() + "/55/refresh").header("Authorization", auth())).andExpect(status().isOk());
    verify(actions).refreshNow(any(), eq(entity), eq("55"));
    mvc.perform(post(base() + "/55/notes/" + note + "/retry").header("Authorization", auth())).andExpect(status().isOk());
    verify(actions).retryNote(any(), eq(entity), eq("55"), eq(note));
    mvc.perform(post(base() + "/55/reopen-invoicing").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"version\":3}")).andExpect(status().isOk());
    verify(actions).reopenInvoicing(any(), eq(entity), eq("55"), eq(3));
  }

  @Test void glvj07_contactSearchReturnsOnlyOptionsAndRequiresFinance() throws Exception {
    as(Role.STANDARD_USER);
    mvc.perform(get(base() + "/55/xero-contacts").header("Authorization", auth()).param("search", "Acme")).andExpect(status().isForbidden());
    as(Role.FINANCIAL_ADMIN);
    var contact = UUID.randomUUID();
    when(invoices.contacts(any(), eq(entity), eq("Acme"))).thenReturn(List.of(new VworkJobInvoiceService.ContactOption(contact, "Acme Ltd")));
    mvc.perform(get(base() + "/55/xero-contacts").header("Authorization", auth()).param("search", "Acme")).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].name").value("Acme Ltd")).andExpect(jsonPath("$[0].email").doesNotExist());
  }

  @Test void glvj01_aFailedEntityCheckStopsEveryCallBeforeAnyWork() throws Exception {
    as(Role.DIRECTOR);
    when(entities.get(any(), eq(entity))).thenThrow(new org.springframework.security.access.AccessDeniedException("no"));
    mvc.perform(get(base()).header("Authorization", auth())).andExpect(status().isForbidden());
    mvc.perform(post(base() + "/mark-invoiced").header("Authorization", auth()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"jobIds\":[\"1\"]}")).andExpect(status().isForbidden());
    verifyNoInteractions(queries, actions, invoices, marking);
  }
  @Test void def087_jobInvoicingActionsRequireInvoicePermission() throws Exception {
    as(Role.FINANCIAL_ADMIN);
    when(explicitModuleGrants.effective(any(), eq("invoices")))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.READ_ONLY);
    mvc.perform(post(base() + "/mark-invoiced").header("Authorization", auth())
        .contentType(MediaType.APPLICATION_JSON).content("{\"jobIds\":[\"55\"]}"))
        .andExpect(status().isForbidden());
    verifyNoInteractions(marking);
    when(explicitModuleGrants.effective(any(), eq("invoices")))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    mvc.perform(post(base() + "/55/refresh").header("Authorization", auth()))
        .andExpect(status().isForbidden());
    verifyNoInteractions(actions);
  }
  @Test void def087_invoiceFiltersAreDeniedWithoutInvoiceAccess() throws Exception {
    as(Role.STANDARD_USER);
    when(explicitModuleGrants.effective(any(),eq("invoices")))
        .thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    mvc.perform(get(base()).header("Authorization",auth()).param("tab","INVOICED"))
        .andExpect(status().isForbidden());
    verifyNoInteractions(queries);
  }
  @Test void def087_jobDetailHidesQuoteAndInvoiceWithoutGrants() throws Exception {
    as(Role.STANDARD_USER);
    when(explicitModuleGrants.effective(any(),eq("quotes"))).thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    when(explicitModuleGrants.effective(any(),eq("invoices"))).thenReturn(com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS);
    var quote = new VworkJobViews.Quote(UUID.randomUUID(),UUID.randomUUID(),"Q-SECRET","SENT","QUOTED",null);
    var invoice = new VworkJobViews.Invoice(UUID.randomUUID(),"INV-SECRET","PAID",true,"100","0",null,null,null,null,null,Instant.EPOCH);
    var job = new VworkJobViews.Job("55",entity,"Entity","Job","Customer","Work","COMPLETED",null,null,null,false,
        quote,invoice,"INVOICED",null,null,null,null,false,null,Instant.EPOCH,0,null);
    when(queries.detail(any(),eq(entity),eq("55"))).thenReturn(new VworkJobViews.Detail(job,List.of(),List.of(),null));
    mvc.perform(get(base()+"/55").header("Authorization",auth())).andExpect(status().isOk())
        .andExpect(jsonPath("$.job.quote").doesNotExist()).andExpect(jsonPath("$.job.invoice").doesNotExist())
        .andExpect(jsonPath("$.job.invoicingStatus").value("RESTRICTED"));
  }
}
