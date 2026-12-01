package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.assertThat;
import java.net.URI;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VworkRequestMethodTest {
  @Test void audit01_bodylessPostRetainsItsMethod() {
    assertThat(VworkLiveClient.buildRequest("POST", URI.create("https://example.test/jobs"), null, Map.of()).method()).isEqualTo("POST");
  }
}
