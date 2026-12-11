package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.workitems.sync.InvoiceStatusRefresh;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroSyncCursors;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * GL-STATUS-09 and GL-XB-03: checks each of an entity's jobs that still awaits invoicing, after one changed-invoices read. It applies the
 * same completed-job workflow as the background recheck, so it only reads Xero and repeating it changes nothing further.
 */
@Service
public class VworkInvoiceStatusRefresh implements InvoiceStatusRefresh {
  private static final Logger log = LoggerFactory.getLogger(VworkInvoiceStatusRefresh.class);
  static final int MAX_JOBS = 100;
  /** A manual sync is one web request, so no new check is started after this. The next sync takes the oldest first. */
  static final Duration TIME_LIMIT = Duration.ofSeconds(15);
  private final VworkJobRepository repository;
  private final CompletedJobWorkflow workflow;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final StoredInvoices stored;
  private final XeroSyncCursors cursors;
  private PaymentWatch payments = PaymentWatch.NONE;
  @Autowired(required = false)
  public void setPaymentWatch(PaymentWatch payments) { this.payments = payments; }
  public VworkInvoiceStatusRefresh(VworkJobRepository repository, CompletedJobWorkflow workflow, TransactionTemplate tx, Clock clock,
      StoredInvoices stored, XeroSyncCursors cursors) {
    this.repository = repository; this.workflow = workflow; this.tx = tx; this.clock = clock;
    this.stored = stored; this.cursors = cursors;
  }

  /** Not transactional: each job runs its own short transactions around its provider calls. */
  @Override public Result refresh(UUID entity, Supplier<TenantAccess> access) {
    List<String> jobs = tx.execute(status -> repository.awaitingInvoice(entity, MAX_JOBS));
    cursors.attempted(entity, XeroSyncCursors.Kind.INVOICES, clock.instant());
    // Nothing waiting means nothing to ask Xero; the next refresh still reads from the same cursor.
    // An invoiced job still awaiting payment needs only the changed-invoices read, which the mock gateway does not have.
    boolean awaitingPayment = payments.awaiting(entity);
    if (jobs.isEmpty() && !(awaitingPayment && stored.enabled())) return new Result(0, 0, 0);
    CompletedJobWorkflow.InvoiceReads copied = null;
    Supplier<TenantAccess> resolved = access;
    if (stored.enabled()) {
      TenantAccess current = access.get();
      stored.refresh(entity, current);
      copied = stored.reads(entity);
      resolved = () -> current;
    }
    var reads = copied;
    var provider = resolved;
    Instant deadline = clock.instant().plus(TIME_LIMIT);
    int checked = 0, failed = 0;
    for (String job : jobs) {
      if (clock.instant().isAfter(deadline)) break;
      try {
        var evaluation = reads == null ? workflow.run(entity, job, provider, true) : workflow.run(entity, job, provider, true, reads);
        if (evaluation.isPresent() && evaluation.get().discovery().kind() == CompletedJobWorkflow.Kind.UNAVAILABLE) failed++;
        else checked++;
      } catch (RuntimeException failure) {
        failed++;
        log.warn("Invoice status check failed for a vWork job");
      }
    }
    if (awaitingPayment) payments.checked(entity);
    return new Result(checked, failed, jobs.size() - checked - failed);
  }
}
