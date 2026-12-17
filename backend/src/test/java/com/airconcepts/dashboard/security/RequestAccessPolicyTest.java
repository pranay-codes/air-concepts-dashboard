package com.airconcepts.dashboard.security;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class RequestAccessPolicyTest {
  @Test void def087_forecastAndSchedulingWritesRequireWrite() {
    assertEquals(new RequestAccessPolicy.Requirement("forecast", false), RequestAccessPolicy.classify("GET", "/api/v1/entities/123/forecast/grid"));
    assertEquals(new RequestAccessPolicy.Requirement("forecast", true), RequestAccessPolicy.classify("PUT", "/api/v1/entities/123/forecast/grid/amount"));
    assertEquals(new RequestAccessPolicy.Requirement("scheduling", true), RequestAccessPolicy.classify("POST", "/api/v1/scheduling/123/cancel"));
  }
  @Test void def087_unknownEndpointsAreDeniedByDefault() {
    assertNull(RequestAccessPolicy.classify("GET", "/api/v1/unrecognised"));
    assertNull(RequestAccessPolicy.classify("TRACE", "/api/v1/scheduling"));
  }
  @Test void def087_postExportAndContactLookupAreReadOperations() {
    assertEquals(new RequestAccessPolicy.Requirement("forecast", false), RequestAccessPolicy.classify("POST", "/api/v1/entities/123/forecast/grid-export"));
    assertEquals(new RequestAccessPolicy.Requirement("scheduling", false), RequestAccessPolicy.classify("POST", "/api/v1/scheduling/contacts/resolve"));
  }
}
