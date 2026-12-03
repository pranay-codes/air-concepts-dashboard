package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** GL-COMPLETE-01 to 05: documented v5 groups, notes, step completion and incremental search. */
@ExtendWith(OutputCaptureExtension.class)
class VworkCompletionClientTest {
  private final VworkCredential credential = new VworkCredential("synthetic-key");

  private static VworkLiveClient replying(String xml, List<URI> calls) {
    return new VworkLiveClient((uri, headers) -> {
      calls.add(uri);
      return new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
    }, Clock.systemUTC());
  }

  private static String completedJob(String id) {
    return "<job><id>" + id + "</id><status>completed</status><third_party_id>J-9</third_party_id>"
        + "<group_ids>101, 102</group_ids><worker_name>Synthetic worker</worker_name>"
        + "<notes type=\"array\"><note><body>Ref: QU-0123</body></note><note><body>Second note</body></note></notes>"
        + "<steps type=\"array\"><step><id>1</id><name>Start</name><completed_at>2026-11-30T01:00:00+00:00</completed_at></step>"
        + "<step><id>2</id><name>Finish</name><completed_at>2026-11-30T03:30:00+13:00</completed_at></step></steps></job>";
  }

  @Test void gl_complete_02_parsesGroupIdsNotesAndCompletionFromTheLatestStep() {
    var job = replying(completedJob("9"), new ArrayList<>()).job(credential, "9");
    assertThat(job.groupIds()).containsExactlyInAnyOrder("101", "102");
    assertThat(job.notes()).containsExactly("Ref: QU-0123", "Second note");
    // 03:30 at +13:00 is 14:30 UTC on 29 November, so the 01:00 UTC step on 30 November is the latest.
    assertThat(job.completedAt()).isEqualTo(Instant.parse("2026-11-30T01:00:00Z"));
    assertThat(job.toString()).doesNotContain("QU-0123");
  }

  @Test void gl_complete_05_jobWithoutCompletedStepsHasNoCompletionTime() {
    var xml = "<job><id>9</id><status>assigned</status><steps type=\"array\"><step><id>1</id><name>Start</name></step></steps></job>";
    var job = replying(xml, new ArrayList<>()).job(credential, "9");
    assertThat(job.completedAt()).isNull();
    assertThat(job.groupIds()).isEmpty();
    assertThat(job.notes()).isEmpty();
  }

  @Test void gl_complete_02_rejectsMalformedGroupIds() {
    var xml = "<job><id>9</id><status>assigned</status><group_ids>101,abc</group_ids></job>";
    assertThatThrownBy(() -> replying(xml, new ArrayList<>()).job(credential, "9")).isInstanceOf(VworkFailure.class);
  }

  @Test void gl_complete_03_incrementalSearchUsesDocumentedFiltersAndPaging() {
    var calls = new ArrayList<URI>();
    var page = "<jobs type=\"array\" current_page=\"2\" per_page=\"200\" total_pages=\"2\" total_entries=\"201\">"
        + completedJob("9") + "</jobs>";
    var client = replying(page, calls);
    var result = client.updatedSince(credential, new TreeSet<>(Set.of("102", "101")), Instant.parse("2026-11-30T00:00:00Z"), 2);
    assertThat(result.jobs()).singleElement().satisfies(job -> assertThat(job.id()).isEqualTo("9"));
    assertThat(result.totalPages()).isEqualTo(2);
    var uri = calls.getFirst();
    assertThat(uri.getRawPath()).endsWith("/api/v5/jobs.xml");
    var query = URLDecoder.decode(uri.getRawQuery(), StandardCharsets.UTF_8);
    assertThat(query).contains("group_ids=101,102", "updated_at=2026-11-30T00:00:00+00:00", "sort_by=updated_at",
        "sort_dir=asc", "page=2", "per_page=200");
    assertThat(uri.getRawQuery()).contains("updated_at=2026-11-30T00%3A00%3A00%2B00%3A00");
  }

  private static String jobs(int currentPage, String perPage, int totalPages, int totalEntries, String... ids) {
    var body = new StringBuilder("<jobs type=\"array\" current_page=\"" + currentPage + "\" per_page=\"" + perPage
        + "\" total_pages=\"" + totalPages + "\" total_entries=\"" + totalEntries + "\">");
    for (String id : ids) body.append(completedJob(id));
    return body.append("</jobs>").toString();
  }

  private static VworkClient.Page search(String xml) {
    return replying(xml, new ArrayList<>()).updatedSince(new VworkCredential("synthetic-key"), Set.of("101"), Instant.EPOCH, 1);
  }

  /** Observed on the account: per_page is the number of jobs returned, not the 200 asked for (docs/spikes/gl-vwork-api.md). */
  @Test void gl_vj_04_acceptsThePageSizeVworkReportsWhenFewerJobsMatch() {
    var result = search(jobs(1, "2", 1, 2, "8", "9"));
    assertThat(result.jobs()).extracting(VworkClient.Job::id).containsExactly("8", "9");
    assertThat(result.totalPages()).isEqualTo(1);
  }

  @Test void gl_vj_04_acceptsAnEmptySearchResult() {
    assertThat(search(jobs(1, "0", 0, 0)).jobs()).isEmpty();
    assertThat(search(jobs(1, "0", 1, 0)).jobs()).isEmpty();
  }

  @Test void gl_vj_04_rejectsPageSizesThatContradictTheRequestOrTheJobs() {
    assertThatThrownBy(() -> search(jobs(1, "201", 1, 1, "9"))).isInstanceOf(VworkFailure.class);
    assertThatThrownBy(() -> search(jobs(1, "-1", 1, 0))).isInstanceOf(VworkFailure.class);
    assertThatThrownBy(() -> search(jobs(1, "1", 1, 2, "8", "9"))).isInstanceOf(VworkFailure.class);
    assertThatThrownBy(() -> search(jobs(1, "0", 1, 1, "9"))).isInstanceOf(VworkFailure.class);
    assertThatThrownBy(() -> search(jobs(2, "1", 2, 2, "9"))).isInstanceOf(VworkFailure.class);
  }

  @Test void gl_vj_04_logsWhichCheckRejectedASearchWithoutThePayload(CapturedOutput output) {
    var bad = "<jobs current_page=\"1\" per_page=\"1\" total_pages=\"1\" total_entries=\"1\"><job><id>9</id>"
        + "<status>assigned</status><group_ids>101,abc</group_ids><customer_name>Synthetic customer</customer_name></job></jobs>";
    assertThatThrownBy(() -> search(bad)).isInstanceOf(VworkFailure.class);
    assertThat(output.getAll()).contains("group_ids", "job 9").doesNotContain("Synthetic customer", "synthetic-key", "abc");
  }

  @Test void gl_complete_03_incrementalSearchRequiresGroups() {
    var client = replying("<jobs/>", new ArrayList<>());
    assertThatThrownBy(() -> client.updatedSince(credential, Set.of(), Instant.EPOCH, 1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> client.updatedSince(credential, Set.of("1; drop"), Instant.EPOCH, 1)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test void gl_complete_01_listsGroupsFromTheDocumentedEndpoint() {
    var calls = new ArrayList<URI>();
    var xml = "<groups type=\"array\"><group><id>101</id><name>HotAS Heat Pumps</name></group>"
        + "<group><id>102</id><name>Air Concepts Services</name></group></groups>";
    var groups = replying(xml, calls).groups(credential);
    assertThat(groups).containsExactly(new VworkClient.Group("101", "HotAS Heat Pumps"), new VworkClient.Group("102", "Air Concepts Services"));
    assertThat(calls.getFirst().getRawPath()).isEqualTo("/api/v5/groups.xml");
  }

  @Test void gl_complete_01_rejectsUnexpectedGroupResponses() {
    assertThatThrownBy(() -> replying("<groups><user><id>1</id></user></groups>", new ArrayList<>()).groups(credential))
        .isInstanceOf(VworkFailure.class);
    assertThatThrownBy(() -> replying("<groups><group><id>x</id><name>A</name></group></groups>", new ArrayList<>()).groups(credential))
        .isInstanceOf(VworkFailure.class);
  }

  @Test void gl_complete_03_mockFiltersByGroupAndUpdateTime() {
    var mock = new MockVworkClient();
    var ours = mock.manualJob(Set.of("101"), List.of("Ref: QU-1"));
    mock.manualJob(Set.of("999"), List.of("Ref: QU-2"));
    var page = mock.updatedSince(credential, Set.of("101"), Instant.EPOCH, 1);
    assertThat(page.jobs()).extracting(VworkClient.Job::id).containsExactly(ours.id());
    assertThat(mock.updatedSince(credential, Set.of("101"), Instant.now().plusSeconds(60), 1).jobs()).isEmpty();
    assertThat(mock.groups(credential)).isNotEmpty();
  }
}
