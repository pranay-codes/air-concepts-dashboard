package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestDerivation.*;
import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestAction.*;
import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestFlag.*;
import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** SR-FR-08, 18, 20, 30: status, next action and person are a pure function of the linked records. */
class ServiceRequestDerivationTest {
  static final UUID OWNER = UUID.randomUUID(), SM = UUID.randomUUID(), FINANCE = UUID.randomUUID(),
      TECH = UUID.randomUUID(), SELLER = UUID.randomUUID(), GONE = UUID.randomUUID();
  static final LocalDate TODAY = LocalDate.of(2026, 12, 11);
  static final Instant WHEN = Instant.parse("2026-12-01T00:00:00Z");
  static final People PEOPLE = new People(OWNER, SM, FINANCE, Set.of(OWNER, SM, FINANCE, TECH, SELLER));

  static Visit visit(String status, String outcome) { return new Visit(status, outcome, false, TECH, WHEN); }
  static QuoteBranch quote(String xero, String stage) { return new QuoteBranch(xero, stage, null, false, false, SELLER, null); }
  static JobBranch job(String vwork, String invoicing, String invoice) {
    return new JobBranch(vwork, false, invoicing, invoice, null, false, null);
  }
  static Result derive(List<Visit> visits, List<QuoteBranch> quotes, List<JobBranch> jobs) {
    return ServiceRequestDerivation.derive(new Input(visits, quotes, jobs, PEOPLE, TODAY));
  }
  static Result visits(Visit... all) { return derive(List.of(all), List.of(), List.of()); }
  static Result quotes(QuoteBranch... all) { return derive(List.of(), List.of(all), List.of()); }
  static Result jobs(JobBranch... all) { return derive(List.of(), List.of(), List.of(all)); }

  @Test void srFr08_newRequestAsksTheOwnerToArrangeAnAssessment() {
    var result = derive(List.of(), List.of(), List.of());
    assertThat(result.status()).isEqualTo(NEW);
    assertThat(result.action()).isEqualTo(ARRANGE_ASSESSMENT);
    assertThat(result.actionOwnerId()).isEqualTo(OWNER);
    assertThat(result.flags()).isEmpty();
  }

  @Test void srFr08_cancellingTheOnlyAppointmentReturnsToNew() {
    assertThat(visits(visit("SCHEDULED", null)).status()).isEqualTo(ASSESSMENT_SCHEDULED);
    assertThat(visits(visit("SCHEDULED", null)).actionOwnerId()).isEqualTo(TECH);
    assertThat(visits(visit("CANCELLED", null)).status()).isEqualTo(NEW);
  }

  @Test void srFr15_quoteNeededAwaitsTheResponsibleEmployeesQuote() {
    var result = visits(visit("AWAITING_QUOTE", "QUOTE_NEEDED"));
    assertThat(result.status()).isEqualTo(AWAITING_QUOTE);
    assertThat(result.action()).isEqualTo(PREPARE_QUOTE);
    assertThat(result.actionOwnerId()).isEqualTo(TECH);
  }

  @Test void srFr13_furtherVisitReturnsToNewAndAsksForAnotherBooking() {
    var result = visits(visit("COMPLETED", "FURTHER_VISIT"));
    assertThat(result.status()).isEqualTo(NEW);
    assertThat(result.action()).isEqualTo(BOOK_VISIT);
  }

  @Test void srFr13_resolvedNoQuoteAndDeclinedWaitForFinanceToConfirm() {
    for (var outcome : List.of("RESOLVED_ON_SITE", "NO_QUOTE_NEEDED", "CUSTOMER_DECLINED")) {
      var result = visits(visit("COMPLETED", outcome));
      assertThat(result.status()).as(outcome).isEqualTo(CLOSURE_TO_CONFIRM);
      assertThat(result.action()).isEqualTo(CONFIRM_CLOSE);
      assertThat(result.actionOwnerId()).isEqualTo(FINANCE);
      assertThat(result.paidAndFinished()).isFalse();
    }
  }

  @Test void srFr13_theLatestCompletedVisitDecidesTheOutcome() {
    var earlier = new Visit("COMPLETED", "FURTHER_VISIT", false, TECH, WHEN);
    var later = new Visit("COMPLETED", "RESOLVED_ON_SITE", false, TECH, WHEN.plusSeconds(86400));
    assertThat(visits(later, earlier).status()).isEqualTo(CLOSURE_TO_CONFIRM);
  }

  @Test void srFr16_chargeableVisitIsFlaggedUnlessCancelled() {
    assertThat(visits(new Visit("COMPLETED", "RESOLVED_ON_SITE", true, TECH, WHEN)).flags()).contains(CHARGEABLE_VISIT);
    assertThat(visits(new Visit("CANCELLED", null, true, TECH, WHEN)).flags()).doesNotContain(CHARGEABLE_VISIT);
  }

  @Test void srFr17_draftIsPreparedAndSentIsFollowedUpByTheQuoteOwner() {
    var draft = quotes(quote("DRAFT", "QUOTED"));
    assertThat(draft.status()).isEqualTo(AWAITING_QUOTE);
    assertThat(draft.action()).isEqualTo(PREPARE_QUOTE);
    assertThat(draft.actionOwnerId()).isEqualTo(SELLER);
    var sent = quotes(quote("SENT", "QUOTED"));
    assertThat(sent.status()).isEqualTo(QUOTE_OUT);
    assertThat(sent.action()).isEqualTo(FOLLOW_UP_QUOTE);
    assertThat(sent.actionOwnerId()).isEqualTo(SELLER);
  }

  @Test void srFr08_linkedQuoteTakesPrecedenceOverUnmatchedAwaitingAppointments() {
    var result = derive(List.of(visit("AWAITING_QUOTE", "QUOTE_NEEDED"), visit("AWAITING_QUOTE", "QUOTE_NEEDED")),
        List.of(quote("SENT", "QUOTED")), List.of());
    assertThat(result.status()).isEqualTo(QUOTE_OUT);
    assertThat(result.action()).isEqualTo(FOLLOW_UP_QUOTE);
  }

  @Test void srFr08_declinedQuoteIsNotMaskedByAwaitingAppointments() {
    var result = derive(List.of(visit("AWAITING_QUOTE", "QUOTE_NEEDED")),
        List.of(quote("DECLINED", "CLOSED")), List.of());
    assertThat(result.status()).isEqualTo(QUOTE_DECISION);
    assertThat(result.action()).isEqualTo(DECIDE_QUOTE);
  }

  @Test void srFr08_acceptedQuoteWinsOverASeparateDraft() {
    var result = quotes(quote("DRAFT", "QUOTED"), quote("ACCEPTED", "TO_SCHEDULE"));
    assertThat(result.status()).isEqualTo(JOB_TO_CREATE);
    assertThat(result.action()).isEqualTo(CREATE_JOB);
  }

  @Test void srFr08_aNewDraftDoesNotHideAnAlreadyScheduledJob() {
    var result = derive(List.of(), List.of(quote("DRAFT", "QUOTED")),
        List.of(job("STARTED", "NOT_COMPLETED", null)));
    assertThat(result.status()).isEqualTo(JOB_SCHEDULED);
    assertThat(result.action()).isEqualTo(COMPLETE_JOB);
  }

  @Test void srFr08_quoteAlreadyMatchedToAnotherVisitDoesNotHideAnAwaitingAssessment() {
    var matched = new QuoteBranch("SENT", "QUOTED", null, false, false, SELLER, null, true);
    var result = derive(List.of(visit("AWAITING_QUOTE", "QUOTE_NEEDED")), List.of(matched), List.of());
    assertThat(result.status()).isEqualTo(AWAITING_QUOTE);
    assertThat(result.actionOwnerId()).isEqualTo(TECH);
  }

  @Test void srFr08_quoteWithAJobDoesNotMaskAnUnrelatedAwaitingAssessment() {
    var historical = new QuoteBranch("ACCEPTED", "JOB_CREATED", null, true, true, SELLER, null);
    var result = derive(List.of(visit("AWAITING_QUOTE", "QUOTE_NEEDED")), List.of(historical), List.of());
    assertThat(result.status()).isEqualTo(AWAITING_QUOTE);
    assertThat(result.actionOwnerId()).isEqualTo(TECH);
  }

  @Test void srFr18_declinedOrDeletedQuoteNeedsADecisionAndStaysOpen() {
    for (var status : List.of("DECLINED", "DELETED")) {
      var result = quotes(new QuoteBranch(status, "CLOSED", "LOST", false, false, SELLER, null));
      assertThat(result.status()).as(status).isEqualTo(QUOTE_DECISION);
      assertThat(result.action()).isEqualTo(DECIDE_QUOTE);
      assertThat(result.actionOwnerId()).isEqualTo(OWNER);
      assertThat(result.flags()).contains(QUOTE_DECISION_NEEDED);
      assertThat(result.paidAndFinished()).isFalse();
    }
  }

  @Test void srFr18_sentQuoteIsExpiredOnlyAfterItsExpiryDate() {
    var today = new QuoteBranch("SENT", "QUOTED", null, false, false, SELLER, TODAY);
    var yesterday = new QuoteBranch("SENT", "QUOTED", null, false, false, SELLER, TODAY.minusDays(1));
    var draft = new QuoteBranch("DRAFT", "QUOTED", null, false, false, SELLER, TODAY.minusDays(1));
    assertThat(quotes(today).status()).isEqualTo(QUOTE_OUT);
    assertThat(quotes(draft).status()).isEqualTo(AWAITING_QUOTE);
    assertThat(quotes(yesterday).status()).isEqualTo(QUOTE_DECISION);
    assertThat(quotes(yesterday).flags()).contains(QUOTE_DECISION_NEEDED);
  }

  @Test void srFr18_aReplacementQuoteClearsTheDecision() {
    var declined = new QuoteBranch("DECLINED", "CLOSED", "LOST", false, false, SELLER, null);
    var result = quotes(declined, quote("SENT", "QUOTED"));
    assertThat(result.status()).isEqualTo(QUOTE_OUT);
    assertThat(result.flags()).doesNotContain(QUOTE_DECISION_NEEDED);
  }

  @Test void srFr08_acceptedQuoteWithoutAJobGoesToTheServiceManager() {
    var result = quotes(quote("ACCEPTED", "TO_SCHEDULE"));
    assertThat(result.status()).isEqualTo(JOB_TO_CREATE);
    assertThat(result.action()).isEqualTo(CREATE_JOB);
    assertThat(result.actionOwnerId()).isEqualTo(SM);
  }

  @Test void srFr07_aQuoteWhoseJobHasNotArrivedYetAsksForScheduling() {
    var result = quotes(new QuoteBranch("ACCEPTED", "JOB_CREATED", null, true, false, SELLER, null));
    assertThat(result.status()).isEqualTo(JOB_TO_SCHEDULE);
  }

  @Test void srFr19_jobMovesFromScheduleThroughInvoicing() {
    assertThat(jobs(job("UNASSIGNED", "NOT_COMPLETED", null)).status()).isEqualTo(JOB_TO_SCHEDULE);
    assertThat(jobs(job("ASSIGNED", "NOT_COMPLETED", null)).status()).isEqualTo(JOB_TO_SCHEDULE);
    var scheduled = jobs(new JobBranch("UNASSIGNED", false, "NOT_COMPLETED", null, null, true, TECH));
    assertThat(scheduled.status()).isEqualTo(JOB_SCHEDULED);
    assertThat(scheduled.actionOwnerId()).isEqualTo(TECH);
    assertThat(jobs(job("STARTED", "NOT_COMPLETED", null)).status()).isEqualTo(JOB_SCHEDULED);
    assertThat(jobs(job("COMPLETED", "NOT_COMPLETED", null)).status()).isEqualTo(READY_TO_INVOICE);
    assertThat(jobs(job("COMPLETED", "READY_TO_INVOICE", null)).action()).isEqualTo(CREATE_INVOICE);
    assertThat(jobs(job("COMPLETED", "INVOICE_CREATED", "DRAFT")).status()).isEqualTo(INVOICE_DRAFT);
    assertThat(jobs(job("COMPLETED", "INVOICED", "AUTHORISED")).status()).isEqualTo(INVOICED);
  }

  @Test void srFr19_invoiceNeedingReviewOrVoidedIsFlagged() {
    var review = jobs(job("COMPLETED", "NEEDS_REVIEW", null));
    assertThat(review.status()).isEqualTo(READY_TO_INVOICE);
    assertThat(review.action()).isEqualTo(REVIEW_INVOICE);
    assertThat(review.flags()).contains(INVOICE_NEEDS_REVIEW);
    assertThat(jobs(job("COMPLETED", "INVOICED", "VOIDED")).flags()).contains(INVOICE_NEEDS_REVIEW);
  }

  @Test void srFr08_invoiceActionsBelongToFinancialAdminEvenWhenJobHasAnotherOwner() {
    for (var invoicing : List.of("READY_TO_INVOICE", "NEEDS_REVIEW", "INVOICE_CREATED")) {
      var result = jobs(new JobBranch("COMPLETED", false, invoicing, "DRAFT", SM, false, null));
      assertThat(result.actionOwnerId()).as(invoicing).isEqualTo(FINANCE);
    }
  }

  @Test void srFr08_missingFinancialAdminLeavesInvoiceActionUnassigned() {
    var people = new People(OWNER, SM, GONE, Set.of(OWNER, SM));
    var input = new Input(List.of(), List.of(), List.of(job("COMPLETED", "READY_TO_INVOICE", null)), people, TODAY);
    var result = ServiceRequestDerivation.derive(input);
    assertThat(result.actionOwnerId()).isNull();
    assertThat(result.flags()).contains(UNASSIGNED);
  }

  @Test void srFr30_onlyAPaidInvoiceFinishesTheRequest() {
    assertThat(jobs(job("COMPLETED", "INVOICED", "PAID")).paidAndFinished()).isTrue();
    assertThat(jobs(job("COMPLETED", "INVOICE_CREATED", "PAID")).paidAndFinished()).isTrue();
    assertThat(jobs(job("COMPLETED", "INVOICED", "AUTHORISED")).paidAndFinished()).isFalse();
    // A manual invoiced mark with no invoice is never treated as paid.
    assertThat(jobs(job("COMPLETED", "INVOICED", null)).paidAndFinished()).isFalse();
  }

  @Test void srFr30_unfinishedWorkBlocksAutomaticClosure() {
    var paid = job("COMPLETED", "INVOICED", "PAID");
    assertThat(jobs(paid, job("ASSIGNED", "NOT_COMPLETED", null)).paidAndFinished()).isFalse();
    assertThat(derive(List.of(), List.of(quote("SENT", "QUOTED")), List.of(paid)).paidAndFinished()).isFalse();
    assertThat(derive(List.of(visit("COMPLETED", "FURTHER_VISIT")), List.of(), List.of(paid)).paidAndFinished()).isFalse();
  }

  // Progress regression (SR-0046): a skipped assessment or quote must not hold back a paid job.
  @Test void srProgress_paidJobOverridesAnAssessmentThatWasNeverCompleted() {
    var paid = job("COMPLETED", "INVOICED", "PAID");
    for (var stale : List.of(visit("SCHEDULED", null), visit("AWAITING_QUOTE", "QUOTE_NEEDED"))) {
      var result = derive(List.of(stale), List.of(), List.of(paid));
      assertThat(result.status()).as(stale.status()).isEqualTo(PAID);
      assertThat(result.action()).isEqualTo(CLOSE_REQUEST);
      assertThat(result.actionOwnerId()).isEqualTo(FINANCE);
      assertThat(result.paidAndFinished()).isTrue();
    }
    var completedQuote = new QuoteBranch("ACCEPTED", "JOB_CREATED", null, true, true, SELLER, null);
    assertThat(derive(List.of(visit("SCHEDULED", null)), List.of(completedQuote), List.of(paid)).status()).isEqualTo(PAID);
  }

  @Test void srProgress_unpaidInvoiceKeepsAdvancedStageEvenWithAStaleAssessment() {
    var stale = visit("SCHEDULED", null);
    assertThat(derive(List.of(stale), List.of(), List.of(job("COMPLETED", "INVOICED", "AUTHORISED"))).status()).isEqualTo(INVOICED);
    assertThat(derive(List.of(stale), List.of(), List.of(job("COMPLETED", "INVOICE_CREATED", "DRAFT"))).status()).isEqualTo(INVOICE_DRAFT);
    assertThat(derive(List.of(stale), List.of(), List.of(job("COMPLETED", "INVOICED", null))).paidAndFinished()).isFalse();
  }

  @Test void srProgress_aStaleAssessmentStillRulesWhenNoJobHasAdvanced() {
    var inProgress = job("STARTED", "NOT_COMPLETED", null);
    assertThat(derive(List.of(visit("SCHEDULED", null)), List.of(), List.of(inProgress)).status()).isEqualTo(ASSESSMENT_SCHEDULED);
  }

  @Test void srProgress_everyInvoiceMustBePaidBeforeTheRequestIsPaid() {
    var paid = job("COMPLETED", "INVOICED", "PAID");
    var stale = visit("SCHEDULED", null);
    assertThat(derive(List.of(stale), List.of(), List.of(paid, job("COMPLETED", "INVOICED", "AUTHORISED"))).status()).isEqualTo(INVOICED);
    assertThat(derive(List.of(stale), List.of(), List.of(paid, job("COMPLETED", "INVOICED", "VOIDED"))).status()).isEqualTo(READY_TO_INVOICE);
    assertThat(derive(List.of(stale), List.of(), List.of(paid, job("COMPLETED", "READY_TO_INVOICE", null))).status()).isEqualTo(READY_TO_INVOICE);
    assertThat(derive(List.of(stale), List.of(), List.of(paid, job("ASSIGNED", "NOT_COMPLETED", null))).paidAndFinished()).isFalse();
    assertThat(derive(List.of(stale), List.of(), List.of(paid, job("COMPLETED", "INVOICED", "PAID"))).status()).isEqualTo(PAID);
  }

  @Test void srProgress_anOpenQuoteStillBlocksPaid() {
    var result = derive(List.of(visit("SCHEDULED", null)), List.of(quote("SENT", "QUOTED")), List.of(job("COMPLETED", "INVOICED", "PAID")));
    assertThat(result.status()).isEqualTo(QUOTE_OUT);
    assertThat(result.paidAndFinished()).isFalse();
  }

  @Test void srFr18And30_paidJobDoesNotCloseAnUnresolvedDeclinedExtraQuote() {
    var declined = new QuoteBranch("DECLINED", "CLOSED", "LOST", false, false, SELLER, null);
    var completedQuote = new QuoteBranch("ACCEPTED", "JOB_CREATED", null, true, true, SELLER, null);
    var result = derive(List.of(), List.of(declined, completedQuote), List.of(job("COMPLETED", "INVOICED", "PAID")));
    assertThat(result.status()).isEqualTo(QUOTE_DECISION);
    assertThat(result.action()).isEqualTo(DECIDE_QUOTE);
    assertThat(result.actionOwnerId()).isEqualTo(OWNER);
    assertThat(result.paidAndFinished()).isFalse();
  }

  @Test void srFr30_noInvoiceNeededOrCancelledJobWaitsForAPerson() {
    assertThat(jobs(job("COMPLETED", "NO_INVOICE_NEEDED", null)).status()).isEqualTo(CLOSURE_TO_CONFIRM);
    var cancelled = jobs(job("CANCELED", "NOT_COMPLETED", null));
    assertThat(cancelled.status()).isEqualTo(CLOSURE_TO_CONFIRM);
    assertThat(cancelled.flags()).contains(VWORK_JOB_CANCELLED);
    var deleted = jobs(new JobBranch("ASSIGNED", true, "NOT_COMPLETED", null, null, false, null));
    assertThat(deleted.flags()).contains(VWORK_JOB_CANCELLED);
  }

  @Test void srFr30_paidJobDoesNotBypassConfirmationForCancelledJob() {
    var result = jobs(job("COMPLETED", "INVOICED", "PAID"), job("CANCELED", "NOT_COMPLETED", null));
    assertThat(result.status()).isEqualTo(CLOSURE_TO_CONFIRM);
    assertThat(result.action()).isEqualTo(CONFIRM_CLOSE);
    assertThat(result.paidAndFinished()).isFalse();
    assertThat(result.flags()).contains(VWORK_JOB_CANCELLED);
  }

  @Test void srFr20_theBranchNeedingAPersonWinsAndTheRestAreCounted() {
    var result = derive(List.of(visit("SCHEDULED", null)),
        List.of(quote("SENT", "QUOTED"), quote("ACCEPTED", "TO_SCHEDULE")),
        List.of(job("COMPLETED", "READY_TO_INVOICE", null), job("STARTED", "NOT_COMPLETED", null)));
    assertThat(result.status()).isEqualTo(READY_TO_INVOICE);
    assertThat(result.otherQuotes()).isEqualTo(2);
    assertThat(result.otherJobs()).isEqualTo(1);
  }

  @Test void srFr04_missingOrInactivePeopleAreFlaggedUnassigned() {
    var nobody = new People(null, null, null, Set.of());
    var result = ServiceRequestDerivation.derive(new Input(List.of(), List.of(), List.of(), nobody, TODAY));
    assertThat(result.actionOwnerId()).isNull();
    assertThat(result.flags()).contains(UNASSIGNED);
    // An inactive responsible employee falls back to the request owner.
    var inactive = visits(new Visit("SCHEDULED", null, false, GONE, WHEN));
    assertThat(inactive.actionOwnerId()).isEqualTo(OWNER);
  }

  @Test void fr01_aBookingWithoutItsVworkJobAsksForTheJob() {
    var result = jobs(new JobBranch(NOT_CREATED, false, "NOT_COMPLETED", null, null, true, null));
    assertThat(result.status()).isEqualTo(JOB_TO_CREATE);
    assertThat(result.action()).isEqualTo(CREATE_JOB);
    assertThat(result.actionOwnerId()).isEqualTo(SM);
  }

  @Test void fr02_aFollowUpQuoteContinuesAfterThePaidBreakdown() {
    var result = derive(List.of(), List.of(quote("SENT", "QUOTED")), List.of(job("COMPLETED", "INVOICED", "PAID")));
    assertThat(result.status()).isEqualTo(QUOTE_OUT);
    assertThat(result.paidAndFinished()).isFalse();
  }

  @Test void bug02_aResolvedVisitsInvoiceDrivesTheRequest() {
    assertThat(visits(resolved("DRAFT")).status()).isEqualTo(INVOICE_DRAFT);
    assertThat(visits(resolved("DRAFT")).action()).isEqualTo(SEND_INVOICE);
    assertThat(visits(resolved("DRAFT")).flags()).doesNotContain(CHARGEABLE_VISIT);
    assertThat(visits(resolved("AUTHORISED")).status()).isEqualTo(INVOICED);
    assertThat(visits(resolved("PAID")).paidAndFinished()).isTrue();
    for (var status : List.of("REVIEW", "VOIDED", "DELETED")) {
      assertThat(visits(resolved(status)).status()).isEqualTo(CLOSURE_TO_CONFIRM);
      assertThat(visits(resolved(status)).flags()).contains(INVOICE_NEEDS_REVIEW, CHARGEABLE_VISIT);
    }
  }
  static Visit resolved(String invoice) { return new Visit("COMPLETED", "RESOLVED_ON_SITE", true, TECH, WHEN, invoice); }
}
