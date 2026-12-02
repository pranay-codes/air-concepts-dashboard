package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** GL-VJ-09: the payload only names the job to re-read; it is read tolerantly and never trusted for anything else. */
class VworkWebhookEventTest {
  private static java.util.Optional<VworkWebhookEvent> parse(String json) { return VworkWebhookEvent.parse(json.getBytes(StandardCharsets.UTF_8)); }

  @Test void glvj09_aJobEventNamesItsJobByResourceId() {
    var event = parse("{\"transaction_id\":\"t-1\",\"event_type\":\"job_completed\",\"event_time\":\"2026-12-02T01:00:00Z\","
        + "\"resource\":\"Job\",\"resource_id\":8621412,\"account_id\":1}").orElseThrow();
    assertThat(event.jobId()).isEqualTo("8621412");
    assertThat(event.transactionId()).isEqualTo("t-1");
    assertThat(event.eventType()).isEqualTo("job_completed");
    assertThat(event.eventTime()).hasToString("2026-12-02T01:00:00Z");
  }

  @Test void glvj09_aStepEventNamesItsJobByTheFlatOrNestedJobId() {
    assertThat(parse("{\"resource\":\"Step\",\"resource_id\":25062292,\"data_job_id\":8621412}").orElseThrow().jobId()).isEqualTo("8621412");
    assertThat(parse("{\"resource\":\"Step\",\"resource_id\":25062292,\"data\":{\"job_id\":8621413}}").orElseThrow().jobId()).isEqualTo("8621413");
  }

  @Test void glvj09_aStepsOwnIdIsNeverMistakenForAJobId() {
    assertThat(parse("{\"resource\":\"Step\",\"resource_id\":25062292}").orElseThrow().jobId()).isNull();
    assertThat(parse("{\"resource\":\"User\",\"resource_id\":7}").orElseThrow().jobId()).isNull();
  }

  @Test void glvj09_aNonNumericJobIdIsNotAJob() {
    assertThat(parse("{\"resource\":\"Job\",\"resource_id\":\"abc; drop table\"}").orElseThrow().jobId()).isNull();
  }

  @Test void glvj09_xmlOrGarbageIsNotReadAndOversizedFieldsAreCut() {
    assertThat(parse("<job><id>5</id></job>")).isEmpty();
    assertThat(parse("[1,2]")).isEmpty();
    assertThat(parse("not json")).isEmpty();
    var long_ = parse("{\"event_type\":\"" + "x".repeat(500) + "\",\"resource\":\"Job\",\"resource_id\":5}").orElseThrow();
    assertThat(long_.eventType()).hasSize(80);
  }

  @Test void glvj09_anUnparseableEventTimeIsIgnoredRatherThanRejected() {
    assertThat(parse("{\"event_time\":\"yesterday\",\"resource\":\"Job\",\"resource_id\":5}").orElseThrow().eventTime()).isNull();
  }
}
