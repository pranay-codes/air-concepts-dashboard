package com.airconcepts.dashboard.workitems;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.airconcepts.dashboard.web.ApiFailure;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OverviewMetricsTest {
  private static final UUID FINANCE = UUID.randomUUID();
  private static final OverviewMetrics.Period NOVEMBER =
      new OverviewMetrics.Period(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"));

  private static OverviewMetrics.Event event(String at, String source, String from, String to, UUID owner) {
    return new OverviewMetrics.Event(Instant.parse(at), source, from, to, owner);
  }

  /** Accepted 3 Nov and job created 5 Nov (Auckland dates). */
  private static List<OverviewMetrics.Event> journey() {
    return List.of(
        event("2026-11-02T20:00:00Z", "XERO_SYNC", "QUOTED", "TO_SCHEDULE", FINANCE),
        event("2026-11-04T20:00:00Z", "SYSTEM", "TO_SCHEDULE", "JOB_CREATED", FINANCE));
  }

  private static OverviewMetrics.Item item(boolean backfilled, String quoteDate, List<OverviewMetrics.Event> events) {
    return new OverviewMetrics.Item(backfilled, quoteDate == null ? null : LocalDate.parse(quoteDate), OverviewMetrics.milestones(events));
  }

  private static OverviewMetrics.OverviewCycleTime step(List<OverviewMetrics.Item> items, OverviewMetrics.Step step) {
    return OverviewMetrics.cycleTimes(items, NOVEMBER).stream().filter(row -> row.step() == step).findFirst().orElseThrow();
  }

  @Test void glDir03_measuresEachQuoteStepInAucklandCalendarDays() {
    var items = List.of(item(false, "2026-11-01", journey()));
    assertThat(step(items, OverviewMetrics.Step.QUOTE_TO_ACCEPTED).medianDays()).isEqualTo(2.0);
    assertThat(step(items, OverviewMetrics.Step.ACCEPTED_TO_JOB_CREATED).medianDays()).isEqualTo(2.0);
    assertThat(step(items, OverviewMetrics.Step.QUOTE_TO_JOB_CREATED).medianDays()).isEqualTo(4.0);
  }

  @Test void glvj02_eventsRecordedBeforeTheJobCreatedStageStillMarkTheJobAsCreated() {
    var legacy = List.of(
        event("2026-11-02T20:00:00Z", "XERO_SYNC", "QUOTED", "TO_SCHEDULE", FINANCE),
        event("2026-11-04T20:00:00Z", "VWORK_SYNC", "TO_SCHEDULE", "SCHEDULED", FINANCE));
    var milestones = OverviewMetrics.milestones(legacy);
    assertThat(milestones.accepted()).isEqualTo(Instant.parse("2026-11-02T20:00:00Z"));
    assertThat(milestones.jobCreated()).isEqualTo(Instant.parse("2026-11-04T20:00:00Z"));
  }

  @Test void glDir03_medianAndAverageUseEverySample() {
    var items = List.of(item(false, "2026-11-02", journey()), item(false, "2026-11-01", journey()),
        item(false, "2026-10-24", journey()));
    var row = step(items, OverviewMetrics.Step.QUOTE_TO_ACCEPTED);
    assertThat(row.sampleSize()).isEqualTo(3);
    assertThat(row.medianDays()).isEqualTo(2.0);
    assertThat(row.averageDays()).isEqualTo(4.3);
    assertThat(step(items.subList(0, 2), OverviewMetrics.Step.QUOTE_TO_ACCEPTED).medianDays()).isEqualTo(1.5);
  }

  @Test void glDir03_countsBackfilledAndMissingStartInsteadOfMeasuringThem() {
    var backfilled = step(List.of(item(true, "2026-11-01", journey())), OverviewMetrics.Step.QUOTE_TO_ACCEPTED);
    assertThat(backfilled.sampleSize()).isZero();
    assertThat(backfilled.medianDays()).isNull();
    assertThat(backfilled.excludedBackfilled()).isEqualTo(1);
    var undated = step(List.of(item(false, null, journey())), OverviewMetrics.Step.QUOTE_TO_JOB_CREATED);
    assertThat(undated.excludedNoStart()).isEqualTo(1);
  }

  @Test void glDir03_aStepFinishedBeforeItStartedIsOutOfOrderNotNegative() {
    var events = List.of(
        event("2026-11-03T20:00:00Z", "XERO_SYNC", "QUOTED", "TO_SCHEDULE", FINANCE),
        event("2026-11-04T20:00:00Z", "SYSTEM", "TO_SCHEDULE", "JOB_CREATED", FINANCE));
    var row = step(List.of(item(false, "2026-11-10", events)), OverviewMetrics.Step.QUOTE_TO_ACCEPTED);
    assertThat(row.sampleSize()).isZero();
    assertThat(row.excludedOutOfOrder()).isEqualTo(1);
  }

  @Test void glDir03_onlyStepsFinishedInThePeriodAreCounted() {
    var october = List.of(
        event("2026-10-02T20:00:00Z", "XERO_SYNC", "QUOTED", "TO_SCHEDULE", FINANCE),
        event("2026-10-04T20:00:00Z", "SYSTEM", "TO_SCHEDULE", "JOB_CREATED", FINANCE));
    assertThat(step(List.of(item(false, "2026-10-01", october)), OverviewMetrics.Step.QUOTE_TO_ACCEPTED).sampleSize()).isZero();
  }

  @Test void gl24_countsTheLatestClosureOfAReopenedItem() {
    var events = List.of(
        event("2026-10-03T20:00:00Z", "XERO_SYNC", "QUOTED", "CLOSED", FINANCE),
        event("2026-10-20T20:00:00Z", "XERO_SYNC", "CLOSED", "QUOTED", FINANCE),
        event("2026-11-04T20:00:00Z", "XERO_SYNC", "QUOTED", "CLOSED", FINANCE));
    assertThat(OverviewMetrics.milestones(events).closed()).isEqualTo(Instant.parse("2026-11-04T20:00:00Z"));
  }

  @Test void glDir06_periodDefaultsToThirtyDaysAndRejectsBadRanges() {
    var today = LocalDate.parse("2026-11-25");
    assertThat(OverviewMetrics.period(null, null, today))
        .isEqualTo(new OverviewMetrics.Period(LocalDate.parse("2026-10-27"), today));
    assertThat(OverviewMetrics.period(today.minusDays(365), today, today).from()).isEqualTo(today.minusDays(365));
    assertThatThrownBy(() -> OverviewMetrics.period(today, today.minusDays(1), today)).isInstanceOf(ApiFailure.class)
        .extracting(failure -> ((ApiFailure) failure).code()).isEqualTo("INVALID_PERIOD");
    assertThatThrownBy(() -> OverviewMetrics.period(today.minusDays(366), today, today)).isInstanceOf(ApiFailure.class);
  }
}
