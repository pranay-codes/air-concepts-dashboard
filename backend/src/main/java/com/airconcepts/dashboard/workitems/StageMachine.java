package com.airconcepts.dashboard.workitems;

import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Pure Service Jobs workflow decisions (GL-VJ-02). The workflow runs Quoted, To schedule, Job created, and ends there: once vWork
 * has confirmed the job, scheduling, completion and invoicing belong to the vWork job. The Xero quote status is an input only;
 * it never overwrites the dashboard stage. Persistence, audit, authorisation and mirror updates belong to callers.
 */
public final class StageMachine {
  public enum QuoteStatus { DRAFT, SENT, ACCEPTED, DECLINED, DELETED, INVOICED }

  public record Settings(UUID defaultOwnerId, boolean defaultOwnerActive,
      UUID serviceManagerId, boolean serviceManagerActive) {}

  /** The caller determines backfill eligibility and whether a matching invoice exists. */
  public record InitialContext(boolean entityEnabled, boolean firstSync,
      boolean withinBackfillWindow, boolean matchingInvoice) {}

  public record State(WorkItemStage stage, UUID ownerId, String closeReason, String closingNote,
      boolean jobLinked, Set<String> attention) {
    public State {
      Objects.requireNonNull(stage, "stage");
      attention = Set.copyOf(attention);
    }
  }

  public sealed interface Event permits QuoteObserved, CloseLost, LinkJob {}
  public record QuoteObserved(QuoteStatus status, QuoteStatus previousStatus) implements Event {
    public QuoteObserved(QuoteStatus status) { this(status, null); }
  }
  public record CloseLost(String reason) implements Event {}
  /** vWork has confirmed a job for this quote, whether created by the dashboard or found by the sync. */
  public record LinkJob() implements Event {}
  /** A null event denotes no audit event; mirror fields can still need refreshing. */
  public record Result(State state, String event) {}

  private StageMachine() {}

  public static Optional<Result> create(QuoteStatus status, InitialContext context, Settings settings) {
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(settings, "settings");
    if (!context.entityEnabled()) return Optional.empty();
    State initial = new State(WorkItemStage.QUOTED, null, null, null, false, Set.of());
    State created;
    switch (status) {
      case DRAFT, SENT -> created = handOff(initial, WorkItemStage.QUOTED, settings.defaultOwnerId(),
          settings.defaultOwnerActive(), "NO_DEFAULT_OWNER").state();
      case ACCEPTED -> {
        if (context.firstSync() && (!context.withinBackfillWindow() || context.matchingInvoice())) return Optional.empty();
        created = handOff(initial, WorkItemStage.TO_SCHEDULE, settings.serviceManagerId(),
            settings.serviceManagerActive(), "NO_SERVICE_MANAGER").state();
      }
      case DECLINED -> {
        if (context.firstSync()) return Optional.empty();
        created = close(initial, "LOST", "Declined in Xero", "ITEM_CREATED").state();
      }
      case INVOICED -> {
        // GL-VJ-02: an invoiced quote does not change the workflow. It is created as an accepted quote awaiting its job.
        if (context.firstSync()) return Optional.empty();
        created = handOff(initial, WorkItemStage.TO_SCHEDULE, settings.serviceManagerId(),
            settings.serviceManagerActive(), "NO_SERVICE_MANAGER").state();
      }
      case DELETED -> { return Optional.empty(); }
      default -> throw new IllegalStateException("Unknown quote status");
    }
    return Optional.of(new Result(created, "ITEM_CREATED"));
  }

  public static Result apply(State state, Event event, Settings settings) {
    Objects.requireNonNull(state, "state");
    Objects.requireNonNull(event, "event");
    Objects.requireNonNull(settings, "settings");
    if (event instanceof CloseLost manual) return closeLost(state, manual.reason());
    if (event instanceof LinkJob) return linkJob(state);
    if (state.stage() == WorkItemStage.CLOSED) return unchanged(state);
    if (event instanceof QuoteObserved quote) return quote(state, quote, settings);
    throw new IllegalArgumentException("Unsupported event");
  }

  private static Result quote(State s, QuoteObserved observed, Settings settings) {
    QuoteStatus status = Objects.requireNonNull(observed.status());
    if (s.stage() == WorkItemStage.JOB_CREATED) return unchanged(s);
    if (s.stage() == WorkItemStage.QUOTED) {
      return switch (status) {
        case ACCEPTED -> handOff(s, WorkItemStage.TO_SCHEDULE, settings.serviceManagerId(),
            settings.serviceManagerActive(), "NO_SERVICE_MANAGER");
        case DECLINED -> close(s, "LOST", "Declined in Xero", "STAGE_CHANGED");
        case DELETED -> close(s, "LOST", "Deleted in Xero", "STAGE_CHANGED");
        case DRAFT, SENT, INVOICED -> unchanged(s);
      };
    }
    if (status == observed.previousStatus()) return unchanged(s);
    if (status == QuoteStatus.SENT || status == QuoteStatus.DECLINED
        || status == QuoteStatus.DELETED || status == QuoteStatus.DRAFT) {
      return attention(s, "XERO_STATUS_REGRESSED");
    }
    return unchanged(s);
  }

  private static Result closeLost(State s, String reason) {
    if (s.stage() != WorkItemStage.QUOTED || reason == null || reason.isBlank() || reason.length() > 500)
      throw new IllegalArgumentException("Close-lost action is not valid");
    return close(s, "LOST", reason, "CLOSED_LOST");
  }

  /** Job created is reached only when a job is confirmed; hand-off codes belong to the earlier stages and are cleared. */
  private static Result linkJob(State s) {
    if (s.stage() == WorkItemStage.CLOSED || s.jobLinked()) {
      throw new IllegalArgumentException("Job cannot be linked in this state");
    }
    Set<String> codes = new HashSet<>(s.attention());
    codes.remove("NO_SERVICE_MANAGER");
    codes.remove("NO_DEFAULT_OWNER");
    codes.remove("OWNER_INACTIVE");
    boolean moved = s.stage() != WorkItemStage.JOB_CREATED;
    return new Result(new State(WorkItemStage.JOB_CREATED, s.ownerId(), null, null, true, codes), moved ? "JOB_CREATED" : "JOB_LINKED");
  }

  private static Result handOff(State s, WorkItemStage stage, UUID owner, boolean active, String missingCode) {
    Set<String> codes = new HashSet<>(s.attention());
    codes.remove("NO_SERVICE_MANAGER");
    codes.remove("NO_DEFAULT_OWNER");
    codes.remove("OWNER_INACTIVE");
    if (owner == null) codes.add(missingCode);
    else if (!active) codes.add("OWNER_INACTIVE");
    UUID assigned = owner != null && active ? owner : null;
    return new Result(new State(stage, assigned, null, null, s.jobLinked(), codes), "STAGE_CHANGED");
  }

  private static Result close(State s, String reason, String note, String event) {
    return new Result(new State(WorkItemStage.CLOSED, s.ownerId(), reason, note, s.jobLinked(), s.attention()), event);
  }

  private static Result attention(State s, String code) {
    if (s.attention().contains(code)) return unchanged(s);
    Set<String> codes = new HashSet<>(s.attention());
    codes.add(code);
    return new Result(new State(s.stage(), s.ownerId(), s.closeReason(), s.closingNote(), s.jobLinked(), codes), "ATTENTION_RAISED");
  }

  private static Result unchanged(State s) { return new Result(s, null); }
}
