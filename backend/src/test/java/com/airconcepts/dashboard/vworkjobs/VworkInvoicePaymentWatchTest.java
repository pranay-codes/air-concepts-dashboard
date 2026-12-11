package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroSyncCursors;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/** SR-FR-30: jobs already invoiced are not rechecked one by one, but their payment still has to be seen. */
class VworkInvoicePaymentWatchTest {
  final VworkJobRepository repository = mock(VworkJobRepository.class);
  final CompletedJobWorkflow workflow = mock(CompletedJobWorkflow.class);
  final TransactionTemplate tx = mock(TransactionTemplate.class);
  final StoredInvoices stored = mock(StoredInvoices.class);
  final PaymentWatch watch = mock(PaymentWatch.class);
  final VworkInvoiceStatusRefresh refresh = new VworkInvoiceStatusRefresh(repository, workflow, tx,
      Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC), stored, mock(XeroSyncCursors.class));
  final UUID entity = UUID.randomUUID();
  final TenantAccess access = new TenantAccess(entity, UUID.randomUUID(), UUID.randomUUID(), "synthetic");

  @BeforeEach void setUp() {
    when(tx.execute(any())).thenAnswer(call -> ((TransactionCallback<?>) call.getArgument(0)).doInTransaction(null));
    when(repository.awaitingInvoice(eq(entity), anyInt())).thenReturn(List.of());
    refresh.setPaymentWatch(watch);
  }

  @Test void srFr30_anUnpaidRequestInvoiceStillTriggersOneChangedInvoicesRead() {
    when(stored.enabled()).thenReturn(true);
    when(watch.awaiting(entity)).thenReturn(true);
    var result = refresh.refresh(entity, () -> access);
    verify(stored).refresh(entity, access);
    verify(watch).checked(entity);
    verifyNoInteractions(workflow);
    assertThat(result.failed()).isZero();
  }

  @Test void srFr30_withNothingWaitingXeroIsNotAsked() {
    when(stored.enabled()).thenReturn(true);
    refresh.refresh(entity, () -> { throw new AssertionError("Xero must not be asked"); });
    verify(stored, never()).refresh(any(), any());
    verify(watch, never()).checked(any());
  }
}
