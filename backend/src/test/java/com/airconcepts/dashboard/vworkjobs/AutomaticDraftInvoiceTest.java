package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GL-VJ-12: a job that has just become Ready to Invoice gets its draft automatically when the organisation allows it. */
class AutomaticDraftInvoiceTest {
  private final UUID entity = UUID.randomUUID();
  private final CompletedJobWorkflow workflow = mock(CompletedJobWorkflow.class);
  private final VworkJobInvoiceService invoices = mock(VworkJobInvoiceService.class);
  private final GreenLineSettingsRepository settings = mock(GreenLineSettingsRepository.class);
  private final AutomaticDraftInvoice automatic = new AutomaticDraftInvoice(workflow, invoices, settings);
  private final VworkJobRepository.Row notCompleted = JobRows.completed(entity, "55", InvoicingStatus.NOT_COMPLETED, null, null, 3);
  private final CompletedJobWorkflow.Applied ready = new CompletedJobWorkflow.Applied(InvoicingStatus.READY_TO_INVOICE, null, List.of());

  private void evaluation(VworkJobRepository.Row before, CompletedJobWorkflow.Kind kind, CompletedJobWorkflow.Applied applied) {
    when(workflow.evaluateDetailed(entity, "55")).thenReturn(Optional.of(
        new CompletedJobWorkflow.Evaluation(before, new CompletedJobWorkflow.Discovery(kind, null, null), applied)));
  }

  @Test void glvj12_ac1_aJobThatJustBecameReadyIsInvoicedAutomaticallyWhenTheSettingIsOn() {
    evaluation(notCompleted, CompletedJobWorkflow.Kind.NONE, ready);
    when(settings.autoDraftInvoiceEnabled(entity)).thenReturn(true);
    assertThat(automatic.evaluate(entity, "55")).contains(ready);
    verify(invoices).createAutomatically(entity, "55");
  }

  @Test void glvj12_ac5_theOrganisationSettingTurnsAutomaticCreationOff() {
    evaluation(notCompleted, CompletedJobWorkflow.Kind.NONE, ready);
    when(settings.autoDraftInvoiceEnabled(entity)).thenReturn(false);
    assertThat(automatic.evaluate(entity, "55")).contains(ready);
    verifyNoInteractions(invoices);
  }

  @Test void glvj12_ac1_onlyACompleteEmptySearchThatMovedTheJobIntoReadyTriggersCreation() {
    when(settings.autoDraftInvoiceEnabled(entity)).thenReturn(true);
    var alreadyReady = JobRows.completed(entity, "55", InvoicingStatus.READY_TO_INVOICE, null, null, 3);
    evaluation(alreadyReady, CompletedJobWorkflow.Kind.NONE, ready);
    automatic.evaluate(entity, "55");
    evaluation(notCompleted, CompletedJobWorkflow.Kind.UNAVAILABLE, ready);
    automatic.evaluate(entity, "55");
    evaluation(JobRows.historic(notCompleted), CompletedJobWorkflow.Kind.NONE, ready);
    automatic.evaluate(entity, "55");
    evaluation(notCompleted, CompletedJobWorkflow.Kind.NONE, null);
    automatic.evaluate(entity, "55");
    evaluation(notCompleted, CompletedJobWorkflow.Kind.AMBIGUOUS,
        new CompletedJobWorkflow.Applied(InvoicingStatus.NEEDS_REVIEW, "INVOICE_MULTIPLE_MATCHES", List.of()));
    automatic.evaluate(entity, "55");
    when(workflow.evaluateDetailed(entity, "55")).thenReturn(Optional.empty());
    assertThat(automatic.evaluate(entity, "55")).isEmpty();
    verifyNoInteractions(invoices);
  }

  @Test void glvj12_ac3_aFailedAutomaticAttemptNeverBreaksTheEvaluation() {
    evaluation(notCompleted, CompletedJobWorkflow.Kind.NONE, ready);
    when(settings.autoDraftInvoiceEnabled(entity)).thenReturn(true);
    when(invoices.createAutomatically(entity, "55")).thenThrow(new IllegalStateException("simulated"));
    assertThat(automatic.evaluate(entity, "55")).contains(ready);
    when(settings.autoDraftInvoiceEnabled(entity)).thenThrow(new IllegalStateException("database"));
    assertThat(automatic.evaluate(entity, "55")).contains(ready);
  }

  @Test void glvj04_aWorkflowFailureStillSurfacesToTheCaller() {
    when(workflow.evaluateDetailed(entity, "55")).thenThrow(new IllegalStateException("database"));
    assertThatThrownBy(() -> automatic.evaluate(entity, "55")).isInstanceOf(IllegalStateException.class);
    verifyNoInteractions(invoices);
  }
}
