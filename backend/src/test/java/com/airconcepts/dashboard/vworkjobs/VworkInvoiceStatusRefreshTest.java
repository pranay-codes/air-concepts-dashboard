package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import com.airconcepts.dashboard.xero.XeroInvoiceClient;
import com.airconcepts.dashboard.xero.XeroSyncCursors;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** GL-STATUS-09: the invoice status step of a sync, run through the real completed-job workflow. */
class VworkInvoiceStatusRefreshTest {
  private final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID();
  private final VworkJobRepository repository = mock(VworkJobRepository.class);
  private final InvoiceGateway gateway = mock(InvoiceGateway.class);
  private final XeroConnectionService xero = mock(XeroConnectionService.class);
  private final VworkJobNoteService notes = mock(VworkJobNoteService.class);
  private final Clock clock = mock(Clock.class);
  private final StoredInvoices stored = mock(StoredInvoices.class);
  private final XeroSyncCursors cursors = mock(XeroSyncCursors.class);
  private final TenantAccess access = new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic", Set.of("accounting.invoices.read"));
  private final VworkInvoiceStatusRefresh refresh = new VworkInvoiceStatusRefresh(repository,
      new CompletedJobWorkflow(repository, gateway, xero, notes, Tx.template(), clock), Tx.template(), clock, stored, cursors);

  private VworkJobRepository.Row job(String id, boolean sent) {
    var held = JobRows.invoice(UUID.randomUUID(), tenant, sent ? "AUTHORISED" : "DRAFT", false, "DASHBOARD_DRAFT");
    var row = JobRows.completed(entity, id, InvoicingStatus.INVOICE_CREATED, UUID.randomUUID(), held, 1);
    when(repository.find(entity, id)).thenReturn(Optional.of(row));
    when(repository.lockInEntity(entity, id)).thenReturn(Optional.of(row));
    when(repository.unlinkedInvoiceIds(row.id())).thenReturn(Set.of());
    when(repository.apply(eq(row.id()), eq(1), any())).thenReturn(1);
    when(gateway.read(access, held.id())).thenReturn(new XeroInvoiceClient.WorkflowInvoice(held.id(), "INV-" + id,
        sent ? InvoiceStatus.AUTHORISED : InvoiceStatus.DRAFT, BigDecimal.TEN, BigDecimal.TEN, null, sent, "J-" + id,
        UUID.randomUUID(), LocalDate.of(2026, 12, 2)));
    return row;
  }

  private void awaiting(String... ids) {
    when(repository.awaitingInvoice(eq(entity), anyInt())).thenReturn(List.of(ids));
    when(gateway.available()).thenReturn(true);
    when(clock.instant()).thenReturn(JobRows.NOW);
    when(notes.enqueue(any(), any(), any(), any(), any(), any())).thenReturn(UUID.randomUUID());
  }

  private VworkJobRepository.Change change(VworkJobRepository.Row row) {
    var captor = ArgumentCaptor.forClass(VworkJobRepository.Change.class);
    verify(repository).apply(eq(row.id()), eq(1), captor.capture());
    return captor.getValue();
  }

  @Test void glStatus09_aSentInvoiceBecomesInvoicedWithNoOutstandingAction() {
    var row = job("1", true);
    awaiting("1");
    assertThat(refresh.refresh(entity, () -> access)).isEqualTo(new com.airconcepts.dashboard.workitems.sync.InvoiceStatusRefresh.Result(1, 0, 0));
    assertThat(change(row).status()).isEqualTo(InvoicingStatus.INVOICED);
    assertThat(change(row).status().nextAction()).isNull();
  }

  @Test void glStatus09_aDraftStaysAwaitingReviewAndSend() {
    var row = job("1", false);
    awaiting("1");
    refresh.refresh(entity, () -> access);
    assertThat(change(row).status()).isEqualTo(InvoicingStatus.INVOICE_CREATED);
  }

  @Test void glStatus09_usesTheCallersXeroAccessForThatEntityOnly() {
    job("1", true);
    awaiting("1");
    refresh.refresh(entity, () -> access);
    verify(repository).awaitingInvoice(eq(entity), anyInt());
    verify(gateway).read(eq(access), any());
    verify(xero, never()).systemAccess(any());
  }

  @Test void glStatus09_aFailedCheckIsCountedKeepsTheStatusAndDoesNotStopTheRest() {
    var broken = job("1", true);
    var healthy = job("2", true);
    awaiting("1", "2");
    when(gateway.read(access, broken.invoice().id())).thenThrow(new ProviderFailure("XERO_UNAVAILABLE", "down", 503, null));
    var result = refresh.refresh(entity, () -> access);
    assertThat(result.checked()).isEqualTo(1);
    assertThat(result.failed()).isEqualTo(1);
    verify(repository, never()).apply(eq(broken.id()), anyInt(), any());
    verify(repository).touchInvoiceCheck(broken.id(), JobRows.NOW);
    assertThat(change(healthy).status()).isEqualTo(InvoicingStatus.INVOICED);
  }

  @Test void glStatus09_anUnexpectedErrorOnOneJobDoesNotStopTheRest() {
    job("1", true);
    var healthy = job("2", true);
    awaiting("1", "2");
    when(repository.find(entity, "1")).thenThrow(new IllegalStateException("database"));
    assertThat(refresh.refresh(entity, () -> access).failed()).isEqualTo(1);
    assertThat(change(healthy).status()).isEqualTo(InvoicingStatus.INVOICED);
  }

  @Test void glXb03_awaitingJobsAreJudgedAgainstTheRefreshedCopy() {
    var row = job("1", true);
    awaiting("1");
    var reads = mock(CompletedJobWorkflow.InvoiceReads.class);
    when(reads.read(access, row.invoice().id())).thenReturn(new XeroInvoiceClient.WorkflowInvoice(row.invoice().id(), "INV-1",
        InvoiceStatus.AUTHORISED, BigDecimal.TEN, BigDecimal.TEN, null, true, "J-1", UUID.randomUUID(), LocalDate.of(2026, 12, 2)));
    when(stored.enabled()).thenReturn(true);
    when(stored.reads(entity)).thenReturn(reads);
    assertThat(refresh.refresh(entity, () -> access).checked()).isEqualTo(1);
    var order = inOrder(cursors, stored);
    order.verify(cursors).attempted(entity, XeroSyncCursors.Kind.INVOICES, JobRows.NOW);
    order.verify(stored).refresh(entity, access);
    verify(gateway, never()).read(any(), any());
    verify(gateway, never()).find(any(), any(), any());
    assertThat(change(row).status()).isEqualTo(InvoicingStatus.INVOICED);
  }

  @Test void glXb03_aFailedInvoiceReadChecksNoJobAndStillRecordsTheAttempt() {
    job("1", true);
    awaiting("1");
    when(stored.enabled()).thenReturn(true);
    var failure = new ProviderFailure("XERO_RATE_LIMITED", "limited", 429, null);
    doThrow(failure).when(stored).refresh(entity, access);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> refresh.refresh(entity, () -> access)).isSameAs(failure);
    verify(cursors).attempted(entity, XeroSyncCursors.Kind.INVOICES, JobRows.NOW);
    verify(repository, never()).apply(any(), anyInt(), any());
  }

  @Test void glXb03_nothingAwaitingAnInvoiceMakesNoXeroCall() {
    awaiting();
    when(stored.enabled()).thenReturn(true);
    assertThat(refresh.refresh(entity, () -> { throw new AssertionError("Xero access was requested"); }).checked()).isZero();
    verify(stored, never()).refresh(any(), any());
  }

  @Test void glStatus09_noNewCheckStartsAfterTheTimeLimit() {
    job("1", true);
    var later = job("2", true);
    awaiting("1", "2");
    var now = new java.util.concurrent.atomic.AtomicReference<>(JobRows.NOW);
    when(clock.instant()).thenAnswer(call -> now.get());
    when(repository.unlinkedInvoiceIds(any())).thenAnswer(call -> {
      now.set(JobRows.NOW.plusSeconds(16));
      return Set.of();
    });
    var result = refresh.refresh(entity, () -> access);
    assertThat(result.checked()).isEqualTo(1);
    assertThat(result.remaining()).isEqualTo(1);
    verify(repository, never()).find(entity, "2");
    verify(repository, never()).apply(eq(later.id()), anyInt(), any());
  }
}
