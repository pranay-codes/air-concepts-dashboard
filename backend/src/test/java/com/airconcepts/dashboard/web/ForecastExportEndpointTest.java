package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.airconcepts.dashboard.TestJwts;
import com.airconcepts.dashboard.forecast.ForecastGridExportService;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.RoleLookup;
import java.time.Instant;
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
class ForecastExportEndpointTest {
  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder decoder; @MockitoBean RoleLookup roles;
  @MockitoBean com.airconcepts.dashboard.security.ModulePermissionService permissions;
  @MockitoBean ForecastGridExportService service;
  private final UUID entity=UUID.randomUUID(); private final String subject=UUID.randomUUID().toString();
  private void as(Role role){when(decoder.decode(TestJwts.TOKEN)).thenReturn(TestJwts.forSubject(subject));when(roles.findRole(subject)).thenReturn(Optional.of(role));when(permissions.effective(any(),eq("forecast"))).thenReturn(role==Role.STANDARD_USER?com.airconcepts.dashboard.security.ModulePermission.NO_ACCESS:com.airconcepts.dashboard.security.ModulePermission.READ_WRITE);}
  @Test void frUc04_standardUserCannotExport() throws Exception {
    as(Role.STANDARD_USER);
    mvc.perform(post("/api/v1/entities/"+entity+"/forecast/grid-export?startMonth=2026-11").header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isForbidden());
    verifyNoInteractions(service);
  }
  @Test void frUc04_exportsWithoutUploadWithSafeHeaders() throws Exception {
    as(Role.FINANCIAL_ADMIN);
    when(service.export(any(),eq(entity),eq("2026-11"))).thenReturn(new ForecastGridExportService.Export(new byte[]{80,75},"forecast-services-2026-11-20261128-1200.xlsx",Instant.EPOCH));
    mvc.perform(post("/api/v1/entities/"+entity+"/forecast/grid-export?startMonth=2026-11").header("Authorization","Bearer "+TestJwts.TOKEN))
        .andExpect(status().isOk()).andExpect(content().contentType(ForecastGridExportController.XLSX))
        .andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff"))
        .andExpect(header().string("Content-Disposition",org.hamcrest.Matchers.containsString("forecast-services-2026-11")));
    verify(service).export(any(),eq(entity),eq("2026-11"));
  }
  @Test void frUc04_legacyUploadEndpointIsNotAvailable() throws Exception {
    as(Role.FINANCIAL_ADMIN);
    // Unregistered API operations are denied before controller dispatch under DEF-087.
    mvc.perform(multipart("/api/v1/entities/"+entity+"/forecast/export").file("file",new byte[]{80,75}).header("Authorization","Bearer "+TestJwts.TOKEN)).andExpect(status().isForbidden());
    verifyNoInteractions(service);
  }
}
