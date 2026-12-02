package com.airconcepts.dashboard.workitems;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StageMachineTest {
  private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private static final UUID MANAGER = UUID.fromString("00000000-0000-0000-0000-000000000002");
  private static final StageMachine.Settings SETTINGS = new StageMachine.Settings(OWNER, true, MANAGER, true);
  private static final StageMachine.InitialContext LATER = new StageMachine.InitialContext(true, false, true, false);

  private StageMachine.State item(WorkItemStage stage, boolean job) {
    return new StageMachine.State(stage, OWNER, null, null, job, Set.of());
  }

  @Test void glvj02_workflowEndsAtJobCreatedOnceAJobIsLinked() {
    for (var stage : new WorkItemStage[]{WorkItemStage.QUOTED, WorkItemStage.TO_SCHEDULE}) {
      var result = StageMachine.apply(item(stage, false), new StageMachine.LinkJob(), SETTINGS);
      assertThat(result.state().stage()).isEqualTo(WorkItemStage.JOB_CREATED);
      assertThat(result.state().jobLinked()).isTrue();
      assertThat(result.event()).isEqualTo("JOB_CREATED");
    }
  }

  @Test void glvj02_linkingClearsOnlyTheHandOffCodesAndKeepsTheOwner() {
    var codes = new StageMachine.State(WorkItemStage.TO_SCHEDULE, null, null, null, false,
        Set.of("NO_SERVICE_MANAGER", "OWNER_INACTIVE", "OPERATION_UNKNOWN"));
    var result = StageMachine.apply(codes, new StageMachine.LinkJob(), SETTINGS);
    assertThat(result.state().attention()).containsExactly("OPERATION_UNKNOWN");
    assertThat(result.state().ownerId()).isNull();
  }

  @Test void glvj02_aJobCanOnlyBeLinkedOnceAndNeverToAClosedItem() {
    assertThatIllegalArgumentException().isThrownBy(() -> StageMachine.apply(item(WorkItemStage.JOB_CREATED, true), new StageMachine.LinkJob(), SETTINGS));
    var closed = new StageMachine.State(WorkItemStage.CLOSED, OWNER, "LOST", "Declined", false, Set.of());
    assertThatIllegalArgumentException().isThrownBy(() -> StageMachine.apply(closed, new StageMachine.LinkJob(), SETTINGS));
  }

  @Test void glvj02_xeroQuoteStatusNeverMovesAJobCreatedItem() {
    var created = item(WorkItemStage.JOB_CREATED, true);
    for (var status : StageMachine.QuoteStatus.values()) {
      var result = StageMachine.apply(created, new StageMachine.QuoteObserved(status), SETTINGS);
      assertThat(result.state()).isEqualTo(created);
      assertThat(result.event()).isNull();
    }
  }

  @Test void glvj02_invoicedQuoteDoesNotChangeTheWorkflowStage() {
    var quoted = item(WorkItemStage.QUOTED, false);
    var result = StageMachine.apply(quoted, new StageMachine.QuoteObserved(StageMachine.QuoteStatus.INVOICED), SETTINGS);
    assertThat(result.state()).isEqualTo(quoted);
    assertThat(result.event()).isNull();
    var toSchedule = item(WorkItemStage.TO_SCHEDULE, false);
    assertThat(StageMachine.apply(toSchedule, new StageMachine.QuoteObserved(StageMachine.QuoteStatus.INVOICED), SETTINGS).state()).isEqualTo(toSchedule);
  }

  @Test void glvj02_aNewInvoicedQuoteIsAnAcceptedQuoteAwaitingItsJobAndFirstSyncSkipsIt() {
    var created = StageMachine.create(StageMachine.QuoteStatus.INVOICED, LATER, SETTINGS).orElseThrow();
    assertThat(created.state().stage()).isEqualTo(WorkItemStage.TO_SCHEDULE);
    assertThat(created.state().ownerId()).isEqualTo(MANAGER);
    assertThat(created.state().attention()).doesNotContain("QUOTE_INVOICED_IN_XERO");
    assertThat(StageMachine.create(StageMachine.QuoteStatus.INVOICED, new StageMachine.InitialContext(true, true, true, false), SETTINGS)).isEmpty();
  }

  @Test void gl01_createHandsQuotedItemsToTheFinancialAdminAndAcceptedToTheServiceManager() {
    var sent = StageMachine.create(StageMachine.QuoteStatus.SENT, LATER, SETTINGS).orElseThrow();
    assertThat(sent.state().stage()).isEqualTo(WorkItemStage.QUOTED);
    assertThat(sent.state().ownerId()).isEqualTo(OWNER);
    var accepted = StageMachine.create(StageMachine.QuoteStatus.ACCEPTED, LATER, SETTINGS).orElseThrow();
    assertThat(accepted.state().stage()).isEqualTo(WorkItemStage.TO_SCHEDULE);
    assertThat(accepted.state().ownerId()).isEqualTo(MANAGER);
    assertThat(StageMachine.create(StageMachine.QuoteStatus.DELETED, LATER, SETTINGS)).isEmpty();
    assertThat(StageMachine.create(StageMachine.QuoteStatus.SENT, new StageMachine.InitialContext(false, false, true, false), SETTINGS)).isEmpty();
  }

  @Test void gl01_firstSyncIgnoresOldAcceptedAndDeclinedQuotes() {
    var first = new StageMachine.InitialContext(true, true, false, false);
    assertThat(StageMachine.create(StageMachine.QuoteStatus.ACCEPTED, first, SETTINGS)).isEmpty();
    assertThat(StageMachine.create(StageMachine.QuoteStatus.DECLINED, first, SETTINGS)).isEmpty();
    assertThat(StageMachine.create(StageMachine.QuoteStatus.ACCEPTED, new StageMachine.InitialContext(true, true, true, true), SETTINGS)).isEmpty();
    assertThat(StageMachine.create(StageMachine.QuoteStatus.ACCEPTED, new StageMachine.InitialContext(true, true, true, false), SETTINGS)).isPresent();
  }

  @Test void gl05_quoteDeclineAndDeletionCloseAQuotedItemAsLost() {
    var quoted = item(WorkItemStage.QUOTED, false);
    for (var status : new StageMachine.QuoteStatus[]{StageMachine.QuoteStatus.DECLINED, StageMachine.QuoteStatus.DELETED}) {
      var result = StageMachine.apply(quoted, new StageMachine.QuoteObserved(status), SETTINGS);
      assertThat(result.state().stage()).isEqualTo(WorkItemStage.CLOSED);
      assertThat(result.state().closeReason()).isEqualTo("LOST");
      assertThat(result.state().closingNote()).isEqualTo(status == StageMachine.QuoteStatus.DECLINED ? "Declined in Xero" : "Deleted in Xero");
      assertThat(result.event()).isEqualTo("STAGE_CHANGED");
    }
    assertThat(StageMachine.apply(quoted, new StageMachine.QuoteObserved(StageMachine.QuoteStatus.SENT), SETTINGS).event()).isNull();
  }

  @Test void gl05_regressedQuoteStatusRaisesAttentionOnceForAnAcceptedItemAwaitingItsJob() {
    for (var status : new StageMachine.QuoteStatus[]{StageMachine.QuoteStatus.SENT, StageMachine.QuoteStatus.DECLINED,
        StageMachine.QuoteStatus.DELETED, StageMachine.QuoteStatus.DRAFT}) {
      var result = StageMachine.apply(item(WorkItemStage.TO_SCHEDULE, false), new StageMachine.QuoteObserved(status), SETTINGS);
      assertThat(result.state().stage()).isEqualTo(WorkItemStage.TO_SCHEDULE);
      assertThat(result.state().attention()).contains("XERO_STATUS_REGRESSED");
      assertThat(result.event()).isEqualTo("ATTENTION_RAISED");
      assertThat(StageMachine.apply(result.state(), new StageMachine.QuoteObserved(status), SETTINGS).event()).isNull();
    }
  }

  @Test void gl05_closedItemsIgnoreEveryQuoteEventAndOldSentQuotesRemainQuoted() {
    var closed = new StageMachine.State(WorkItemStage.CLOSED, OWNER, "LOST", "Declined", false, Set.of());
    for (var status : StageMachine.QuoteStatus.values())
      assertThat(StageMachine.apply(closed, new StageMachine.QuoteObserved(status), SETTINGS).state()).isEqualTo(closed);
    var quoted = item(WorkItemStage.QUOTED, false);
    for (int day = 0; day < 180; day++) {
      var result = StageMachine.apply(quoted, new StageMachine.QuoteObserved(StageMachine.QuoteStatus.SENT), SETTINGS);
      assertThat(result.state()).isEqualTo(quoted);
      assertThat(result.event()).isNull();
    }
  }

  @Test void gl08_acceptedHandsOffAndMissingOrInactiveManagerRaisesAttention() {
    var quoted = item(WorkItemStage.QUOTED, false);
    var result = StageMachine.apply(quoted, new StageMachine.QuoteObserved(StageMachine.QuoteStatus.ACCEPTED), SETTINGS);
    assertThat(result.state().stage()).isEqualTo(WorkItemStage.TO_SCHEDULE);
    assertThat(result.state().ownerId()).isEqualTo(MANAGER);
    assertThat(result.event()).isEqualTo("STAGE_CHANGED");
    var missing = StageMachine.apply(quoted, new StageMachine.QuoteObserved(StageMachine.QuoteStatus.ACCEPTED),
        new StageMachine.Settings(OWNER, true, null, false));
    assertThat(missing.state().ownerId()).isNull();
    assertThat(missing.state().attention()).containsExactly("NO_SERVICE_MANAGER");
    var inactive = StageMachine.apply(quoted, new StageMachine.QuoteObserved(StageMachine.QuoteStatus.ACCEPTED),
        new StageMachine.Settings(OWNER, true, MANAGER, false));
    assertThat(inactive.state().ownerId()).isNull();
    assertThat(inactive.state().attention()).containsExactly("OWNER_INACTIVE");
  }

  @Test void gl05_closeLostNeedsAReasonAndAQuotedItem() {
    var quoted = item(WorkItemStage.QUOTED, false);
    var result = StageMachine.apply(quoted, new StageMachine.CloseLost("Customer declined"), SETTINGS);
    assertThat(result.state().stage()).isEqualTo(WorkItemStage.CLOSED);
    assertThat(result.state().closeReason()).isEqualTo("LOST");
    assertThat(result.event()).isEqualTo("CLOSED_LOST");
    assertThatIllegalArgumentException().isThrownBy(() -> StageMachine.apply(quoted, new StageMachine.CloseLost(" "), SETTINGS));
    assertThatIllegalArgumentException().isThrownBy(() -> StageMachine.apply(quoted, new StageMachine.CloseLost("x".repeat(501)), SETTINGS));
    assertThatIllegalArgumentException().isThrownBy(() -> StageMachine.apply(item(WorkItemStage.TO_SCHEDULE, false),
        new StageMachine.CloseLost("Customer declined"), SETTINGS));
  }
}
