package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** ENV-VWORK-01: what each environment sends to and accepts from a shared vWork account. */
class VworkEnvironmentClientTest {
  private static final String MARKER = "[TEST ENVIRONMENT JOB] Do not action.";
  private final VworkCredential credential = new VworkCredential("synthetic");

  private static VworkClient.NewJob draft(String description) {
    return new VworkClient.NewJob("QU-23", "1", description, List.of()).withCustomerThirdPartyId("123");
  }

  private static String payload(VworkEnvironment environment) {
    return new String(VworkLiveClient.clonePayload(draft("Task"), environment), StandardCharsets.UTF_8);
  }

  private static String job(String id, String reference, String note) {
    return "<job><id>" + id + "</id><status>unassigned</status><third_party_id>" + reference + "</third_party_id>"
        + "<notes type=\"array\"><note><body>" + note + "</body></note></notes></job>";
  }

  private static VworkLiveClient replying(VworkEnvironment environment, String xml, List<URI> calls) {
    return new VworkLiveClient((uri, headers) -> {
      calls.add(uri);
      return new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
    }, Clock.systemUTC(), environment);
  }

  @Test void envVwork01_testMarksTheJobAndPrefixesTheThirdPartyId() {
    assertThat(payload(VworkEnvironment.TEST))
        .contains("<third_party_id>TEST-QU-23</third_party_id>", "<body>" + MARKER + "\n");
  }

  @Test void envVwork01_liveSendsThePlainQuoteNumberAndNoMarker() {
    assertThat(payload(VworkEnvironment.LIVE))
        .contains("<third_party_id>QU-23</third_party_id>").doesNotContain("TEST");
  }

  @Test void envVwork01_aJobWithNoOtherNotesStillCarriesTheMarker() {
    var bare = new VworkClient.NewJob("QU-23", "1", null, List.of()).withCustomerThirdPartyId("123");
    assertThat(new String(VworkLiveClient.clonePayload(bare, VworkEnvironment.TEST), StandardCharsets.UTF_8))
        .contains("<body>" + MARKER + "</body>");
  }

  @Test void envVwork01_theLengthLimitLeavesRoomForTheMarker() {
    assertThatThrownBy(() -> VworkLiveClient.notesText(draft("x".repeat(7980)))).isInstanceOf(IllegalArgumentException.class);
    assertThat(VworkLiveClient.notesText(draft("x".repeat(7900)))).hasSizeLessThan(8000 - MARKER.length());
  }

  @Test void envVwork01_testReadsTheQuoteNumberWithoutThePrefix() {
    var client = replying(VworkEnvironment.TEST, job("17", "TEST-QU-23", MARKER), new ArrayList<>());
    var read = client.job(credential, "17");
    assertThat(read.reference()).isEqualTo("QU-23");
    assertThat(client.ignores(read)).isFalse();
  }

  @Test void envVwork01_testSearchesByThePrefixedIdAndIgnoresAnUnmarkedResult() {
    var calls = new ArrayList<URI>();
    var marked = replying(VworkEnvironment.TEST, job("17", "TEST-QU-23", MARKER), calls);
    assertThat(marked.findByReference(credential, "QU-23")).extracting(VworkClient.Job::reference).containsExactly("QU-23");
    assertThat(calls.getFirst().getPath()).endsWith("/jobs/TEST-QU-23.xml");

    var unmarked = replying(VworkEnvironment.TEST, job("18", "TEST-QU-23", "typed by hand"), new ArrayList<>());
    assertThat(unmarked.findByReference(credential, "QU-23")).isEmpty();
  }

  @Test void envVwork01_liveNeverSeesATestJobUnderItsOwnQuoteNumber() {
    var calls = new ArrayList<URI>();
    var client = replying(VworkEnvironment.LIVE, job("17", "QU-23", MARKER), calls);
    assertThat(client.findByReference(credential, "QU-23")).isEmpty();
    assertThat(calls.getFirst().getPath()).endsWith("/jobs/QU-23.xml");
  }

  private static VworkClient.Job read(String reference, List<String> notes) {
    return new VworkClient.Job("1", reference, null, null, VworkClient.Status.UNASSIGNED, null, null, (Instant) null,
        Set.of("9001"), notes);
  }

  @Test void envVwork01_eachEnvironmentIgnoresTheOthersJobs() {
    var marked = read("QU-1", List.of("Bring a ladder", MARKER));
    var prefixed = read("TEST-QU-1", List.of("marker removed by hand"));
    var plain = read("QU-1", List.of("Ref QU-1"));
    assertThat(VworkEnvironment.LIVE.ignores(marked)).isTrue();
    assertThat(VworkEnvironment.LIVE.ignores(prefixed)).isTrue();
    assertThat(VworkEnvironment.LIVE.ignores(plain)).isFalse();
    assertThat(VworkEnvironment.TEST.ignores(marked)).isFalse();
    assertThat(VworkEnvironment.TEST.ignores(plain)).isTrue();
    assertThat(VworkEnvironment.UNSEPARATED.ignores(marked)).isFalse();
    assertThat(VworkEnvironment.UNSEPARATED.ignores(plain)).isFalse();
  }

  @Test void envVwork01_onlyTestAndLiveAreAcceptedSettingValues() {
    assertThat(VworkEnvironment.parse("test")).isEqualTo(VworkEnvironment.TEST);
    assertThat(VworkEnvironment.parse("live")).isEqualTo(VworkEnvironment.LIVE);
    assertThat(VworkEnvironment.parse("")).isEqualTo(VworkEnvironment.UNSEPARATED);
    assertThatThrownBy(() -> VworkEnvironment.parse("prod")).isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("VWORK_ENVIRONMENT");
  }
}
