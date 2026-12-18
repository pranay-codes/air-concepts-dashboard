package com.airconcepts.dashboard.web;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.scheduling.*;
import com.airconcepts.dashboard.security.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class SchedulingEndpointTest {
  @Autowired MockMvc mvc; @MockitoBean JwtDecoder decoder; @MockitoBean RoleLookup roles; @MockitoBean ModulePermissionService permissions; @MockitoBean ScheduleService schedules; @MockitoBean ScheduleContactService contacts;
  final String subject=UUID.randomUUID().toString();
  @BeforeEach void defaultPermissions() { when(permissions.effective(any(),anyString())).thenReturn(ModulePermission.NO_ACCESS); }
  @Test void def087_readOnlySchedulingAllowsCalendarButDeniesWrites() throws Exception {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(permissions.effective(any(),eq("scheduling"))).thenReturn(ModulePermission.READ_ONLY);
    when(schedules.calendar(any(),any(),any())).thenReturn(new ScheduleViews.ScheduleCalendar(List.of(),List.of(),false));
    mvc.perform(get("/api/v1/scheduling").param("from","2026-12-07").param("to","2026-12-14").header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isOk());
    mvc.perform(put("/api/v1/scheduling/"+UUID.randomUUID()).contentType("application/json").content("{}").header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isForbidden());
    verify(schedules,never()).save(any(),any(),any());
  }
  @Test void def087_revocationTakesEffectWithoutNewJwt() throws Exception {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(permissions.effective(any(),eq("scheduling"))).thenReturn(ModulePermission.READ_ONLY,ModulePermission.NO_ACCESS);
    when(schedules.calendar(any(),any(),any())).thenReturn(new ScheduleViews.ScheduleCalendar(List.of(),List.of(),false));
    var request=get("/api/v1/scheduling").param("from","2026-12-07").param("to","2026-12-14").header("Authorization","Bearer "+TestJwts.TOKEN);
    mvc.perform(request).andExpect(status().isOk());
    mvc.perform(request).andExpect(status().isForbidden());
    verify(schedules,times(1)).calendar(any(),any(),any());
  }
  @Test void def087_sameRoleCanHaveDifferentSchedulePermissions() throws Exception {
    String second=UUID.randomUUID().toString();
    when(decoder.decode("first-token")).thenReturn(TestJwts.forSubject(subject));
    when(decoder.decode("second-token")).thenReturn(TestJwts.forSubject(second));
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(roles.findRole(second)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(permissions.effective(eq(new CurrentUser(subject,Role.STANDARD_USER)),eq("scheduling"))).thenReturn(ModulePermission.READ_ONLY);
    when(permissions.effective(eq(new CurrentUser(second,Role.STANDARD_USER)),eq("scheduling"))).thenReturn(ModulePermission.NO_ACCESS);
    when(schedules.calendar(any(),any(),any())).thenReturn(new ScheduleViews.ScheduleCalendar(List.of(),List.of(),false));
    mvc.perform(get("/api/v1/scheduling").param("from","2026-12-07").param("to","2026-12-14").header("Authorization","Bearer first-token")).andExpect(status().isOk());
    mvc.perform(get("/api/v1/scheduling").param("from","2026-12-07").param("to","2026-12-14").header("Authorization","Bearer second-token")).andExpect(status().isForbidden());
  }
  @Test void def087_scheduleAndForecastGrantsDoNotGrantOtherScreens() throws Exception {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(permissions.effective(any(),eq("forecast"))).thenReturn(ModulePermission.READ_ONLY);
    when(permissions.effective(any(),eq("scheduling"))).thenReturn(ModulePermission.READ_ONLY);
    String entity=UUID.randomUUID().toString();
    for (String path : List.of("/api/v1/service-requests", "/api/v1/work-items", "/api/v1/entities/"+entity+"/invoices", "/api/v1/entities/"+entity+"/vwork-jobs"))
      mvc.perform(get(path).header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isForbidden());
  }
  @Test void ac01_localCalendarIsAuthenticatedNoStoreAndUsesAucklandDates() throws Exception {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(permissions.effective(any(),eq("scheduling"))).thenReturn(ModulePermission.READ_WRITE);
    when(schedules.calendar(any(),any(),any())).thenReturn(new ScheduleViews.ScheduleCalendar(List.of(),List.of(),false));
    mvc.perform(get("/api/v1/scheduling").param("from","2026-12-07").param("to","2026-12-14").header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
    verify(schedules).calendar(eq(new CurrentUser(subject,Role.STANDARD_USER)),eq(java.time.LocalDate.parse("2026-12-07")),eq(java.time.LocalDate.parse("2026-12-14")));
  }
  @Test void ac08_inactiveAndUnauthenticatedUsersCannotSchedule() throws Exception {
    mvc.perform(get("/api/v1/scheduling").param("from","2026-12-07").param("to","2026-12-14")).andExpect(status().isUnauthorized());
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));when(roles.findRole(subject)).thenReturn(Optional.empty());
    mvc.perform(get("/api/v1/scheduling").param("from","2026-12-07").param("to","2026-12-14").header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isForbidden());
    verifyNoInteractions(schedules);
  }
  @Test void contactLookupRequiresActiveRoleAndReturnsOnlySafeDetails() throws Exception {
    UUID entity=UUID.randomUUID(),contact=UUID.randomUUID();
    mvc.perform(get("/api/v1/scheduling/contacts").param("entityId",entity.toString()).param("search","Client")).andExpect(status().isUnauthorized());
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));when(roles.findRole(subject)).thenReturn(Optional.empty());
    mvc.perform(get("/api/v1/scheduling/contacts").param("entityId",entity.toString()).param("search","Client").header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isForbidden());
    verifyNoInteractions(contacts);
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(permissions.effective(any(),eq("scheduling"))).thenReturn(ModulePermission.READ_WRITE);
    when(contacts.search(any(),eq(entity),eq("Client"))).thenReturn(List.of(new ScheduleContactService.Option(contact,"Client")));
    mvc.perform(get("/api/v1/scheduling/contacts").param("entityId",entity.toString()).param("search","Client").header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$[0].id").value(contact.toString()));
    when(contacts.resolve(any(),eq(entity),eq(contact))).thenReturn(new ScheduleContactService.Details(contact,entity,"Client","021 000","1 Visit Street","PO Box 2",java.time.Instant.parse("2026-12-10T00:00:00Z")));
    mvc.perform(post("/api/v1/scheduling/contacts/resolve").contentType("application/json").content("{\"entityId\":\""+entity+"\",\"contactId\":\""+contact+"\"}").header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.streetAddress").value("1 Visit Street")).andExpect(jsonPath("$.tenantId").doesNotExist()).andExpect(jsonPath("$.accessToken").doesNotExist());
    mvc.perform(post("/api/v1/scheduling/contacts/resolve").contentType("application/json").content("{}").header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isBadRequest());
  }
  @Test void def087_linkingAppointmentQuoteRequiresQuoteReadGrant() throws Exception {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(permissions.effective(any(),eq("scheduling"))).thenReturn(ModulePermission.READ_WRITE);
    var path = "/api/v1/scheduling/" + UUID.randomUUID() + "/quote";
    mvc.perform(post(path).contentType("application/json").content("{}").header("Authorization","Bearer "+TestJwts.TOKEN))
        .andExpect(status().isForbidden());
    verify(schedules,never()).linkQuote(any(),any(),anyInt(),any());
  }
  @Test void def087_quoteNeededRequiresQuoteWriteBeforeCompletion() throws Exception {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));
    when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(permissions.effective(any(),eq("scheduling"))).thenReturn(ModulePermission.READ_WRITE);
    doThrow(new org.springframework.security.access.AccessDeniedException("denied"))
        .when(permissions).require(any(), eq("quotes"), eq(true));
    // QP-02: only a visit without a service request still needs Quotes write.
    when(schedules.get(any(),any())).thenReturn(mock(com.airconcepts.dashboard.scheduling.ScheduleViews.ScheduleEntry.class));
    mvc.perform(post("/api/v1/scheduling/" + UUID.randomUUID() + "/complete")
        .contentType("application/json").content("{\"version\":0,\"outcome\":\"QUOTE_NEEDED\"}")
        .header("Authorization", "Bearer " + TestJwts.TOKEN)).andExpect(status().isForbidden());
    verify(schedules,never()).complete(any(),any(),anyInt(),any(),any(),anyBoolean(),any(),any());
  }
}
