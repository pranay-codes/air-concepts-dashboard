package com.airconcepts.dashboard.audit;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ProviderBodySanitizerTest {
  @Test void audit02_redactsUntrustedValuesAndSecretsRecursively() {
    var body = "{\"Invoices\":[{\"Name\":\"Synthetic Customer\",\"AccessToken\":\"secret\",\"Status\":\"AUTHORISED\",\"ErrorNumber\":10}]}";
    String result = ProviderBodySanitizer.sanitize("application/json", body.getBytes(StandardCharsets.UTF_8));
    assertThat(result).contains("Invoices", "Status", "AUTHORISED", "ErrorNumber", "10")
        .doesNotContain("Synthetic Customer", "secret");
  }

  @Test void audit03_omitsInvalidUnsupportedAndOversizedBodies() {
    assertThat(ProviderBodySanitizer.sanitize("application/json", "not json".getBytes(StandardCharsets.UTF_8))).isNull();
    assertThat(ProviderBodySanitizer.sanitize("application/octet-stream", "secret".getBytes(StandardCharsets.UTF_8))).isNull();
    assertThat(ProviderBodySanitizer.sanitize("application/json", new byte[100_001])).isNull();
    assertThat(ProviderBodySanitizer.sanitize("application/xml", "<!DOCTYPE job [<!ENTITY x SYSTEM 'file:///private'>]><job>&x;</job>".getBytes(StandardCharsets.UTF_8))).isNull();
  }

  @Test void audit02_vworkXmlKeepsSafeStructureWithoutCustomerData() {
    String xml = "<job><status>assigned</status><notes><note><body>private customer text</body></note></notes><api_key>secret</api_key></job>";
    String result = ProviderBodySanitizer.sanitize("application/xml", xml.getBytes(StandardCharsets.UTF_8));
    assertThat(result).contains("job", "status", "assigned").doesNotContain("private customer text", "secret");
  }
}
