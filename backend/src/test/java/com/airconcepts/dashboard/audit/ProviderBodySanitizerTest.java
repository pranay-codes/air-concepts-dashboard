package com.airconcepts.dashboard.audit;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ProviderBodySanitizerTest {
  @Test void audit02_jsonPreservesNestedPayloadExactlyWhenNoCredentialFields() {
    String json = "{\"Invoices\":[{\"Name\":\"Example Customer\",\"Total\":123.45,\"Lines\":[{\"Description\":\"Repair\"}]}]}";
    assertThat(ProviderBodySanitizer.sanitize("application/json", json.getBytes(StandardCharsets.UTF_8))).isEqualTo(json);
  }

  @Test void audit03_redactsXmlCredentialsInElementsAndAttributes() {
    String xml = "<job api_key=\"attribute-secret\"><access_token>token-secret</access_token><name>Example</name></job>";
    assertThat(ProviderBodySanitizer.sanitize("application/xml", xml.getBytes(StandardCharsets.UTF_8)))
        .contains("[REDACTED]", "Example").doesNotContain("attribute-secret", "token-secret");
  }
  @Test void audit02_vworkKeepsFieldsAndErrorDetails() {
    String xml = "<job><template_id>42</template_id><third_party_id>private</third_party_id><notes><note><body>secret</body></note></notes></job>";
    String result = ProviderBodySanitizer.sanitize("application/xml", xml.getBytes(StandardCharsets.UTF_8));
    assertThat(result).isEqualTo(xml);
    String errors = ProviderBodySanitizer.sanitize("application/xml", "<errors><error><message>secret</message></error></errors>".getBytes(StandardCharsets.UTF_8));
    assertThat(errors).contains("<message>secret</message>");
  }
  @Test void audit02_keepsValuesAndRedactsSecretsRecursively() {
    var body = "{\"Invoices\":[{\"Name\":\"Synthetic Customer\",\"AccessToken\":\"secret\",\"Status\":\"AUTHORISED\",\"ErrorNumber\":10}]}";
    String result = ProviderBodySanitizer.sanitize("application/json", body.getBytes(StandardCharsets.UTF_8));
    assertThat(result).contains("Invoices", "Status", "AUTHORISED", "ErrorNumber", "10")
        .contains("Synthetic Customer", "[REDACTED]").doesNotContain("secret");
  }

  @Test void audit03_omitsInvalidUnsupportedAndOversizedBodies() {
    assertThat(ProviderBodySanitizer.sanitize("application/json", "not json".getBytes(StandardCharsets.UTF_8))).isNull();
    assertThat(ProviderBodySanitizer.sanitize("application/octet-stream", "secret".getBytes(StandardCharsets.UTF_8))).isNull();
    assertThat(ProviderBodySanitizer.sanitize("application/json", new byte[100_001])).isNull();
    assertThat(ProviderBodySanitizer.sanitize("application/xml", "<!DOCTYPE job [<!ENTITY x SYSTEM 'file:///private'>]><job>&x;</job>".getBytes(StandardCharsets.UTF_8))).isNull();
  }

  @Test void audit02_vworkXmlKeepsCustomerDataAndRedactsCredentials() {
    String xml = "<job><status>assigned</status><notes><note><body>private customer text</body></note></notes><api_key>secret</api_key></job>";
    String result = ProviderBodySanitizer.sanitize("application/xml", xml.getBytes(StandardCharsets.UTF_8));
    assertThat(result).contains("job", "status", "assigned").contains("private customer text", "[REDACTED]").doesNotContain("secret");
  }
}
