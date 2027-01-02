package com.airconcepts.dashboard.security;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

class RequestAccessPolicyTest {
  @Test void def087_forecastAndSchedulingWritesRequireWrite() {
    assertEquals(new RequestAccessPolicy.Requirement("forecast", false), RequestAccessPolicy.classify("GET", "/api/v1/entities/123/forecast/grid"));
    assertEquals(new RequestAccessPolicy.Requirement("forecast", true), RequestAccessPolicy.classify("PUT", "/api/v1/entities/123/forecast/grid/amount"));
    assertEquals(new RequestAccessPolicy.Requirement("scheduling", true), RequestAccessPolicy.classify("POST", "/api/v1/scheduling/123/cancel"));
  }
  @Test void def087_unknownEndpointsAreDeniedByDefault() {
    assertNull(RequestAccessPolicy.classify("GET", "/api/v1/unrecognised"));
    assertNull(RequestAccessPolicy.classify("TRACE", "/api/v1/scheduling"));
    assertNull(RequestAccessPolicy.classify("GET", "/api/v1/entities/123/forecast/not-a-registered-endpoint"));
  }
  @Test void def087_postExportAndContactLookupAreReadOperations() {
    assertEquals(new RequestAccessPolicy.Requirement("forecast", false), RequestAccessPolicy.classify("POST", "/api/v1/entities/123/forecast/grid-export"));
    assertEquals(new RequestAccessPolicy.Requirement("scheduling", false), RequestAccessPolicy.classify("POST", "/api/v1/scheduling/contacts/resolve"));
  }
  @Test void def087_everyPublishedProtectedOperationIsClassified() throws Exception {
    @SuppressWarnings("unchecked") var root=(Map<String,Object>)JsonMapper.builder().build().readValue(Files.readString(Path.of("..","docs","api","openapi.json")),Map.class);
    @SuppressWarnings("unchecked") var paths=(Map<String,Object>)root.get("paths");
    for (var path:paths.entrySet()) {
      if (!path.getKey().startsWith("/api/v1/") || path.getKey().equals("/api/v1/xero/callback")) continue;
      @SuppressWarnings("unchecked") var methods=(Map<String,Object>)path.getValue();
      for (var method:methods.keySet()) if (java.util.Set.of("get","post","put","patch","delete").contains(method)) {
        var example=path.getKey().replaceAll("\\{[^}]+}","example");
        assertNotNull(RequestAccessPolicy.classify(method.toUpperCase(java.util.Locale.ROOT),example),method+" "+path.getKey());
      }
    }
  }
  @Test void def087_crossModuleOperationsRequireIndependentGrants() {
    assertEquals(new RequestAccessPolicy.Requirement("invoices", true), RequestAccessPolicy.crossModule("POST", "/api/v1/entities/e/vwork-jobs/j/invoice"));
    assertEquals(new RequestAccessPolicy.Requirement("invoices", false), RequestAccessPolicy.crossModule("POST", "/api/v1/entities/e/vwork-jobs/j/invoice-link"));
    assertEquals(new RequestAccessPolicy.Requirement("quotes", false), RequestAccessPolicy.crossModule("POST", "/api/v1/entities/e/vwork-jobs/j/quote-link"));
    assertEquals(new RequestAccessPolicy.Requirement("vwork_jobs", true), RequestAccessPolicy.crossModule("POST", "/api/v1/entities/e/work-items/q/vwork-job"));
    assertEquals(new RequestAccessPolicy.Requirement("quotes", false), RequestAccessPolicy.crossModule("POST", "/api/v1/scheduling/a/quote"));
    assertEquals(new RequestAccessPolicy.Requirement("invoices", true), RequestAccessPolicy.crossModule("POST", "/api/v1/entities/e/vwork-jobs/mark-invoiced"));
    assertEquals(new RequestAccessPolicy.Requirement("invoices", true), RequestAccessPolicy.crossModule("POST", "/api/v1/entities/e/vwork-jobs/j/no-invoice-needed"));
    assertEquals(new RequestAccessPolicy.Requirement("invoices", true), RequestAccessPolicy.crossModule("POST", "/api/v1/entities/e/vwork-jobs/j/reopen-invoicing"));
    assertEquals(new RequestAccessPolicy.Requirement("invoices", false), RequestAccessPolicy.crossModule("POST", "/api/v1/entities/e/vwork-jobs/j/refresh"));
    assertNull(RequestAccessPolicy.crossModule("GET", "/api/v1/scheduling"));
  }

  @Test void schedCal03_settingAnEntityColourIsASettingsWrite() {
    assertEquals(new RequestAccessPolicy.Requirement("settings", true),
        RequestAccessPolicy.classify("PUT", "/api/v1/entities/123/calendar-colour"));
  }

  @Test void def096_creatingADraftQuoteNeedsQuotesWriteAndSightOfTheRequest() {
    var path = "/api/v1/service-requests/123/draft-quote";
    org.junit.jupiter.api.Assertions.assertEquals(new RequestAccessPolicy.Requirement("quotes", true),
        RequestAccessPolicy.classify("POST", path));
    org.junit.jupiter.api.Assertions.assertEquals(new RequestAccessPolicy.Requirement("requests", false),
        RequestAccessPolicy.crossModule("POST", path));
  }
}
