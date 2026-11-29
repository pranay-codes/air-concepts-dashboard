package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.forecast.ForecastGridExportService;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@SecurityRequirement(name="bearerAuth")
@RequestMapping("/api/v1/entities/{entityId}/forecast/grid-export")
public class ForecastGridExportController {
  public static final String XLSX="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
  private final ForecastGridExportService service;
  private final CurrentUserResolver users;
  public ForecastGridExportController(ForecastGridExportService service,CurrentUserResolver users){this.service=service;this.users=users;}
  @PostMapping(produces=XLSX)
  @Operation(operationId="exportForecastGrid")
  public ResponseEntity<byte[]> export(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID entityId,@RequestParam String startMonth) throws IOException {
    var result=service.export(users.from(jwt),entityId,startMonth);
    return ResponseEntity.ok().contentType(MediaType.parseMediaType(XLSX)).cacheControl(CacheControl.noStore())
        .header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(result.filename()).build().toString())
        .header("X-Forecast-Reconciled","true").header("X-Forecast-Generated-At",result.generatedAt().toString()).header("X-Forecast-Warnings","%5B%5D").body(result.bytes());
  }
}
