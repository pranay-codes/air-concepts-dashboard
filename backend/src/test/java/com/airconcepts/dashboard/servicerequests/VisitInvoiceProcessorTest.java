package com.airconcepts.dashboard.servicerequests;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.web.*;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import com.airconcepts.dashboard.xero.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.*;

/** BUG-02: a chargeable visit resolved on site makes one unpriced draft invoice. */
class VisitInvoiceProcessorTest {
  private static final String REFERENCE = "SR-0043-V1a2b3c4d";
  final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID(), contact = UUID.randomUUID(), request = UUID.randomUUID();
  final VisitInvoiceRepository repo = mock(VisitInvoiceRepository.class);
  final InvoiceGateway gateway = mock(InvoiceGateway.class);
  final XeroConnectionService connections = mock(XeroConnectionService.class);
  final XeroContactClient contacts = mock(XeroContactClient.class);
  final GreenLineSettingsRepository settings = mock(GreenLineSettingsRepository.class);
  final ServiceRequestRefresher refresher = mock(ServiceRequestRefresher.class);
  final TransactionTemplate tx = new TransactionTemplate() {
    @Override public <T> T execute(TransactionCallback<T> action) { return action.doInTransaction(new SimpleTransactionStatus()); }
    @Override public void executeWithoutResult(Consumer<org.springframework.transaction.TransactionStatus> action) { action.accept(new SimpleTransactionStatus()); }
  };
  final VisitInvoiceProcessor processor = new VisitInvoiceProcessor(repo, gateway, connections, contacts, settings, refresher, tx,
      Clock.fixed(Instant.parse("2026-12-30T00:00:00Z"), ZoneOffset.UTC));
  final TenantAccess access = new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic", Set.of("accounting.invoices", "accounting.contacts.read"));
  final VisitInvoiceRepository.Operation op = operation(contact, tenant);
  final XeroInvoiceClient.WorkflowInvoice invoice = new XeroInvoiceClient.WorkflowInvoice(UUID.randomUUID(), "INV-1", InvoiceStatus.DRAFT,
      BigDecimal.ZERO, BigDecimal.ZERO, null, false, REFERENCE);

  VisitInvoiceRepository.Operation operation(UUID contact, UUID contactTenant) {
    // 11:30 pm UTC on the 28th is the 29th in Auckland.
    return new VisitInvoiceRepository.Operation(UUID.randomUUID(), entity, request, UUID.randomUUID(), REFERENCE, contact, contactTenant,
        "No cooling", "12 Queen Street", Instant.parse("2026-12-28T23:30:00Z"));
  }
  @BeforeEach void setUp() {
    when(repo.claim()).thenReturn(Optional.of(op), Optional.empty());
    when(repo.created(any(), any(), any())).thenReturn(true);
    when(settings.autoDraftInvoiceEnabled(entity)).thenReturn(true);
    when(gateway.available()).thenReturn(true);
    when(connections.systemAccess(entity)).thenReturn(access);
    when(contacts.detail(access, contact)).thenReturn(new XeroContactClient.Contact(contact, "Acme Ltd", null, null, null, null, null, null));
    when(gateway.find(access, REFERENCE, null)).thenReturn(new InvoiceGateway.Search(List.of(), true));
    when(gateway.create(any(), any(), any())).thenReturn(invoice);
  }

  @Test void bug02_oneUnpricedDraftSaysWhatWasDoneWhereAndWhen() {
    processor.processBackground();
    var draft = ArgumentCaptor.forClass(DraftInvoice.class);
    verify(gateway).create(eq(access), draft.capture(), eq(op.operationId()));
    assertThat(draft.getValue().contactId()).isEqualTo(contact);
    assertThat(draft.getValue().reference()).isEqualTo("SR-0043");
    verify(gateway, never()).find(access, "SR-0043", null);
    assertThat(draft.getValue().lines()).singleElement().satisfies(line -> {
      assertThat(line.description()).isEqualTo("No cooling\nSite: 12 Queen Street\nVisited: 29 December 2026");
      assertThat(line.unitAmount()).isNull();
      assertThat(line.quantity()).isNull();
      assertThat(line.accountCode()).isNull();
      assertThat(line.taxType()).isNull();
    });
    var order = inOrder(repo, gateway, refresher);
    order.verify(gateway).find(access, REFERENCE, null);
    order.verify(gateway).create(any(), any(), any());
    order.verify(repo).receipt(op, tenant, invoice.id());
    order.verify(repo).created(op, tenant, invoice);
    order.verify(refresher).refresh(List.of(request));
  }
  @Test void bug02_aReceiptRecoversTheExactVisitWithoutSearchingBySharedReference() {
    when(repo.claim()).thenReturn(Optional.empty());
    when(repo.unconfirmed()).thenReturn(List.of(op));
    when(repo.receiptId(op, tenant)).thenReturn(Optional.of(invoice.id()));
    when(gateway.read(access, invoice.id())).thenReturn(invoice);
    processor.processBackground();
    verify(repo).created(op, tenant, invoice);
    verify(gateway, never()).find(any(), any(), any());
    verify(gateway, never()).create(any(), any(), any());
  }
  @Test void bug02_anInvoiceAlreadyInXeroIsLinkedNotRepeated() {
    when(gateway.find(any(), any(), any())).thenReturn(new InvoiceGateway.Search(List.of(invoice), true));
    processor.processBackground();
    verify(gateway, never()).create(any(), any(), any());
    verify(repo).created(op, tenant, invoice);
  }
  @Test void bug02_anUnconfirmedWriteIsOnlyEverLookedUp() {
    when(gateway.create(any(), any(), any())).thenThrow(new ProviderFailure("XERO_UNAVAILABLE", "lost", 0, null));
    when(repo.unconfirmed()).thenReturn(List.of(), List.of(op), List.of(op));
    processor.processBackground();
    verify(repo).failed(op, "XERO_OUTCOME_UNKNOWN", true);
    processor.processBackground();
    verify(repo).lookedUp(op, true);
    when(gateway.find(any(), any(), any())).thenReturn(new InvoiceGateway.Search(List.of(invoice), true));
    processor.processBackground();
    verify(repo).created(op, tenant, invoice);
    verify(gateway, times(1)).create(any(), any(), any());
  }
  @Test void bug02_aRejectedOrUnsearchableInvoiceIsLeftForFinance() {
    when(gateway.create(any(), any(), any())).thenThrow(new ProviderFailure("XERO_INVOICE_REJECTED", "no", 400, null));
    processor.processBackground();
    verify(repo).failed(op, "XERO_INVOICE_REJECTED", false);

    when(repo.claim()).thenReturn(Optional.of(op), Optional.empty());
    when(gateway.find(any(), any(), any())).thenReturn(new InvoiceGateway.Search(List.of(), false));
    processor.processBackground();
    verify(repo).failed(op, "INVOICE_LOOKUP_UNAVAILABLE", false);
    verify(gateway, times(1)).create(any(), any(), any());
  }
  @Test void bug02_aRequestTimeoutCannotProveThatNoInvoiceExists() {
    when(gateway.create(any(), any(), any())).thenThrow(new ProviderFailure("XERO_UNAVAILABLE", "timeout", 408, null));
    processor.processBackground();
    verify(repo).failed(op, "XERO_OUTCOME_UNKNOWN", true);
  }

  @Test void bug02_aReservedDailyBudgetWaitsInsteadOfFailing() {
    when(gateway.find(any(), any(), any())).thenThrow(new ApiFailure(HttpStatus.TOO_MANY_REQUESTS, "XERO_DAILY_BUDGET_RESERVED", "wait"));
    processor.processBackground();
    verify(repo).requeue(op);
    verify(repo, never()).failed(any(), any(), anyBoolean());
  }
  @Test void bug02_theEntitySettingAndItsOwnXeroContactAreRequired() {
    when(settings.autoDraftInvoiceEnabled(entity)).thenReturn(false);
    processor.processBackground();
    verify(repo).failed(op, "AUTOMATIC_INVOICES_OFF", false);

    when(settings.autoDraftInvoiceEnabled(entity)).thenReturn(true);
    for (var other : List.of(operation(null, null), operation(contact, UUID.randomUUID()))) {
      when(repo.claim()).thenReturn(Optional.of(other), Optional.empty());
      processor.processBackground();
      verify(repo).failed(other, "XERO_CONTACT_REQUIRED", false);
    }
    verify(gateway, never()).create(any(), any(), any());
  }
}
