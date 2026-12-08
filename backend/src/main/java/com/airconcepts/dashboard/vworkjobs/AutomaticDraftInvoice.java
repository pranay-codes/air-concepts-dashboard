package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * GL-VJ-12: runs the completed-job workflow for a vWork read and, when that moves a job into Ready to Invoice, creates its
 * draft invoice as if a Financial Admin had pressed Create draft invoice, if the organisation allows it. A workflow failure
 * reaches the caller as before; the automatic attempt itself never fails the read.
 */
@Service
public class AutomaticDraftInvoice {
  private static final Logger log = LoggerFactory.getLogger(AutomaticDraftInvoice.class);
  private final CompletedJobWorkflow workflow;
  private final VworkJobInvoiceService invoices;
  private final GreenLineSettingsRepository settings;
  public AutomaticDraftInvoice(CompletedJobWorkflow workflow, VworkJobInvoiceService invoices, GreenLineSettingsRepository settings) {
    this.workflow = workflow; this.invoices = invoices; this.settings = settings;
  }

  public Optional<CompletedJobWorkflow.Applied> evaluate(UUID entity, String vworkJobId) {
    var evaluation = workflow.evaluateDetailed(entity, vworkJobId);
    if (evaluation.isPresent() && CompletedJobWorkflow.becameReady(evaluation.get())) {
      try {
        if (settings.autoDraftInvoiceEnabled(entity)) invoices.createAutomatically(entity, vworkJobId);
      } catch (RuntimeException failure) { log.warn("Automatic draft invoice deferred to the manual action for a vWork job"); }
    }
    return evaluation.map(CompletedJobWorkflow.Evaluation::applied);
  }
}
