package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkFailure;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The single place that writes notes back to vWork, used by the draft-invoice action, the individual and bulk Mark as
 * Invoiced actions, and the automatic invoiced update (GL-VJ-05, GL-VJ-06). A note is one row per job, kind and invoice, and
 * is delivered at most once: a lease serialises delivery, the job's notes are read first and an identical note is adopted, and
 * an unknown outcome is settled by reading the notes again before any second post.
 */
@Service
public class VworkJobNoteService {
  public enum Kind { DRAFT_CREATED, INVOICED }
  public enum Outcome { POSTED, ALREADY_POSTED, WAITING, FAILED, UNKNOWN, DISABLED, NOT_FOUND }
  public record Delivery(Outcome outcome, String error) {}
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.ENGLISH);
  static final int AUTOMATIC_ATTEMPTS = 10;
  private static final Duration LEASE = Duration.ofMinutes(2);
  private final VworkJobNoteRepository repository;
  private final VworkConnectionService connections;
  private final Clock clock;
  private final boolean enabled;
  public VworkJobNoteService(VworkJobNoteRepository repository, VworkConnectionService connections, Clock clock,
      @Value("${dashboard.vwork.notes-enabled:false}") boolean enabled) {
    this.repository = repository; this.connections = connections; this.clock = clock; this.enabled = enabled;
  }

  /** The text vWork receives, for example "Invoiced in Xero: INV-001234 on 02 December 2026." */
  public static String body(Kind kind, String invoiceNumber, String reference, LocalDate date) {
    String label = invoiceNumber != null && !invoiceNumber.isBlank() ? invoiceNumber.strip()
        : reference != null && !reference.isBlank() ? reference.strip() : "number pending";
    String prefix = kind == Kind.DRAFT_CREATED ? "Draft Xero invoice created: " : "Invoiced in Xero: ";
    String text = prefix + label + " on " + DATE.format(date) + ".";
    return text.length() > 1000 ? text.substring(0, 1000) : text;
  }

  /** Records the wish to write the note; a repeat returns the existing row. Runs in the caller's transaction. */
  public UUID enqueue(UUID entity, UUID job, Kind kind, UUID invoice, String body, UUID requestedBy) {
    return repository.enqueue(entity, job, kind, invoice, body, requestedBy);
  }

  /** Not transactional: the provider calls happen outside any database transaction. */
  public Delivery deliver(UUID noteId) { return deliver(noteId, false); }

  /** A person asked to retry, so the automatic attempt limit and backoff do not apply. */
  public Delivery retry(UUID entity, UUID noteId) {
    if (!repository.resetForRetry(entity, noteId))
      return repository.isPostedInEntity(entity, noteId) ? new Delivery(Outcome.ALREADY_POSTED, null) : new Delivery(Outcome.NOT_FOUND, null);
    return deliver(noteId, true);
  }

  private Delivery deliver(UUID noteId, boolean manual) {
    if (!enabled) return new Delivery(Outcome.DISABLED, null);
    var claimed = repository.claim(noteId, manual, AUTOMATIC_ATTEMPTS, clock.instant().plus(LEASE));
    if (claimed.isEmpty()) return new Delivery(repository.isPosted(noteId) ? Outcome.ALREADY_POSTED : Outcome.WAITING, null);
    var note = claimed.get();
    VworkConnectionService.Access access;
    try { access = connections.syncAccess(); }
    catch (RuntimeException unavailable) { return failed(note, "VWORK_UNAVAILABLE", false); }
    try {
      // Settle any earlier attempt first: an identical note already on the job means the write did succeed.
      VworkClient.Job current = access.provider().job(access.credential(), note.vworkJobId());
      if (current.notes().stream().anyMatch(existing -> same(existing, note.body()))) {
        repository.markPosted(note);
        return new Delivery(Outcome.POSTED, null);
      }
      access.provider().addNote(access.credential(), note.vworkJobId(), note.body());
      repository.markPosted(note);
      return new Delivery(Outcome.POSTED, null);
    } catch (VworkFailure failure) {
      connections.recordRateLimit(access, failure);
      int status = failure.upstreamStatus();
      // 0 and 5xx mean vWork may or may not have applied the note; only a definite rejection is a plain failure.
      return failed(note, safe(failure.code()), status == 0 || status >= 500);
    } catch (RuntimeException failure) {
      return failed(note, "VWORK_NOTE_FAILED", true);
    }
  }

  /** Notes still owed that automatic retry may attempt now. */
  public int retryDue(int limit) {
    int done = 0;
    for (UUID id : repository.due(AUTOMATIC_ATTEMPTS, limit)) {
      var result = deliver(id, false);
      if (result.outcome() == Outcome.POSTED) done++;
      if (result.outcome() == Outcome.DISABLED) break;
    }
    return done;
  }

  private Delivery failed(VworkJobNoteRepository.Note note, String code, boolean unknown) {
    long minutes = Math.min(60, 1L << Math.min(note.attempts(), 6));
    repository.markFailed(note.id(), unknown, code,
        clock.instant().plus(Duration.ofMinutes(minutes)).plusSeconds(ThreadLocalRandom.current().nextInt(0, 30)));
    return new Delivery(unknown ? Outcome.UNKNOWN : Outcome.FAILED, code);
  }

  private static boolean same(String a, String b) { return Objects.equals(normalise(a), normalise(b)); }
  private static String normalise(String value) { return value == null ? null : value.strip().replaceAll("\\s+", " "); }
  private static String safe(String code) { return code != null && code.matches("[A-Z0-9_]{1,80}") ? code : "VWORK_PROVIDER_FAILED"; }
}
