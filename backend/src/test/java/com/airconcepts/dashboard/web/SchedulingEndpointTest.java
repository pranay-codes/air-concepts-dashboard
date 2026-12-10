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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class SchedulingEndpointTest {
  @Autowired MockMvc mvc; @MockitoBean JwtDecoder decoder; @MockitoBean RoleLookup roles; @MockitoBean ScheduleService schedules;
  final String subject=UUID.randomUUID().toString();
  @Test void ac01_localCalendarIsAuthenticatedNoStoreAndUsesAucklandDates() throws Exception {
    when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));when(roles.findRole(subject)).thenReturn(Optional.of(Role.STANDARD_USER));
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
}
