package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** DEF-006: the documented job update that sets an existing job's planned start and duration, and nothing else. */
class VworkPlannedTimeClientTest {
  private final VworkCredential credential = new VworkCredential("synthetic-key");
  private record Sent(String method, URI uri, String body, Map<String, String> headers) {}
  private static String job(String id) { return "<job><id>" + id + "</id><status>unassigned</status></job>"; }

  private VworkLiveClient replying(int status, String xml, List<Sent> calls) {
    return new VworkLiveClient(new VworkLiveClient.Transport() {
      @Override public VworkLiveClient.Response send(URI uri, Map<String, String> headers) { throw new AssertionError("a planned time is a write"); }
      @Override public VworkLiveClient.Response send(String method, URI uri, byte[] body, Map<String, String> headers) {
        calls.add(new Sent(method, uri, new String(body, StandardCharsets.UTF_8), headers));
        return new VworkLiveClient.Response(status, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
      }
    }, Clock.systemUTC());
  }

  @Test void def006_thePlannedStartIsSentInAucklandTimeWithItsOffsetAndTheDurationInSeconds() {
    var calls = new ArrayList<Sent>();
    // 21 Dec 2026 19:00 UTC is 22 Dec 2026 08:00 in Auckland (NZDT, +13:00).
    replying(200, job("8621412"), calls).updatePlannedTime(credential, "8621412", Instant.parse("2026-12-21T19:00:00Z"), 7200);
    var call = calls.getFirst();
    assertThat(call.method()).isEqualTo("PUT");
    assertThat(call.uri().getPath()).isEqualTo("/api/v5/jobs/8621412.xml");
    assertThat(call.headers()).containsEntry("Accept-Encoding", "gzip").containsEntry("Content-Type", "application/xml; charset=utf-8");
    assertThat(call.body()).contains("<job><planned_start_at>2026-12-22T08:00:00+13:00</planned_start_at><planned_duration>7200</planned_duration></job>");
  }

  @Test void def006_groupAndSiteAreReadFromProviderXml() {
    var client = new VworkLiveClient((uri, headers) -> {
      String xml = uri.getPath().endsWith("/groups/9.xml")
          ? "<group><id>9</id><user_ids>42, 78</user_ids></group>"
          : "<job><id>5</id><status>assigned</status><steps><step><location><formatted_address>Depot</formatted_address></location></step>"
              + "<step><name>Arrived on Site</name><location><formatted_address>Work site</formatted_address></location></step></steps></job>";
      return new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
    }, Clock.systemUTC());
    assertThat(client.workerInGroup(credential,"9","78")).isTrue();
    assertThat(client.workerInGroup(credential,"9","8")).isFalse();
    assertThat(client.job(credential,"5").siteAddress()).isEqualTo("Work site");
  }

  @Test void def006_listsOnlyMobileWorkersInTheEntitysGroupsAcrossPages() {
    var asked = new ArrayList<String>();
    var first = new StringBuilder("<users type=\"array\">");
    for (int id = 100; id < 150; id++) first.append("<user><id>").append(id).append("</id><name>Other</name></user>");
    first.append("</users>");
    var client = new VworkLiveClient((uri, headers) -> {
      asked.add(uri.getPath() + "?" + uri.getQuery().replaceFirst("api_key=[^&]*", ""));
      String xml = uri.getPath().endsWith("/groups/9.xml") ? "<group><id>9</id><user_ids>42, 78,79</user_ids></group>"
          : uri.getQuery().contains("&page=1&") ? first.toString()
          : "<users type=\"array\"><user><id>78</id><name>Zoe</name><permissions><mobile>full</mobile></permissions></user>"
              + "<user><id>42</id><name>Alex</name></user><user><id>79</id><name>Office</name><permissions><mobile>none</mobile></permissions></user>"
              + "<user><id>80</id><name>Elsewhere</name></user></users>";
      return new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
    }, Clock.systemUTC());
    assertThat(client.workers(credential, java.util.Set.of("9")))
        .containsExactly(new VworkClient.Worker("42", "Alex"), new VworkClient.Worker("78", "Zoe"));
    assertThat(asked).containsExactly("/api/v5/groups/9.xml?", "/api/v5/users.xml?&page=1&per_page=50", "/api/v5/users.xml?&page=2&per_page=50");
  }

  @Test void def006_aListThatIgnoresPagingIsReadOnceMoreAndNotRepeated() {
    var calls = new ArrayList<URI>();
    var users = new StringBuilder("<users>");
    for (int id = 1; id <= 50; id++) users.append("<user><id>").append(id).append("</id><name>W").append(id).append("</name></user>");
    users.append("</users>");
    var client = new VworkLiveClient((uri, headers) -> {
      calls.add(uri);
      return new VworkLiveClient.Response(200, Map.of(), (uri.getPath().contains("/groups/")
          ? "<group><id>9</id><user_ids>1,50</user_ids></group>" : users.toString()).getBytes(StandardCharsets.UTF_8));
    }, Clock.systemUTC());
    assertThat(client.workers(credential, java.util.Set.of("9"))).hasSize(2);
    assertThat(calls).hasSize(3);
  }

  @Test void def006_assignsTheWorkerAndRequiresConfirmationOfTheSameJobAndTime() {
    var calls = new ArrayList<Sent>();
    var start = Instant.parse("2026-12-21T19:00:00Z");
    String reply = "<job><id>5</id><status>assigned</status><worker_id>78</worker_id><planned_start_at>" + start + "</planned_start_at></job>";
    replying(200, reply, calls).assignPeriod(credential, "5", start, 3600, "78");
    assertThat(calls.getFirst().method()).isEqualTo("PUT");
    assertThat(calls.getFirst().body()).contains("<worker_id>78</worker_id>", "<planned_duration>3600</planned_duration>");
    assertThatThrownBy(() -> replying(200, job("5"), calls).assignPeriod(credential, "5", start, 3600, "78"))
        .isInstanceOf(VworkFailure.class);
  }

  @Test void fr02_jobNotesDeduplicateTypedDetailsAndRetainDistinctInstructions() {
    var contact = new VworkContactDetails("Alex","Doe","alex@example.invalid","027 123 1234",null,
        "1 Test St,", "1 Test St","Contact person: Alex Doe — alex@example.invalid\nMOBILE: 0271231234\nDEFAULT: 09 123 4321");
    var draft = new VworkClient.NewJob("Q","1","Repair",java.util.List.of(new VworkClient.ScopeLine("Repair","1"),
        new VworkClient.ScopeLine("Check filter","2")),"Cafe","Alex Doe","0271231234","1 Test St","Gate A").withContactDetails(contact);
    assertThat(VworkLiveClient.notesText(draft)).containsOnlyOnce("1 Test St").containsOnlyOnce("Repair")
        .containsOnlyOnce("Alex Doe").containsOnlyOnce("alex@example.invalid")
        .contains("09 123 4321","Check filter (qty 2)","Gate A").doesNotContain("Xero contact details","027 123 1234");
  }

  @Test void def006_noWorkerStatusOrOtherFieldIsSent() {
    var calls = new ArrayList<Sent>();
    replying(200, job("5"), calls).updatePlannedTime(credential, "5", Instant.parse("2026-07-01T21:30:00Z"), 3600);
    assertThat(calls.getFirst().body()).contains("2026-07-02T09:30:00+12:00")
        .doesNotContain("worker").doesNotContain("<status>").doesNotContain("<notes");
  }

  @Test void def006_invalidInputIsRejectedBeforeAnyRequest() {
    var calls = new ArrayList<Sent>();
    var client = replying(200, job("5"), calls);
    var start = Instant.parse("2026-12-21T19:00:00Z");
    assertThatThrownBy(() -> client.updatePlannedTime(credential, "5/../x", start, 60)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> client.updatePlannedTime(credential, "5", null, 60)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> client.updatePlannedTime(credential, "5", start, 0)).isInstanceOf(IllegalArgumentException.class);
    assertThat(calls).isEmpty();
  }

  @Test void def006_aRejectedUpdateOrAnotherJobsResponseIsAFailure() {
    var start = Instant.parse("2026-12-21T19:00:00Z");
    assertThatThrownBy(() -> replying(422, "<errors/>", new ArrayList<>()).updatePlannedTime(credential, "5", start, 60))
        .isInstanceOfSatisfying(VworkFailure.class, failure -> assertThat(failure.upstreamStatus()).isEqualTo(422));
    assertThatThrownBy(() -> replying(200, job("999"), new ArrayList<>()).updatePlannedTime(credential, "5", start, 60))
        .isInstanceOf(VworkFailure.class);
  }

  @Test void def006_theMockRecordsThePlannedTimeWithoutAssigningAWorker() {
    var mock = new MockVworkClient();
    var job = mock.manualJob(java.util.Set.of("9001"), List.of());
    var start = Instant.parse("2026-12-21T19:00:00Z");
    mock.updatePlannedTime(credential, job.id(), start, 5400);
    var read = mock.job(credential, job.id());
    assertThat(read.plannedStart()).isEqualTo(start);
    assertThat(read.workerName()).isNull();
    assertThat(read.status()).isEqualTo(VworkClient.Status.UNASSIGNED);
    assertThat(mock.plannedDuration(job.id())).isEqualTo(5400L);
  }
}
