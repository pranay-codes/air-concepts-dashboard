package com.airconcepts.dashboard.workitems;

import static org.assertj.core.api.Assertions.assertThat;

import com.airconcepts.dashboard.security.Role;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MyWorkServiceTest {
  @Test void quoteUer01_designatedManagerSeesAnUnlinkedQuoteOwnedBySomeoneElse() {
    var actor = UUID.randomUUID();
    var unlinked = new MyWorkService.Candidate(null, WorkItemStage.QUOTED, UUID.randomUUID(),
        LocalDate.now(), Set.of(), true, true);
    assertThat(MyWorkService.classify(unlinked, actor, Role.STANDARD_USER, LocalDate.now()))
        .isEqualTo(MyWorkService.Bucket.NEEDS_ACTION);
  }
  @Test void quoteUer01_attentionRemainsVisibleForAnUnlinkedQuote() {
    var actor = UUID.randomUUID();
    var unlinked = new MyWorkService.Candidate(null, WorkItemStage.QUOTED, UUID.randomUUID(),
        LocalDate.now(), Set.of("OPERATION_UNKNOWN"), true, true);
    assertThat(MyWorkService.classify(unlinked, actor, Role.STANDARD_USER, LocalDate.now()))
        .isEqualTo(MyWorkService.Bucket.ATTENTION);
    assertThat(MyWorkService.classify(unlinked, actor, Role.FINANCIAL_ADMIN, LocalDate.now()))
        .isEqualTo(MyWorkService.Bucket.ATTENTION);
  }
  private final UUID actor = UUID.randomUUID(), other = UUID.randomUUID();
  private final LocalDate today = LocalDate.of(2026, 11, 19);
  private MyWorkService.Candidate item(WorkItemStage stage, UUID owner, LocalDate followUp, Set<String> attention, boolean designated) {
    return new MyWorkService.Candidate(null, stage, owner, followUp, attention, designated);
  }

  @Test void gl10_quotedWorkIsClassifiedByAucklandFollowUpDate() {
    assertThat(MyWorkService.classify(item(WorkItemStage.QUOTED, actor, today, Set.of(), false), actor, Role.STANDARD_USER, today))
        .isEqualTo(MyWorkService.Bucket.NEEDS_ACTION);
    assertThat(MyWorkService.classify(item(WorkItemStage.QUOTED, actor, today.plusDays(1), Set.of(), false), actor, Role.STANDARD_USER, today))
        .isEqualTo(MyWorkService.Bucket.WAITING);
    assertThat(MyWorkService.classify(item(WorkItemStage.TO_SCHEDULE, actor, null, Set.of(), false), actor, Role.STANDARD_USER, today))
        .isEqualTo(MyWorkService.Bucket.NEEDS_ACTION);
  }

  @Test void glvj08_aCreatedJobIsNotOutstandingServiceJobsWork() {
    assertThat(MyWorkService.classify(item(WorkItemStage.JOB_CREATED, actor, null, Set.of(), false), actor, Role.DIRECTOR, today))
        .isEqualTo(MyWorkService.Bucket.IGNORE);
    assertThat(MyWorkService.classify(item(WorkItemStage.JOB_CREATED, actor, null, Set.of("OPERATION_UNKNOWN"), false), actor, Role.DIRECTOR, today))
        .isEqualTo(MyWorkService.Bucket.IGNORE);
  }

  @Test void gl10_attentionRequiresOwnerDirectorOrUnownedDesignation() {
    var alert = Set.of("NO_SERVICE_MANAGER");
    assertThat(MyWorkService.classify(item(WorkItemStage.TO_SCHEDULE, other, null, alert, false), actor, Role.DIRECTOR, today)).isEqualTo(MyWorkService.Bucket.ATTENTION);
    assertThat(MyWorkService.classify(item(WorkItemStage.TO_SCHEDULE, null, null, alert, true), actor, Role.STANDARD_USER, today)).isEqualTo(MyWorkService.Bucket.ATTENTION);
    assertThat(MyWorkService.classify(item(WorkItemStage.TO_SCHEDULE, other, null, alert, true), actor, Role.STANDARD_USER, today)).isEqualTo(MyWorkService.Bucket.IGNORE);
    assertThat(MyWorkService.classify(item(WorkItemStage.CLOSED, actor, null, alert, false), actor, Role.DIRECTOR, today)).isEqualTo(MyWorkService.Bucket.IGNORE);
    assertThat(MyWorkService.classify(item(WorkItemStage.QUOTED, other, null, Set.of(), false), actor, Role.STANDARD_USER, today)).isEqualTo(MyWorkService.Bucket.IGNORE);
  }
}
