package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Entry point for every vWork read, whether from reconciliation or a webhook (GL-VJ-03, GL-VJ-09). It records the job, then
 * runs the completed-job workflow when the job's invoicing status needs it, including the automatic draft invoice for a job
 * that has just become Ready to Invoice (GL-VJ-12). A workflow failure never loses the recorded job.
 */
@Service
public class VworkJobIngest implements VworkJobSink {
  private static final Logger log = LoggerFactory.getLogger(VworkJobIngest.class);
  private final VworkJobRecorder recorder;
  private final AutomaticDraftInvoice workflow;
  private final VworkJobRepository repository;
  private final int backfillDays;
  public VworkJobIngest(VworkJobRecorder recorder, AutomaticDraftInvoice workflow, VworkJobRepository repository,
      @Value("${dashboard.vwork-jobs.backfill-days:90}") int backfillDays) {
    this.recorder = recorder; this.workflow = workflow; this.repository = repository; this.backfillDays = Math.max(1, Math.min(365, backfillDays));
  }

  @Override public void observe(UUID entity, VworkClient.Job job, Instant readAt, Source source) {
    var recorded = recorder.record(entity, job, readAt, source);
    if (recorded.evaluate()) {
      try { workflow.evaluate(entity, job.id()); }
      catch (RuntimeException failure) { log.warn("Completed-job workflow deferred for a vWork job"); }
    }
  }

  /** The job no longer exists in vWork. */
  public void deleted(UUID entity, String vworkJobId, Instant readAt) {
    recorder.markDeleted(entity, vworkJobId, readAt);
  }

  @Override public Optional<Instant> backfillFrom(UUID entity, Instant now) { return repository.backfillFrom(entity, now, backfillDays); }
  @Override public void backfillComplete(UUID entity, Instant at) { repository.backfillComplete(entity, at); }
}
