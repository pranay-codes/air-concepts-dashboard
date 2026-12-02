package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** GL-VJ-09: vWork documents HMAC-SHA-256 over the body, keyed with the API key, as a hex digest. */
class VworkWebhookVerifierTest {
  private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }

  @Test void glvj09_theDocumentedTestVectorVerifies() {
    // From https://apidocs.vworkapp.com/v5-templated-jobs/section/webhooks: key 123, body <job><name>test</name></job>.
    String documented = "7643b9dbcab60ae6ae32e5683e1fae1db105bd31f1f0b5d51e5b773235359ff0";
    assertThat(VworkWebhookVerifier.sign(bytes("123"), bytes("<job><name>test</name></job>"))).isEqualTo(documented);
    assertThat(VworkWebhookVerifier.verify(bytes("123"), bytes("<job><name>test</name></job>"), documented)).isTrue();
  }

  @Test void glvj09_aSignatureOverTheRawBodyOrTheWhitespaceStrippedBodyIsAccepted() {
    var key = bytes("synthetic-key");
    var body = bytes("{\n  \"event_type\": \"job_completed\",\n  \"resource_id\": 5\n}");
    assertThat(VworkWebhookVerifier.verify(key, body, VworkWebhookVerifier.sign(key, body))).isTrue();
    var stripped = VworkWebhookVerifier.stripWhitespace(body);
    assertThat(new String(stripped, StandardCharsets.UTF_8)).isEqualTo("{\"event_type\":\"job_completed\",\"resource_id\":5}");
    assertThat(VworkWebhookVerifier.verify(key, body, VworkWebhookVerifier.sign(key, stripped))).isTrue();
  }

  @Test void glvj09_aWrongKeyOrAlteredBodyIsRejected() {
    var key = bytes("synthetic-key");
    var body = bytes("{\"resource_id\":5}");
    var signature = VworkWebhookVerifier.sign(key, body);
    assertThat(VworkWebhookVerifier.verify(bytes("another-key"), body, signature)).isFalse();
    assertThat(VworkWebhookVerifier.verify(key, bytes("{\"resource_id\":6}"), signature)).isFalse();
    assertThat(VworkWebhookVerifier.verify(key, bytes("{\"resource_id\": 6}"), signature)).isFalse();
  }

  @Test void glvj09_aMissingMalformedOrShortSignatureIsRejected() {
    var key = bytes("synthetic-key");
    var body = bytes("{}");
    assertThat(VworkWebhookVerifier.verify(key, body, null)).isFalse();
    assertThat(VworkWebhookVerifier.verify(key, body, "")).isFalse();
    assertThat(VworkWebhookVerifier.verify(key, body, "not-hex")).isFalse();
    assertThat(VworkWebhookVerifier.verify(key, body, VworkWebhookVerifier.sign(key, body).substring(1))).isFalse();
    assertThat(VworkWebhookVerifier.verify(null, body, VworkWebhookVerifier.sign(key, body))).isFalse();
    assertThat(VworkWebhookVerifier.verify(new byte[0], body, VworkWebhookVerifier.sign(key, body))).isFalse();
    assertThat(VworkWebhookVerifier.verify(key, null, VworkWebhookVerifier.sign(key, body))).isFalse();
  }

  @Test void glvj09_theDigestMayBeUppercaseOrPaddedWithWhitespace() {
    var key = bytes("synthetic-key");
    var body = bytes("{}");
    var signature = VworkWebhookVerifier.sign(key, body);
    assertThat(VworkWebhookVerifier.verify(key, body, signature.toUpperCase())).isTrue();
    assertThat(VworkWebhookVerifier.verify(key, body, " " + signature + "\n")).isTrue();
  }
}
