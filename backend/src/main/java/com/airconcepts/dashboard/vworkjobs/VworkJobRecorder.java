package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores one vWork read in the vWork Jobs table (GL-VJ-03). Database work only: it never calls vWork or Xero. Reads can arrive
 * out of order from webhooks and sync, so the newest read wins and an older one is ignored.
 */
@Service
public class VworkJobRecorder {
  public enum Disposition { CREATED, UPDATED, UNCHANGED, STALE, OTHER_ENTITY }
  /** evaluate is true when the job's invoicing status needs the completed-job workflow to run. */
  public record Recorded(Disposition disposition, boolean evaluate) {}
  private final VworkJobRepository repository;
  private final Duration historicAfter;
  public VworkJobRecorder(VworkJobRepository repository,
      @Value("${dashboard.vwork-jobs.notify-max-age-days:7}") int notifyMaxAgeDays) {
    this.repository = repository; this.historicAfter = Duration.ofDays(Math.max(1, notifyMaxAgeDays));
  }

  @Transactional
  public Recorded record(UUID entity, VworkClient.Job job, Instant readAt, VworkJobSink.Source source) {
    Objects.requireNonNull(entity); Objects.requireNonNull(job); Objects.requireNonNull(readAt);
    if (job.id() == null || job.id().isBlank() || job.id().length() > 120 || job.status() == null)
      throw new IllegalArgumentException("Invalid vWork job");
    repository.lockJob(job.id());
    var existing = repository.lockByVworkId(job.id());
    String status = job.status().name();
    boolean completed = job.status() == VworkClient.Status.COMPLETED;
    var quote = repository.quoteFor(entity, job.id());
    String customer = blankToNull(job.customerName()) != null ? job.customerName() : quote.map(VworkJobRepository.QuoteLink::customerName).orElse(null);
    String reference = blankToNull(job.reference());
    if (existing.isEmpty()) {
      boolean historic = completed && isHistoric(job.completedAt(), readAt, source);
      UUID id = repository.insert(entity, job.id(), reference, customer, job.description(), status, job.workerName(), job.plannedStart(),
          job.completedAt(), historic, completed ? readAt : null, readAt);
      repository.recordLocation(entity,id,job.siteAddress(),job.contactDetails());
      repository.event(entity, id, null, sourceName(source), "JOB_OBSERVED", status, null, status);
      if (completed) repository.event(entity, id, null, sourceName(source), "JOB_COMPLETED", status, null, status);
      return new Recorded(Disposition.CREATED, completed);
    }
    var row = existing.get();
    if (!row.entityId().equals(entity)) return new Recorded(Disposition.OTHER_ENTITY, false);
    // An equal timestamp is the same read arriving twice, which changes nothing.
    if (!readAt.isAfter(row.fetchedAt())) return new Recorded(Disposition.STALE, false);
    Instant firstSeen = row.firstCompletedSeenAt();
    boolean historic = row.historic();
    if (completed && firstSeen == null) { firstSeen = readAt; historic = isHistoric(job.completedAt(), readAt, source); }
    boolean changed = !status.equals(row.vworkStatus()) || !Objects.equals(job.workerName(), row.workerName())
        || !sameSecond(job.plannedStart(), row.scheduledStart()) || !sameSecond(job.completedAt(), row.completedAt()) || row.deleted();
    if (repository.updateObserved(row.id(), row.version(), reference, customer, job.description(), status, job.workerName(),
        job.plannedStart(), job.completedAt(), historic, firstSeen, readAt) != 1)
      throw new IllegalStateException("The vWork job changed during recording");
    repository.recordLocation(entity,row.id(),job.siteAddress(),job.contactDetails());
    if (!status.equals(row.vworkStatus())) {
      repository.event(entity, row.id(), null, sourceName(source), "STATUS_CHANGED", status, row.vworkStatus(), status);
      if (completed) repository.event(entity, row.id(), null, sourceName(source), "JOB_COMPLETED", status, row.vworkStatus(), status);
    }
    var invoicing = row.invoicing();
    boolean evaluate = (completed && invoicing == InvoicingStatus.NOT_COMPLETED)
        || (!completed && invoicing == InvoicingStatus.READY_TO_INVOICE)
        || (!completed && invoicing == InvoicingStatus.NEEDS_REVIEW && !row.hasInvoice());
    return new Recorded(changed ? Disposition.UPDATED : Disposition.UNCHANGED, evaluate);
  }

  /** The job is gone from vWork. A job with an invoice keeps it and is flagged; one without is simply no longer awaiting one. */
  @Transactional
  public boolean markDeleted(UUID entity, String vworkJobId, Instant readAt) {
    repository.lockJob(vworkJobId);
    var existing = repository.lockInEntity(entity, vworkJobId);
    if (existing.isEmpty() || existing.get().deleted() || !readAt.isAfter(existing.get().fetchedAt())) return false;
    var row = existing.get();
    if (repository.markDeleted(row.id(), row.version(), readAt) != 1) throw new IllegalStateException("The vWork job changed during recording");
    repository.event(entity, row.id(), null, "SYNC", "JOB_DELETED", null, row.vworkStatus(), "DELETED");
    return true;
  }

  private boolean isHistoric(Instant completedAt, Instant readAt, VworkJobSink.Source source) {
    return completedAt != null ? completedAt.isBefore(readAt.minus(historicAfter)) : source == VworkJobSink.Source.BACKFILL;
  }
  private static String sourceName(VworkJobSink.Source source) { return source == VworkJobSink.Source.WEBHOOK ? "WEBHOOK" : "SYNC"; }
  private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value; }
  private static boolean sameSecond(Instant a, Instant b) { return a == null ? b == null : b != null && a.getEpochSecond() == b.getEpochSecond(); }
}
