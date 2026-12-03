package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.workitems.operations.MockInvoiceGateway;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroInvoiceClient;
import com.airconcepts.dashboard.xero.XeroSyncCursors;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GL-XB-03: one changed-invoices read into a local copy, and jobs judged against that copy. */
class StoredInvoicesTest {
  private static final Instant NOW = Instant.parse("2026-12-04T00:00:00Z");
  private final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID();
  private final TenantAccess access = new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic", Set.of("accounting.invoices.read"));
  private final XeroInvoiceClient client = mock(XeroInvoiceClient.class);
  private final StoredInvoiceRepository copy = mock(StoredInvoiceRepository.class);
  private final XeroSyncCursors cursors = mock(XeroSyncCursors.class);
  private final InvoiceGateway gateway = mock(InvoiceGateway.class);
  private final StoredInvoices stored = new StoredInvoices(client, copy, cursors, gateway, Clock.fixed(NOW, ZoneOffset.UTC));

  private XeroInvoiceClient.WorkflowInvoice invoice(UUID id, InvoiceStatus status, Boolean sent, String reference) {
    return new XeroInvoiceClient.WorkflowInvoice(id, "INV-1", status, BigDecimal.TEN, BigDecimal.TEN, null, sent, reference,
        UUID.randomUUID(), LocalDate.of(2026, 12, 2));
  }
  private static XeroInvoiceClient.ChangedInvoices changed(boolean more, XeroInvoiceClient.WorkflowInvoice... invoices) {
    return new XeroInvoiceClient.ChangedInvoices(List.of(invoices), more);
  }

  @Test void glXb03_theFirstLoadReadsTheLastYearAndAQuietRefreshIsOneCall() {
    when(client.salesInvoices(access, NOW.minus(Duration.ofDays(365)), 1)).thenReturn(changed(false));
    stored.refresh(entity, access);
    verify(client).salesInvoices(access, NOW.minus(Duration.ofDays(365)), 1);
    verifyNoMoreInteractions(client);
    verify(cursors).synced(entity, XeroSyncCursors.Kind.INVOICES, tenant, NOW, null);
  }

  @Test void glXb03_laterRefreshesReadFromTheCursorWithAnOverlapAndFollowPages() {
    var last = NOW.minus(Duration.ofMinutes(30));
    var since = last.minus(Duration.ofMinutes(5));
    var first = invoice(UUID.randomUUID(), InvoiceStatus.DRAFT, false, "J-1");
    var second = invoice(UUID.randomUUID(), InvoiceStatus.DRAFT, false, "J-2");
    when(cursors.find(entity, XeroSyncCursors.Kind.INVOICES)).thenReturn(Optional.of(new XeroSyncCursors.Cursor(tenant, last, null)));
    when(client.salesInvoices(access, since, 1)).thenReturn(changed(true, first));
    when(client.salesInvoices(access, since, 2)).thenReturn(changed(false, second));
    stored.refresh(entity, access);
    verify(copy).upsert(entity, tenant, List.of(first));
    verify(copy).upsert(entity, tenant, List.of(second));
    verify(client, never()).salesInvoicesById(any(), any());
  }

  @Test void glXb03_linkedInvoicesNotAmongTheChangesAreReadTogetherAndMissingOnesLeaveTheCopy() {
    UUID seen = UUID.randomUUID(), unsent = UUID.randomUUID(), gone = UUID.randomUUID();
    var found = invoice(unsent, InvoiceStatus.AUTHORISED, true, "J-2");
    when(client.salesInvoices(eq(access), any(), eq(1))).thenReturn(changed(false, invoice(seen, InvoiceStatus.DRAFT, false, "J-1")));
    when(copy.linkedToRead(entity, tenant)).thenReturn(List.of(seen, unsent, gone));
    when(client.salesInvoicesById(access, List.of(unsent, gone))).thenReturn(List.of(found));
    stored.refresh(entity, access);
    verify(client).salesInvoicesById(access, List.of(unsent, gone));
    verify(copy).upsert(entity, tenant, List.of(found));
    verify(copy).remove(entity, tenant, gone);
    verify(copy, never()).remove(entity, tenant, unsent);
  }

  @Test void glXb03_aPartialReadDoesNotAdvanceTheCursor() {
    when(client.salesInvoices(eq(access), any(), eq(1))).thenReturn(changed(true));
    when(client.salesInvoices(eq(access), any(), eq(2))).thenThrow(new ProviderFailure("XERO_RATE_LIMITED", "limited", 429, null));
    assertThatThrownBy(() -> stored.refresh(entity, access)).isInstanceOf(ProviderFailure.class);
    verify(cursors, never()).synced(any(), any(), any(), any(), any());
  }

  @Test void glXb03_aDifferentXeroOrganisationStartsAgain() {
    var last = NOW.minus(Duration.ofMinutes(30));
    when(cursors.find(entity, XeroSyncCursors.Kind.INVOICES)).thenReturn(Optional.of(new XeroSyncCursors.Cursor(UUID.randomUUID(), last, null)));
    when(client.salesInvoices(eq(access), any(), eq(1))).thenReturn(changed(false));
    stored.refresh(entity, access);
    verify(client).salesInvoices(access, NOW.minus(Duration.ofDays(365)), 1);
  }

  @Test void glXb03_accessForAnotherEntityIsRefusedBeforeAnyRead() {
    assertThatThrownBy(() -> stored.refresh(UUID.randomUUID(), access)).isInstanceOf(IllegalArgumentException.class);
    verifyNoInteractions(client, copy, cursors);
  }

  @Test void glXb03_aCopiedInvoiceIsUsedWithoutAXeroCall() {
    var id = UUID.randomUUID();
    var row = invoice(id, InvoiceStatus.AUTHORISED, true, "J-1");
    when(copy.find(entity, tenant, id)).thenReturn(Optional.of(row));
    assertThat(stored.reads(entity).read(access, id)).isEqualTo(row);
    verifyNoInteractions(gateway);
  }

  @Test void glXb03_aSingleLiveReadHappensWhenTheCopyCannotAnswer() {
    UUID missing = UUID.randomUUID(), unknownSent = UUID.randomUUID();
    when(copy.find(entity, tenant, unknownSent)).thenReturn(Optional.of(invoice(unknownSent, InvoiceStatus.AUTHORISED, null, "J-1")));
    stored.reads(entity).read(access, missing);
    stored.reads(entity).read(access, unknownSent);
    verify(gateway).read(access, missing);
    verify(gateway).read(access, unknownSent);
  }

  @Test void glXb03_copyMatchingUsesTheSameWholeWordRuleAsTheLiveSearch() {
    var exact = invoice(UUID.randomUUID(), InvoiceStatus.DRAFT, false, "Job J-12 install");
    var longer = invoice(UUID.randomUUID(), InvoiceStatus.DRAFT, false, "J-123");
    when(copy.search(entity, tenant, List.of("J-12", "QU-0023"))).thenReturn(List.of(exact, longer));
    var search = stored.reads(entity).find(access, "J-12", "QU-0023");
    assertThat(search.matches()).containsExactly(exact);
    assertThat(search.complete()).isTrue();
    verifyNoInteractions(gateway);
  }

  @Test void glXb03_theSyntheticGatewayKeepsDirectReads() {
    assertThat(stored.enabled()).isTrue();
    assertThat(new StoredInvoices(client, copy, cursors, mock(MockInvoiceGateway.class), Clock.fixed(NOW, ZoneOffset.UTC)).enabled()).isFalse();
  }
}
