package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** GL-VJ-05, GL-VJ-06: the documented `PUT /v5/jobs/{id}.xml` call that appends one note to an existing job. */
class VworkNoteClientTest {
  private final VworkCredential credential = new VworkCredential("synthetic-key");
  private record Sent(String method, URI uri, String body, Map<String, String> headers) {}

  private static String job(String id) { return "<job><id>" + id + "</id><status>completed</status><notes type=\"array\"/></job>"; }

  private VworkLiveClient replying(int status, String xml, List<Sent> calls) {
    return new VworkLiveClient(new VworkLiveClient.Transport() {
      @Override public VworkLiveClient.Response send(URI uri, Map<String, String> headers) { throw new AssertionError("a note is a write"); }
      @Override public VworkLiveClient.Response send(String method, URI uri, byte[] body, Map<String, String> headers) {
        calls.add(new Sent(method, uri, new String(body, StandardCharsets.UTF_8), headers));
        return new VworkLiveClient.Response(status, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
      }
    }, Clock.systemUTC());
  }

  @Test void glvj06_theNoteIsSentAsAnUpdateOfThatJobWithTheDocumentedNoteArray() {
    var calls = new ArrayList<Sent>();
    replying(200, job("8621412"), calls).addNote(credential, "8621412", "Invoiced in Xero: INV-001234 on 02 December 2026.");
    var call = calls.getFirst();
    assertThat(call.method()).isEqualTo("PUT");
    assertThat(call.uri().getPath()).isEqualTo("/api/v5/jobs/8621412.xml");
    assertThat(call.uri().getQuery()).isEqualTo("api_key=synthetic-key");
    assertThat(call.headers()).containsEntry("Accept-Encoding", "gzip").containsEntry("Content-Type", "application/xml; charset=utf-8");
    assertThat(call.body()).contains("<notes type=\"array\"><note><body>Invoiced in Xero: INV-001234 on 02 December 2026.</body></note></notes>");
    // Only the note is sent, so every other job field is left alone.
    assertThat(call.body()).doesNotContain("<status>").doesNotContain("<steps").doesNotContain("<third_party_id>");
  }

  @Test void glvj06_theNoteTextIsEscapedSoItCannotInjectXml() {
    var calls = new ArrayList<Sent>();
    replying(200, job("5"), calls).addNote(credential, "5", "a <b>&</b> \"c\"");
    assertThat(calls.getFirst().body()).contains("<body>a &lt;b&gt;&amp;&lt;/b&gt; &quot;c&quot;</body>");
  }

  @Test void glvj06_aJobIdThatIsNotNumericOrABlankNoteIsRejectedBeforeAnyRequest() {
    var calls = new ArrayList<Sent>();
    var client = replying(200, job("5"), calls);
    assertThatThrownBy(() -> client.addNote(credential, "5/../x", "note")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> client.addNote(credential, null, "note")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> client.addNote(credential, "5", " ")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> client.addNote(credential, "5", "x".repeat(1001))).isInstanceOf(IllegalArgumentException.class);
    assertThat(calls).isEmpty();
  }

  @Test void glvj06_aRejectedUpdateSurfacesItsStatusWithoutTheProviderBody() {
    var calls = new ArrayList<Sent>();
    assertThatThrownBy(() -> replying(422, "<errors><error><message>secret detail</message></error></errors>", calls).addNote(credential, "5", "note"))
        .isInstanceOfSatisfying(VworkFailure.class, failure -> {
          assertThat(failure.upstreamStatus()).isEqualTo(422);
          assertThat(failure.getMessage()).doesNotContain("secret");
        });
    assertThatThrownBy(() -> replying(429, "", calls).addNote(credential, "5", "note")).isInstanceOfSatisfying(VworkFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_RATE_LIMITED"));
  }

  @Test void glvj06_aResponseForADifferentJobIsNotTrusted() {
    assertThatThrownBy(() -> replying(200, job("999"), new ArrayList<>()).addNote(credential, "5", "note")).isInstanceOf(VworkFailure.class);
  }

  @Test void glvj06_aTransportFailureLeavesTheOutcomeUnknownWithStatusZero() {
    var client = new VworkLiveClient(new VworkLiveClient.Transport() {
      @Override public VworkLiveClient.Response send(URI uri, Map<String, String> headers) { throw new AssertionError(); }
      @Override public VworkLiveClient.Response send(String method, URI uri, byte[] body, Map<String, String> headers) throws Exception {
        throw new java.io.IOException("timed out");
      }
    }, Clock.systemUTC());
    assertThatThrownBy(() -> client.addNote(credential, "5", "note")).isInstanceOfSatisfying(VworkFailure.class,
        failure -> assertThat(failure.upstreamStatus()).isZero());
  }

  @Test void glvj03_aJobsCustomerAndDescriptionAreReadWhenVworkReportsThem() {
    var xml = "<job><id>5</id><status>assigned</status><customer_name>Acme Ltd</customer_name><description>Heat pump service</description></job>";
    var parsed = replying(200, xml, new ArrayList<>());
    var read = new VworkLiveClient((uri, headers) -> new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8)), Clock.systemUTC())
        .job(credential, "5");
    assertThat(read.customerName()).isEqualTo("Acme Ltd");
    assertThat(read.description()).isEqualTo("Heat pump service");
    assertThat(read.toString()).doesNotContain("Acme");
    assertThat(parsed).isNotNull();
  }

  @Test void glvj03_aJobWithoutThoseFieldsSimplyHasNone() {
    var xml = "<job><id>5</id><status>assigned</status></job>";
    var read = new VworkLiveClient((uri, headers) -> new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8)), Clock.systemUTC())
        .job(credential, "5");
    assertThat(read.customerName()).isNull();
    assertThat(read.description()).isNull();
  }

  @Test void glvj06_theMockProviderAppendsAndKeepsExistingNotes() {
    var mock = new MockVworkClient();
    var job = mock.manualJob(java.util.Set.of("9001"), List.of("Technician note"));
    mock.addNote(credential, job.id(), "Draft Xero invoice created: INV-1 on 02 December 2026.");
    assertThat(mock.job(credential, job.id()).notes()).containsExactly("Technician note", "Draft Xero invoice created: INV-1 on 02 December 2026.");
    assertThatThrownBy(() -> mock.addNote(credential, "missing", "x")).isInstanceOf(VworkFailure.class);
    assertThatThrownBy(() -> mock.addNote(credential, job.id(), " ")).isInstanceOf(VworkFailure.class);
  }
}
