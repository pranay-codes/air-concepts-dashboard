package com.airconcepts.dashboard.scheduling;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** SR-FR-07, 10, 12..16: assessment visits on a service request. */
class ScheduleAssessmentTest {
  static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");
  final ScheduleRepository repo = mock(ScheduleRepository.class);
  final EntityService entities = mock(EntityService.class);
  final ScheduleRequestHooks hooks = mock(ScheduleRequestHooks.class);
  final ScheduleService service = new ScheduleService(repo, entities, Clock.fixed(NOW, ZoneOffset.UTC), hooks);
  final UUID entity = UUID.randomUUID(), id = UUID.randomUUID(), request = UUID.randomUUID(), worker = UUID.randomUUID();
  final CurrentUser director = new CurrentUser(UUID.randomUUID().toString(), Role.DIRECTOR);

  @BeforeEach void setUp() {
    when(entities.get(any(), eq(entity))).thenReturn(new Entity(entity, "Services"));
    when(repo.connected(entity)).thenReturn(true);
  }

  ScheduleEntry entry(String status, UUID serviceRequest, String outcome) {
    return new ScheduleEntry(id, entity, "Services", "QUOTING", null, null, "Customer", "021", "Auckland", "Visit", "",
        NOW.minusSeconds(7200), NOW.minusSeconds(3600), List.of(worker), worker, status, null, null, null, null, null, 0, null,
        null, null, null, null, serviceRequest, serviceRequest == null ? null : "SR-0001", outcome, "", false);
  }

  void stored(ScheduleEntry value) {
    when(repo.find(id)).thenReturn(Optional.of(value));
    when(repo.workflow(eq(id), any(), any(), anyInt())).thenReturn(value);
  }

  @Test void srFr13_aRequestVisitCannotBeCompletedWithoutAnOutcome() {
    stored(entry("SCHEDULED", request, null));
    assertThatThrownBy(() -> service.complete(director, id, 0)).hasMessageContaining("outcome");
    verify(repo, never()).workflow(any(), any(), any(), anyInt());
  }

  @Test void srFr14_findingsAreRequiredForQuoteNeededAndResolvedOnSite() {
    stored(entry("SCHEDULED", request, null));
    for (var outcome : List.of("QUOTE_NEEDED", "RESOLVED_ON_SITE")) {
      assertThatThrownBy(() -> service.complete(director, id, 0, outcome, "  ", false)).hasMessageContaining("found");
    }
    verify(repo, never()).workflow(any(), any(), any(), anyInt());
  }

  @Test void srFr13_anUnknownOutcomeIsRejected() {
    stored(entry("SCHEDULED", request, null));
    assertThatThrownBy(() -> service.complete(director, id, 0, "PAID", "x", false)).hasMessageContaining("outcome");
  }

  @Test void srFr15_quoteNeededCreatesThePreparationTask() {
    stored(entry("SCHEDULED", request, null));
    service.complete(director, id, 0, "QUOTE_NEEDED", " Compressor failed ", false);
    verify(repo).assessment(id, "QUOTE_NEEDED", "Compressor failed", false);
    verify(repo).workflow(id, "AWAITING_QUOTE", null, 0);
    verify(repo).createTask(id, worker);
    verify(repo).queueDraftQuote(id, entity, request);
    verify(repo).assignFinanceTask(id, entity);
    verify(hooks).changed(request);
  }

  @Test void srFr15_srFr16_otherOutcomesCompleteWithoutATaskAndKeepTheChargeableMark() {
    for (var outcome : List.of("RESOLVED_ON_SITE", "NO_QUOTE_NEEDED", "FURTHER_VISIT", "CUSTOMER_DECLINED")) {
      clearInvocations(repo);
      stored(entry("SCHEDULED", request, null));
      service.complete(director, id, 0, outcome, "Reset the unit", true);
      verify(repo).assessment(id, outcome, "Reset the unit", true);
      verify(repo).workflow(id, "COMPLETED", null, 0);
      verify(repo, never()).createTask(any(), any());
      verify(repo, never()).queueDraftQuote(any(), any(), any());
    }
  }

  @Test void srFr15_repeatingCompletionChangesNothing() {
    stored(entry("COMPLETED", request, "RESOLVED_ON_SITE"));
    service.complete(director, id, 0, "RESOLVED_ON_SITE", "Reset the unit", false);
    verify(repo, never()).workflow(any(), any(), any(), anyInt());
    verify(repo, never()).createTask(any(), any());
    verify(repo, never()).queueDraftQuote(any(), any(), any());
    assertThatThrownBy(() -> service.complete(director, id, 0, "QUOTE_NEEDED", "x", false)).hasMessageContaining("changed");
  }

  @Test void srFr10_aVisitWithoutARequestCompletesAsBefore() {
    stored(entry("SCHEDULED", null, null));
    service.complete(director, id, 0);
    verify(repo).workflow(id, "AWAITING_QUOTE", null, 0);
    verify(repo).createTask(id, worker);
    verify(repo, never()).queueDraftQuote(any(), any(), any());
    verify(repo, never()).assessment(any(), any(), any(), anyBoolean());
    verifyNoInteractions(hooks);
  }

  @Test void srFr07_linkingAQuoteToARequestVisitPutsTheQuoteOnTheRequest() {
    var quote = UUID.randomUUID();
    stored(entry("AWAITING_QUOTE", request, "QUOTE_NEEDED"));
    when(repo.validQuote(entity, quote)).thenReturn(true);
    when(repo.confirmedDraftMatches(id,quote)).thenReturn(true);
    service.linkQuote(director, id, 0, quote);
    verify(hooks).quoteLinked(director, entity, request, quote);
  }

  @Test void def003_manualLinkCannotRaceAnInFlightDraft() {
    stored(entry("AWAITING_QUOTE", request, "QUOTE_NEEDED"));
    when(repo.draftQuoteInFlight(id)).thenReturn(true);
    assertThatThrownBy(() -> service.linkQuote(director,id,0,UUID.randomUUID())).hasMessageContaining("being created");
    verify(repo,never()).workflow(any(),any(),any(),anyInt());
  }

  @Test void srFr09_aCompletedVisitCannotBeCancelled() {
    stored(entry("COMPLETED", request, "RESOLVED_ON_SITE"));
    assertThatThrownBy(() -> service.cancel(director, id, 0)).hasMessageContaining("completed");
  }

  ScheduleDraft draft(String kind, UUID serviceRequest) {
    var start = NOW.plusSeconds(86400);
    return new ScheduleDraft(entity, kind, kind.equals("OPERATIONAL") ? UUID.randomUUID() : null, "Customer", "021",
        "Auckland", "Visit", "", start, start.plusSeconds(3600), List.of(worker),
        kind.equals("OPERATIONAL") ? null : worker, -1, null, null, serviceRequest);
  }

  @Test void srFr12_srInt07_schedulingFromARequestChecksTheRequestBeforeSaving() {
    when(repo.employeesValid(any(), any())).thenReturn(true);
    doThrow(new IllegalStateException("closed")).when(hooks).requireLinkable(director, entity, request);
    assertThatThrownBy(() -> service.save(director, id, draft("QUOTING", request))).hasMessage("closed");
    verify(repo, never()).insert(any(), any(), any(), any());
  }

  @Test void srFr07_aJobsWorkPeriodFollowsItsJobNotTheCaller() {
    assertThatThrownBy(() -> service.save(director, id, draft("OPERATIONAL", request))).hasMessageContaining("job");
  }

  @Test void srFr10_aDraftWithoutARequestSerialisesAsBefore() {
    var json = JsonMapper.builder().build();
    assertThat(json.writeValueAsString(draft("QUOTING", null))).doesNotContain("serviceRequestId");
    assertThat(json.writeValueAsString(draft("QUOTING", request))).contains("serviceRequestId");
  }

  @Test void qp02_capturedLinesAreSavedBeforeTheAutomaticDraftIsQueued() {
    stored(entry("SCHEDULED", request, null));
    var line = new QuoteLineDraft("  Supply heat pump\r\n\r\nInstall  ", null, null);
    service.complete(director, id, 0, "QUOTE_NEEDED", "Leak", false, null, List.of(line));
    var order = inOrder(repo);
    order.verify(repo).createQuotePreparation(eq(id), eq(entity), eq(request),
        eq(List.of(new QuoteLineDraft("Supply heat pump\n\nInstall", null, null))), any());
    order.verify(repo).queueDraftQuote(id, entity, request);
  }

  @Test void qp02_linesAreRefusedForAnotherOutcomeOrAVisitWithoutARequest() {
    var lines = List.of(new QuoteLineDraft("Heat pump", null, null));
    stored(entry("SCHEDULED", request, null));
    assertThatThrownBy(() -> service.complete(director, id, 0, "NO_QUOTE_NEEDED", "x", false, null, lines))
        .hasMessageContaining("Quote details");
    stored(entry("SCHEDULED", null, null));
    assertThatThrownBy(() -> service.complete(director, id, 0, "QUOTE_NEEDED", "x", false, null, lines))
        .hasMessageContaining("Quote details");
    verify(repo, never()).workflow(any(), any(), any(), anyInt());
  }

  @Test void qp01_anOverlongDescriptionIsRefusedRatherThanCut() {
    stored(entry("SCHEDULED", request, null));
    var line = new QuoteLineDraft("x".repeat(4001), null, null);
    assertThatThrownBy(() -> service.complete(director, id, 0, "QUOTE_NEEDED", "x", false, null, List.of(line)))
        .hasMessageContaining("lengths");
    verify(repo, never()).createQuotePreparation(any(), any(), any(), any(), any());
  }

  @Test void bug02_onlyAChargeableVisitResolvedOnSiteQueuesAnInvoice() {
    stored(entry("SCHEDULED", request, null));
    service.complete(director, id, 0, "RESOLVED_ON_SITE", "Reset the unit", false);
    service.complete(director, id, 0, "NO_QUOTE_NEEDED", "Nothing wrong", true);
    service.complete(director, id, 0, "QUOTE_NEEDED", "New unit", true);
    verify(repo, never()).queueVisitInvoice(any(), any());
    service.complete(director, id, 0, "RESOLVED_ON_SITE", "Reset the unit", true);
    verify(repo).queueVisitInvoice(id, entity);
  }
}
