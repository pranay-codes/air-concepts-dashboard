package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestCloseReason.PAID;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** SR-FR-24, SR-FR-30, AC-SR-09, AC-SR-16: recalculation stores the derived state and closes only on payment. */
class ServiceRequestRefresherTest {
  // A Friday in Auckland.
  static final Instant NOW = Instant.parse("2026-12-11T01:00:00Z");
  final ServiceRequestRepository repo = mock(ServiceRequestRepository.class);
  final ServiceRequestRefresher refresher = new ServiceRequestRefresher(repo, Clock.fixed(NOW, ZoneOffset.UTC));
  final UUID entity = UUID.randomUUID(), id = UUID.randomUUID(), owner = UUID.randomUUID();

  @BeforeEach void setUp() {
    when(repo.entitiesOf(List.of(id))).thenReturn(List.of(entity));
    when(repo.activeStaff()).thenReturn(Set.of(owner));
    when(repo.team(entity)).thenReturn(new ServiceRequestRepository.Team(owner, owner, 3));
  }

  void stored(String status, String action, boolean autoCloseDisabled, LocalDate overdueAfter) {
    when(repo.lockOpen(List.of(id))).thenReturn(List.of(new ServiceRequestRepository.State(id, entity, owner, status, action,
        owner, Set.of(), 0, 0, NOW, overdueAfter, autoCloseDisabled)));
  }

  void paidJob() {
    when(repo.jobBranches(List.of(id))).thenReturn(Map.of(id, List.of(
        new ServiceRequestDerivation.JobBranch("COMPLETED", false, "INVOICED", "PAID", null, false, null))));
  }

  @Test void srFr30_aPaidInvoiceClosesTheRequestAsTheSystem() {
    stored("INVOICED", "AWAIT_PAYMENT", false, null);
    paidJob();
    refresher.refresh(List.of(id));
    verify(repo).close(id, PAID, ServiceRequestRefresher.PAID_NOTE, NOW);
    verify(repo).event(eq(entity), eq(id), isNull(), eq("CLOSED"), any(), any());
  }

  @Test void srFr30_aReopenedRequestIsNeverClosedAutomatically() {
    stored("NEW", "ARRANGE_ASSESSMENT", true, null);
    paidJob();
    refresher.refresh(List.of(id));
    verify(repo, never()).close(any(), any(), any(), any());
    verify(repo).applyDerived(eq(id), eq("CLOSURE_TO_CONFIRM"), eq("CONFIRM_CLOSE"), eq(owner), any(), eq(0), eq(0), eq(NOW), any());
  }

  @Test void srFr24_theOverdueDateCountsWorkingDaysFromEnteringTheStatus() {
    stored("NEW", "ARRANGE_ASSESSMENT", false, null);
    refresher.refresh(List.of(id));
    // Friday plus three working days is the following Wednesday.
    verify(repo).applyDerived(eq(id), eq("NEW"), eq("ARRANGE_ASSESSMENT"), eq(owner), eq(Set.of()), eq(0), eq(0), eq(NOW),
        eq(LocalDate.of(2026, 12, 16)));
    verify(repo, never()).event(any(), any(), any(), eq("STATUS_CHANGED"), any(), any());
  }

  void stored(String status, String action, UUID holder, UUID override, String step) {
    when(repo.lockOpen(List.of(id))).thenReturn(List.of(new ServiceRequestRepository.State(id, entity, owner, status, action,
        holder, Set.of(), 0, 0, NOW, LocalDate.of(2026, 12, 16), false, override, step)));
  }

  @Test void srFr08_aChosenAssigneeHoldsWhileTheStepIsUnchanged() {
    UUID alex = UUID.randomUUID();
    when(repo.activeStaff()).thenReturn(Set.of(owner, alex));
    stored("NEW", "ARRANGE_ASSESSMENT", alex, alex, "NEW:ARRANGE_ASSESSMENT");
    refresher.refresh(List.of(id));
    verify(repo, never()).applyDerived(any(), any(), any(), any(), any(), anyInt(), anyInt(), any(), any());
    verify(repo, never()).clearAssignee(any());
  }

  @Test void srFr08_aChosenAssigneeIsDroppedWhenTheRequestMovesOn() {
    UUID alex = UUID.randomUUID();
    when(repo.activeStaff()).thenReturn(Set.of(owner, alex));
    stored("AWAITING_QUOTE", "PREPARE_QUOTE", alex, alex, "AWAITING_QUOTE:PREPARE_QUOTE");
    when(repo.quoteBranches(List.of(id))).thenReturn(Map.of(id, List.of(
        new ServiceRequestDerivation.QuoteBranch("SENT", "QUOTED", null, false, false, owner, null))));
    refresher.refresh(List.of(id));
    verify(repo).clearAssignee(id);
    verify(repo).applyDerived(eq(id), eq("QUOTE_OUT"), eq("FOLLOW_UP_QUOTE"), eq(owner), any(), eq(0), eq(0), any(), any());
  }

  @Test void srFr08_aChosenAssigneeWhoIsNoLongerActiveFallsBackToTheWorkflowHolder() {
    UUID gone = UUID.randomUUID();
    stored("NEW", "ARRANGE_ASSESSMENT", gone, gone, "NEW:ARRANGE_ASSESSMENT");
    refresher.refresh(List.of(id));
    verify(repo).clearAssignee(id);
    verify(repo).applyDerived(eq(id), eq("NEW"), eq("ARRANGE_ASSESSMENT"), eq(owner), any(), eq(0), eq(0), any(), any());
  }

  @Test void srFr08_anUnchangedRequestIsNotWritten() {
    stored("NEW", "ARRANGE_ASSESSMENT", false, LocalDate.of(2026, 12, 16));
    refresher.refresh(List.of(id));
    verify(repo, never()).applyDerived(any(), any(), any(), any(), any(), anyInt(), anyInt(), any(), any());
  }

  @Test void srFr08_syncedSentQuoteUpdatesStatusAndAction() {
    stored("AWAITING_QUOTE", "PREPARE_QUOTE", false, LocalDate.of(2026, 12, 16));
    when(repo.quoteBranches(List.of(id))).thenReturn(Map.of(id, List.of(
        new ServiceRequestDerivation.QuoteBranch("SENT", "QUOTED", null, false, false, owner, null))));
    refresher.refresh(List.of(id));
    verify(repo).applyDerived(eq(id), eq("QUOTE_OUT"), eq("FOLLOW_UP_QUOTE"), eq(owner), any(), eq(0), eq(0), eq(NOW), any());
    verify(repo).event(eq(entity), eq(id), isNull(), eq("STATUS_CHANGED"), any(), any());
  }

  @Test void srFr08_repeatingAnUnchangedSyncedQuoteDoesNotWriteOrCreateEvents() {
    stored("QUOTE_OUT", "FOLLOW_UP_QUOTE", false, LocalDate.of(2026, 12, 16));
    when(repo.quoteBranches(List.of(id))).thenReturn(Map.of(id, List.of(
        new ServiceRequestDerivation.QuoteBranch("SENT", "QUOTED", null, false, false, owner, null))));
    refresher.refresh(List.of(id));
    verify(repo, never()).applyDerived(any(), any(), any(), any(), any(), anyInt(), anyInt(), any(), any());
    verify(repo, never()).event(any(), any(), any(), any(), any(), any());
  }

  @Test void srInt04_refreshingReadsLocalRecordsOnlyAndDoesNothingForNoRequests() {
    refresher.refresh(List.of());
    refresher.refreshEntities(List.of());
    verifyNoInteractions(repo);
  }
}
