package com.airconcepts.dashboard.workitems.sync;

import com.airconcepts.dashboard.vwork.VworkClient;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Receives every vWork job the sync reads for an entity, linked to a quote or not (GL-VJ-03). The vWork Jobs module
 * implements it; the quote sync only depends on this boundary.
 */
public interface VworkJobSink {
  enum Source { SYNC, BACKFILL, WEBHOOK }
  /**
   * Records one job already read from vWork at readAt, the moment the request was made. Must be idempotent, must ignore a
   * read older than the one it already holds, and must not call vWork.
   */
  void observe(UUID entity, VworkClient.Job job, Instant readAt, Source source);
  /** The start of the one-off backfill when it is still due for the entity; empty once it has completed. */
  Optional<Instant> backfillFrom(UUID entity, Instant now);
  void backfillComplete(UUID entity, Instant at);

  VworkJobSink NONE = new VworkJobSink() {
    @Override public void observe(UUID entity, VworkClient.Job job, Instant readAt, Source source) {}
    @Override public Optional<Instant> backfillFrom(UUID entity, Instant now) { return Optional.empty(); }
    @Override public void backfillComplete(UUID entity, Instant at) {}
  };
}
