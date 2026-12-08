package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.workitems.sync.InvoiceStatusRefresh;
import com.airconcepts.dashboard.xero.XeroCallBudget;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Background work for vWork Jobs on the single API host: webhook processing, note retries, emails, and the bounded recheck of
 * completed jobs against Xero (the reconciliation of vWork itself runs in the existing per-entity sync).
 */
@Component
@ConditionalOnProperty(name = "dashboard.vwork-jobs.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class VworkJobsScheduler {
  private static final Logger log = LoggerFactory.getLogger(VworkJobsScheduler.class);
  private final VworkWebhookProcessor webhooks;
  private final VworkJobNoteService notes;
  private final JobNotificationService emails;
  private final VworkJobRepository repository;
  private final AutomaticDraftInvoice workflow;
  private final VworkWebhookInbox inbox;
  private final InvoiceStatusRefresh invoices;
  private final XeroConnectionService xero;
  private final Clock clock;
  private final int recheckBatch;
  private volatile Instant lastRecheck = Instant.EPOCH, lastPurge = Instant.EPOCH;
  public VworkJobsScheduler(VworkWebhookProcessor webhooks, VworkJobNoteService notes, JobNotificationService emails,
      VworkJobRepository repository, AutomaticDraftInvoice workflow, VworkWebhookInbox inbox, Clock clock,
      InvoiceStatusRefresh invoices, XeroConnectionService xero,
      @Value("${dashboard.vwork-jobs.recheck-batch:25}") int recheckBatch) {
    this.webhooks = webhooks; this.notes = notes; this.emails = emails; this.repository = repository; this.workflow = workflow;
    this.inbox = inbox; this.clock = clock; this.invoices = invoices; this.xero = xero;
    this.recheckBatch = Math.max(1, Math.min(100, recheckBatch));
  }

  @Scheduled(fixedDelay = 15000, initialDelay = 20000)
  public void tick() {
    XeroCallBudget.inBackground(this::work);
  }

  private void work() {
    run("webhooks", () -> webhooks.processDue(50));
    run("notes", () -> notes.retryDue(20));
    run("emails", () -> emails.dispatchDue(20));
    Instant now = clock.instant();
    if (now.isAfter(lastRecheck.plus(Duration.ofMinutes(1)))) { lastRecheck = now; run("recheck", this::recheck); }
    if (now.isAfter(lastPurge.plus(Duration.ofHours(6)))) { lastPurge = now; run("purge", () -> inbox.purge(now.minus(Duration.ofDays(30)))); }
  }

  /**
   * Completed jobs never checked are looked up once each. Jobs already awaiting invoicing are refreshed a whole entity at
   * a time, from the invoices changed in Xero since its last refresh.
   */
  int recheck() {
    int done = 0;
    var seen = new java.util.HashSet<String>();
    for (var target : repository.uncheckedCompleted(recheckBatch)) {
      if (!seen.add(target.vworkJobId()) || done >= recheckBatch) continue;
      try { workflow.evaluate(target.entityId(), target.vworkJobId()); done++; }
      catch (RuntimeException failure) { log.warn("Invoice recheck deferred for a vWork job"); }
    }
    for (var entity : repository.invoiceRefreshDue(clock.instant())) {
      try { done += invoices.refresh(entity, () -> xero.systemAccess(entity)).checked(); }
      catch (RuntimeException failure) { log.warn("Invoice refresh deferred for an entity"); }
    }
    return done;
  }

  private void run(String name, java.util.function.Supplier<Object> task) {
    try { task.get(); }
    catch (RuntimeException failure) { log.warn("vWork jobs background task {} failed", name); }
  }
}
