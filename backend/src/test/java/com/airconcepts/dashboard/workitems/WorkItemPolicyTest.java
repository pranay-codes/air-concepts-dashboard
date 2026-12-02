package com.airconcepts.dashboard.workitems;

import static org.assertj.core.api.Assertions.assertThat;

import com.airconcepts.dashboard.security.Role;
import org.junit.jupiter.api.Test;

class WorkItemPolicyTest {
  private record Actor(Role role, boolean owner, boolean manager, boolean finance, boolean maySchedule) {}

  @Test void gl09_eachImplementedActionRespectsRoleStageAndLinkState() {
    var actors = new Actor[]{new Actor(Role.DIRECTOR, false, false, true, true),
        new Actor(Role.FINANCIAL_ADMIN, false, false, true, false),
        new Actor(Role.FINANCIAL_ADMIN, false, true, true, true),
        new Actor(Role.STANDARD_USER, false, true, false, true),
        new Actor(Role.STANDARD_USER, true, false, false, false),
        new Actor(Role.STANDARD_USER, false, false, false, false)};
    for (var actor : actors) for (var stage : WorkItemStage.values()) for (boolean linked : new boolean[]{false, true}) {
      assertThat(WorkItemPolicy.allowed(WorkItemAction.EDIT_NOTES, actor.role(), true, actor.owner(), actor.manager(), stage, linked))
          .isEqualTo(stage != WorkItemStage.CLOSED && (actor.finance() || actor.owner()));
      assertThat(WorkItemPolicy.allowed(WorkItemAction.CLOSE_LOST, actor.role(), true, actor.owner(), actor.manager(), stage, linked))
          .isEqualTo(stage == WorkItemStage.QUOTED && actor.finance());
      assertThat(WorkItemPolicy.allowed(WorkItemAction.CREATE_JOB, actor.role(), true, actor.owner(), actor.manager(), stage, linked))
          .isEqualTo(stage == WorkItemStage.TO_SCHEDULE && !linked && actor.maySchedule());
      assertThat(WorkItemPolicy.allowed(WorkItemAction.MARK_ACCEPTED, actor.role(), true, actor.owner(), actor.manager(), stage, linked))
          .isEqualTo(stage == WorkItemStage.QUOTED && !linked && actor.finance());
      for (var action : WorkItemAction.values())
        assertThat(WorkItemPolicy.allowed(action, actor.role(), false, actor.owner(), actor.manager(), stage, linked)).isFalse();
    }
  }

  @Test void glvj02_noServiceJobsActionIsAvailableOnceTheJobIsCreated() {
    for (var role : Role.values()) for (var action : WorkItemAction.values()) {
      if (action == WorkItemAction.EDIT_NOTES) continue;
      assertThat(WorkItemPolicy.allowed(action, role, true, true, true, WorkItemStage.JOB_CREATED, true)).isFalse();
    }
  }

  @Test void gl09_jobCreationRequiresDesignationAndAnUnlinkedSchedulableItem() {
    assertThat(WorkItemPolicy.allowed(WorkItemAction.CREATE_JOB, Role.STANDARD_USER, true, false, true,
        WorkItemStage.TO_SCHEDULE, false)).isTrue();
    assertThat(WorkItemPolicy.allowed(WorkItemAction.CREATE_JOB, Role.FINANCIAL_ADMIN, true, false, false,
        WorkItemStage.TO_SCHEDULE, false)).isFalse();
    assertThat(WorkItemPolicy.allowed(WorkItemAction.CREATE_JOB, Role.DIRECTOR, true, false, false,
        WorkItemStage.TO_SCHEDULE, true)).isFalse();
  }

  @Test void gl04_ownerCanEditOpenItemButInactiveUserAndClosedItemCannot() {
    assertThat(WorkItemPolicy.allowed(WorkItemAction.EDIT_NOTES, Role.STANDARD_USER, true, true, false,
        WorkItemStage.QUOTED, false)).isTrue();
    assertThat(WorkItemPolicy.allowed(WorkItemAction.EDIT_NOTES, Role.DIRECTOR, false, true, false,
        WorkItemStage.QUOTED, false)).isFalse();
    assertThat(WorkItemPolicy.allowed(WorkItemAction.EDIT_NOTES, Role.DIRECTOR, true, false, false,
        WorkItemStage.CLOSED, false)).isFalse();
  }

  @Test void gl08_onlyFinanceCanAcceptASentQuoteAndOnlyWhileQuoted() {
    assertThat(WorkItemPolicy.allowed(WorkItemAction.MARK_ACCEPTED, Role.FINANCIAL_ADMIN, true, false, false,
        WorkItemStage.QUOTED, false)).isTrue();
    assertThat(WorkItemPolicy.allowed(WorkItemAction.MARK_ACCEPTED, Role.DIRECTOR, true, false, false,
        WorkItemStage.QUOTED, false)).isTrue();
    assertThat(WorkItemPolicy.allowed(WorkItemAction.MARK_ACCEPTED, Role.STANDARD_USER, true, true, true,
        WorkItemStage.QUOTED, false)).isFalse();
    assertThat(WorkItemPolicy.allowed(WorkItemAction.MARK_ACCEPTED, Role.FINANCIAL_ADMIN, true, false, false,
        WorkItemStage.TO_SCHEDULE, false)).isFalse();
  }

  @Test void gl05_onlyFinanceCanCloseAQuotedItemAsLost() {
    assertThat(WorkItemPolicy.allowed(WorkItemAction.CLOSE_LOST, Role.FINANCIAL_ADMIN, true, false, false,
        WorkItemStage.QUOTED, false)).isTrue();
    assertThat(WorkItemPolicy.allowed(WorkItemAction.CLOSE_LOST, Role.STANDARD_USER, true, true, true,
        WorkItemStage.QUOTED, false)).isFalse();
    assertThat(WorkItemPolicy.allowed(WorkItemAction.CLOSE_LOST, Role.DIRECTOR, true, false, false,
        WorkItemStage.TO_SCHEDULE, false)).isFalse();
  }
}
