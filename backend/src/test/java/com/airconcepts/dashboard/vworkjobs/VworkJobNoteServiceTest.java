package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.MockVworkClient;
import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkCredential;
import com.airconcepts.dashboard.vwork.VworkFailure;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GL-VJ-05 and GL-VJ-06: one note per job, kind and invoice, delivered at most once and retried without duplicating. */
class VworkJobNoteServiceTest {
  private final UUID entity = UUID.randomUUID(), jobUuid = UUID.randomUUID(), noteId = UUID.randomUUID();
  private final VworkJobNoteRepository repository = mock(VworkJobNoteRepository.class);
  private final VworkConnectionService connections = mock(VworkConnectionService.class);
  private final MockVworkClient vwork = new MockVworkClient();
  private final VworkCredential credential = new VworkCredential("synthetic");
  private final Clock clock = Clock.fixed(JobRows.NOW, ZoneOffset.UTC);
  private final String body = "Invoiced in Xero: INV-001234 on 02 December 2026.";
  private String vworkJobId;

  private VworkJobNoteService service(boolean enabled) {
    vworkJobId = vwork.manualJob(Set.of("9001"), List.of("Existing technician note")).id();
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("1", credential, vwork, true));
    when(repository.claim(eq(noteId), anyBoolean(), anyInt(), any())).thenAnswer(call ->
        Optional.of(new VworkJobNoteRepository.Note(noteId, entity, jobUuid, vworkJobId, VworkJobNoteService.Kind.INVOICED, body, "PENDING", 1)));
    return new VworkJobNoteService(repository, connections, clock, enabled);
  }

  @Test void glvj05_theNoteTextNamesTheInvoiceAndDateAsSpecified() {
    assertThat(VworkJobNoteService.body(VworkJobNoteService.Kind.DRAFT_CREATED, "INV-001234", null, LocalDate.of(2026, 12, 2)))
        .isEqualTo("Draft Xero invoice created: INV-001234 on 02 December 2026.");
    assertThat(VworkJobNoteService.body(VworkJobNoteService.Kind.INVOICED, "INV-001234", null, LocalDate.of(2026, 12, 2)))
        .isEqualTo("Invoiced in Xero: INV-001234 on 02 December 2026.");
    assertThat(VworkJobNoteService.body(VworkJobNoteService.Kind.INVOICED, null, "J-55 / Q-1", LocalDate.of(2026, 12, 2)))
        .isEqualTo("Invoiced in Xero: J-55 / Q-1 on 02 December 2026.");
    assertThat(VworkJobNoteService.body(VworkJobNoteService.Kind.INVOICED, " ", null, LocalDate.of(2026, 12, 2))).contains("number pending");
  }

  @Test void glvj06_theNoteIsAppendedAndEveryExistingNoteIsPreserved() {
    var service = service(true);
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.POSTED);
    assertThat(vwork.job(credential, vworkJobId).notes()).containsExactly("Existing technician note", body);
    verify(repository).markPosted(any());
  }

  @Test void glvj06_aRepeatedDeliveryAdoptsTheNoteAlreadyOnTheJobInsteadOfPostingAgain() {
    var service = service(true);
    service.deliver(noteId);
    service.deliver(noteId);
    assertThat(vwork.job(credential, vworkJobId).notes()).containsExactly("Existing technician note", body);
    assertThat(vwork.noteCalls()).isEqualTo(1);
    verify(repository, times(2)).markPosted(any());
  }

  @Test void glvj06_aLostResponseIsSettledByReadingTheNotesBeforeAnyRepost() {
    var service = service(true);
    vwork.failNextNote(new VworkFailure("VWORK_UNAVAILABLE", "timeout", 0, null), true);
    var first = service.deliver(noteId);
    assertThat(first.outcome()).isEqualTo(VworkJobNoteService.Outcome.UNKNOWN);
    verify(repository).markFailed(eq(noteId), eq(true), eq("VWORK_UNAVAILABLE"), any());
    var second = service.deliver(noteId);
    assertThat(second.outcome()).isEqualTo(VworkJobNoteService.Outcome.POSTED);
    assertThat(vwork.job(credential, vworkJobId).notes().stream().filter(body::equals).count()).isEqualTo(1);
    assertThat(vwork.noteCalls()).isEqualTo(1);
  }

  @Test void glvj06_aLostResponseThatNeverReachedVworkIsPostedOnTheRetry() {
    var service = service(true);
    vwork.failNextNote(new VworkFailure("VWORK_UNAVAILABLE", "timeout", 0, null), false);
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.UNKNOWN);
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.POSTED);
    assertThat(vwork.job(credential, vworkJobId).notes().stream().filter(body::equals).count()).isEqualTo(1);
  }

  @Test void glvj06_aDefiniteRejectionIsAFailureAndTheRateLimitIsRecorded() {
    var service = service(true);
    vwork.failNextNote(new VworkFailure("VWORK_RATE_LIMITED", "slow down", 429, 120), false);
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.FAILED);
    verify(connections).recordRateLimit(any(), argThat(failure -> failure.upstreamStatus() == 429));
    verify(repository).markFailed(eq(noteId), eq(false), eq("VWORK_RATE_LIMITED"), any());
    vwork.failNextNote(new VworkFailure("VWORK_PROVIDER_FAILED", "invalid", 422, null), false);
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.FAILED);
  }

  @Test void glvj06_aServerErrorMayHaveBeenAppliedSoItIsUnknownNotFailed() {
    var service = service(true);
    vwork.failNextNote(new VworkFailure("VWORK_PROVIDER_FAILED", "boom", 503, null), true);
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.UNKNOWN);
  }

  @Test void glvj06_aCredentialOrConnectionProblemIsAFailureWithoutCallingVwork() {
    var service = service(true);
    when(connections.syncAccess()).thenThrow(new IllegalStateException("not connected"));
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.FAILED);
    assertThat(vwork.noteCalls()).isZero();
  }

  @Test void glvj06_notesStayPendingWhileWritingIsNotEnabled() {
    var service = service(false);
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.DISABLED);
    verifyNoInteractions(repository);
    assertThat(vwork.noteCalls()).isZero();
  }

  @Test void glvj06_aLeaseHeldByAnotherCallerMeansNothingIsPostedHere() {
    var service = service(true);
    when(repository.claim(eq(noteId), anyBoolean(), anyInt(), any())).thenReturn(Optional.empty());
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.WAITING);
    when(repository.isPosted(noteId)).thenReturn(true);
    assertThat(service.deliver(noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.ALREADY_POSTED);
    assertThat(vwork.noteCalls()).isZero();
  }

  @Test void glvj06_aPersonsRetryIgnoresTheBackoffButNeverPostsTwice() {
    var service = service(true);
    when(repository.resetForRetry(entity, noteId)).thenReturn(true);
    assertThat(service.retry(entity, noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.POSTED);
    verify(repository).claim(eq(noteId), eq(true), anyInt(), any());
    when(repository.resetForRetry(entity, noteId)).thenReturn(false);
    when(repository.isPostedInEntity(entity, noteId)).thenReturn(true);
    assertThat(service.retry(entity, noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.ALREADY_POSTED);
    when(repository.isPostedInEntity(entity, noteId)).thenReturn(false);
    assertThat(service.retry(entity, noteId).outcome()).isEqualTo(VworkJobNoteService.Outcome.NOT_FOUND);
    assertThat(vwork.noteCalls()).isEqualTo(1);
  }

  @Test void glvj06_retryDueWorksThroughOwedNotesAndStopsWhenWritingIsOff() {
    var service = service(true);
    when(repository.due(anyInt(), eq(20))).thenReturn(List.of(noteId));
    assertThat(service.retryDue(20)).isEqualTo(1);
    var off = new VworkJobNoteService(repository, connections, clock, false);
    assertThat(off.retryDue(20)).isZero();
  }

  @Test void glvj06_enqueueingARepeatReturnsTheSameRow() {
    var service = service(true);
    var invoice = UUID.randomUUID();
    when(repository.enqueue(entity, jobUuid, VworkJobNoteService.Kind.INVOICED, invoice, body, null)).thenReturn(noteId);
    assertThat(service.enqueue(entity, jobUuid, VworkJobNoteService.Kind.INVOICED, invoice, body, null)).isEqualTo(noteId);
    assertThat(service.enqueue(entity, jobUuid, VworkJobNoteService.Kind.INVOICED, invoice, body, null)).isEqualTo(noteId);
  }
}
