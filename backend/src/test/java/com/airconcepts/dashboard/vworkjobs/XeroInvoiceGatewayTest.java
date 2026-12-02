package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.invoices.InvoiceType;
import com.airconcepts.dashboard.invoices.InvoiceViews;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.xero.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GL-VJ-05: the live Xero boundary trusts an empty search only when it is complete, and matches whole references only. */
class XeroInvoiceGatewayTest {
  private final XeroInvoiceClient invoices = mock(XeroInvoiceClient.class);
  private final XeroInvoiceWriteClient writer = mock(XeroInvoiceWriteClient.class);
  private final XeroInvoiceGateway gateway = new XeroInvoiceGateway(invoices, writer);
  private final TenantAccess access = new TenantAccess(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "t", Set.of("accounting.invoices.read"));

  private static InvoiceViews.Summary summary(UUID id, String reference, InvoiceStatus status) {
    return new InvoiceViews.Summary(id, InvoiceType.ACCREC, "INV-1", reference, "Customer", LocalDate.of(2026, 12, 1), null, BigDecimal.TEN,
        BigDecimal.TEN, "NZD", status, false, null);
  }
  private InvoiceViews.Page page(InvoiceViews.Summary... items) { return new InvoiceViews.Page(List.of(items), 1, 100, 1, items.length); }
  private XeroInvoiceClient.WorkflowInvoice workflow(UUID id, String reference, InvoiceStatus status) {
    return new XeroInvoiceClient.WorkflowInvoice(id, "INV-1", status, BigDecimal.TEN, BigDecimal.TEN, null, false, reference, UUID.randomUUID());
  }

  @Test void glvj05_aWholeReferenceMatchIsReadAndReturned() {
    var id = UUID.randomUUID();
    when(invoices.searchReference(access, "J-55", 1, true)).thenReturn(page(summary(id, "J-55 / Q-1", InvoiceStatus.DRAFT)));
    when(invoices.workflowInvoice(access, id, true)).thenReturn(workflow(id, "J-55 / Q-1", InvoiceStatus.DRAFT));
    var result = gateway.find(access, "J-55", null);
    assertThat(result.complete()).isTrue();
    assertThat(result.matches()).extracting(XeroInvoiceClient.WorkflowInvoice::id).containsExactly(id);
  }

  @Test void glvj05_aReferenceThatOnlyContainsTheTermAsPartOfAnotherCodeDoesNotMatch() {
    var id = UUID.randomUUID();
    when(invoices.searchReference(access, "J-5", 1, true)).thenReturn(page(summary(id, "J-55 / Q-1", InvoiceStatus.DRAFT)));
    when(invoices.workflowInvoice(access, id, true)).thenReturn(workflow(id, "J-55 / Q-1", InvoiceStatus.DRAFT));
    assertThat(gateway.find(access, "J-5", null).matches()).isEmpty();
  }

  @Test void glvj05_theQuoteNumberAlsoMatchesAndVoidedOrDeletedInvoicesNeverDo() {
    var live = UUID.randomUUID(); var voided = UUID.randomUUID();
    when(invoices.searchReference(access, "Q-1", 1, true)).thenReturn(page(summary(live, "Ref Q-1", InvoiceStatus.AUTHORISED),
        summary(voided, "Ref Q-1", InvoiceStatus.VOIDED)));
    when(invoices.workflowInvoice(access, live, true)).thenReturn(workflow(live, "Ref Q-1", InvoiceStatus.AUTHORISED));
    var result = gateway.find(access, null, "Q-1");
    assertThat(result.matches()).extracting(XeroInvoiceClient.WorkflowInvoice::id).containsExactly(live);
    verify(invoices, never()).workflowInvoice(access, voided, true);
  }

  @Test void glvj05_anIncompleteSearchIsReportedAsIncompleteNeverAsEmpty() {
    when(invoices.searchReference(eq(access), anyString(), anyInt(), eq(true))).thenReturn(null);
    var result = gateway.find(access, "J-55", null);
    assertThat(result.complete()).isFalse();
    assertThat(result.matches()).isEmpty();
  }

  @Test void glvj05_aProviderFailureDuringTheSearchPropagatesSoNothingIsCreated() {
    when(invoices.searchReference(eq(access), anyString(), anyInt(), eq(true))).thenThrow(new ProviderFailure("XERO_RATE_LIMITED", "slow", 429, 60));
    assertThatThrownBy(() -> gateway.find(access, "J-55", null)).isInstanceOf(ProviderFailure.class);
  }

  @Test void glvj05_creationReturnsTheDraftXeroReportsBack() {
    var id = UUID.randomUUID();
    var draft = DraftInvoice.fromBilling(UUID.randomUUID(), "Acme", "J-55", LocalDate.of(2026, 12, 2), "NZD", "Exclusive",
        List.of(new DraftInvoice.Line("Callout", BigDecimal.ONE, BigDecimal.TEN, null, "200", "OUTPUT2", null, List.of())));
    var operation = UUID.randomUUID();
    when(writer.create(access, draft, operation)).thenReturn(new XeroInvoiceWriteClient.Receipt(id));
    when(invoices.workflowInvoice(access, id, true)).thenReturn(workflow(id, "J-55", InvoiceStatus.DRAFT));
    assertThat(gateway.create(access, draft, operation).id()).isEqualTo(id);
  }

  @Test void glvj05_anInvoiceCreatedButUnreadableIsStillReturnedSoItIsNeverCreatedAgain() {
    var id = UUID.randomUUID();
    var draft = DraftInvoice.fromBilling(UUID.randomUUID(), "Acme", "J-55", LocalDate.of(2026, 12, 2), "NZD", "Exclusive",
        List.of(new DraftInvoice.Line("Callout", BigDecimal.ONE, BigDecimal.TEN, null, "200", "OUTPUT2", null, List.of())));
    var operation = UUID.randomUUID();
    when(writer.create(access, draft, operation)).thenReturn(new XeroInvoiceWriteClient.Receipt(id));
    when(invoices.workflowInvoice(access, id, true)).thenThrow(new ProviderFailure("XERO_UNAVAILABLE", "x", 503, null));
    var result = gateway.create(access, draft, operation);
    assertThat(result.id()).isEqualTo(id);
    assertThat(result.status()).isEqualTo(InvoiceStatus.DRAFT);
    assertThat(result.reference()).isEqualTo("J-55");
  }

  @Test void glvj05_aFailedWriteIsNeverSwallowed() {
    var draft = DraftInvoice.fromBilling(UUID.randomUUID(), "Acme", "J-55", LocalDate.of(2026, 12, 2), "NZD", "Exclusive",
        List.of(new DraftInvoice.Line("Callout", BigDecimal.ONE, BigDecimal.TEN, null, "200", "OUTPUT2", null, List.of())));
    when(writer.create(any(), any(), any())).thenThrow(new ProviderFailure("XERO_UNAVAILABLE", "x", 0, null));
    assertThatThrownBy(() -> gateway.create(access, draft, UUID.randomUUID())).isInstanceOf(ProviderFailure.class);
  }

  @Test void glvj05_readAndAvailabilityDelegateToXero() {
    var id = UUID.randomUUID();
    when(invoices.workflowInvoice(access, id, true)).thenReturn(workflow(id, "J-55", InvoiceStatus.PAID));
    assertThat(gateway.read(access, id).status()).isEqualTo(InvoiceStatus.PAID);
    assertThat(gateway.available()).isTrue();
  }

  @Test void glvj05_tokenMatchingNeedsTheTermToStandAlone() {
    assertThat(XeroInvoiceGateway.hasToken("J-55 / Q-1", "J-55")).isTrue();
    assertThat(XeroInvoiceGateway.hasToken("(J-55)", "J-55")).isTrue();
    assertThat(XeroInvoiceGateway.hasToken("J-55", "j-55")).isTrue();
    assertThat(XeroInvoiceGateway.hasToken("AJ-55", "J-55")).isFalse();
    assertThat(XeroInvoiceGateway.hasToken("J-555", "J-55")).isFalse();
    assertThat(XeroInvoiceGateway.hasToken("XJ55", "J55")).isFalse();
    assertThat(XeroInvoiceGateway.hasToken(null, "J-55")).isFalse();
    assertThat(XeroInvoiceGateway.hasToken("J-55", " ")).isFalse();
  }
}
