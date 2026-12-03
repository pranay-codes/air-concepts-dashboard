package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.workitems.sync.InvoiceStatusRefresh;
import com.airconcepts.dashboard.xero.TenantAccess;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * GL-STATUS-09: checks Xero for each of an entity's jobs that still awaits invoicing, as part of every sync. It applies the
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
  public VworkInvoiceStatusRefresh(VworkJobRepository repository, CompletedJobWorkflow workflow, TransactionTemplate tx, Clock clock) {
    this.repository = repository; this.workflow = workflow; this.tx = tx; this.clock = clock;
  }

  /** Not transactional: each job runs its own short transactions around its provider calls. */
  @Override public Result refresh(UUID entity, Supplier<TenantAccess> access) {
    List<String> jobs = tx.execute(status -> repository.awaitingInvoice(entity, MAX_JOBS));
    Instant deadline = clock.instant().plus(TIME_LIMIT);
    int checked = 0, failed = 0;
    for (String job : jobs) {
      if (clock.instant().isAfter(deadline)) break;
      try {
        var evaluation = workflow.run(entity, job, access, true);
        if (evaluation.isPresent() && evaluation.get().discovery().kind() == CompletedJobWorkflow.Kind.UNAVAILABLE) failed++;
        else checked++;
      } catch (RuntimeException failure) {
        failed++;
        log.warn("Invoice status check failed for a vWork job");
      }
    }
    return new Result(checked, failed, jobs.size() - checked - failed);
  }
}
