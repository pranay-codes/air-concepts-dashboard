package com.airconcepts.dashboard.servicerequests;

import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import com.airconcepts.dashboard.xero.*;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * BUG-02: creates one unpriced draft invoice for a chargeable visit that was resolved on site. Like {@link DraftQuoteProcessor}
 * it writes to Xero at most once per visit. An unconfirmed write is only ever looked up; any other failure is left for finance.
 */
@Service
public class VisitInvoiceProcessor {
  private static final Logger log = LoggerFactory.getLogger(VisitInvoiceProcessor.class);
  private final VisitInvoiceRepository operations;
  private final InvoiceGateway gateway;
  private final XeroConnectionService connections;
  private final XeroContactClient contacts;
  private final GreenLineSettingsRepository settings;
  private final ServiceRequestRefresher refresher;
  private final TransactionTemplate tx;
  private final Clock clock;
  public VisitInvoiceProcessor(VisitInvoiceRepository operations, InvoiceGateway gateway, XeroConnectionService connections,
      XeroContactClient contacts, GreenLineSettingsRepository settings, ServiceRequestRefresher refresher, TransactionTemplate tx, Clock clock) {
    this.operations = operations; this.gateway = gateway; this.connections = connections; this.contacts = contacts;
    this.settings = settings; this.refresher = refresher; this.tx = tx; this.clock = clock;
  }

  @Scheduled(fixedDelay = 15000, initialDelay = 25000)
  public void process() { XeroCallBudget.inBackground(this::processBackground); }

  void processBackground() {
    tx.executeWithoutResult(s -> operations.stalePending());
    for (int i = 0; i < 10; i++) {
      var op = tx.execute(s -> operations.claim());
      if (op == null || op.isEmpty()) break;
      create(op.get());
    }
    for (var op : operations.unconfirmed()) reconcile(op);
  }

  private void create(VisitInvoiceRepository.Operation op) {
    TenantAccess access;
    DraftInvoice draft;
    InvoiceGateway.Search search;
    try {
      if (!settings.autoDraftInvoiceEnabled(op.entityId())) { fail(op, "AUTOMATIC_INVOICES_OFF", false); return; }
      if (!gateway.available()) { fail(op, "INVOICE_CREATE_UNAVAILABLE", false); return; }
      if (op.contactId() == null) { fail(op, "XERO_CONTACT_REQUIRED", false); return; }
      access = connections.systemAccess(op.entityId());
      // A contact belongs to one Xero organisation; never use it in another.
      if (!access.tenantId().equals(op.contactTenantId())) { fail(op, "XERO_CONTACT_REQUIRED", false); return; }
      XeroScopes.require(access.grantedScopes(), XeroScopes.INVOICES_WRITE);
      XeroScopes.require(access.grantedScopes(), XeroScopes.CONTACTS_READ);
      var contact = contacts.detail(access, op.contactId());
      draft = DraftInvoice.unpriced(op.contactId(), contact.name(), op.businessReference(), BusinessTime.today(clock),
          DraftInvoice.workDescription(op.issue(), op.siteAddress(), "Visited", BusinessTime.dateOf(op.visitedAt())));
      search = gateway.find(access, op.reference(), null);
    } catch (RuntimeException failure) {
      if (budget(failure)) tx.executeWithoutResult(s -> operations.requeue(op));
      else fail(op, "XERO_UNAVAILABLE", false);
      return;
    }
    if (search == null || !search.complete() || search.matches().size() > 1) { fail(op, "INVOICE_LOOKUP_UNAVAILABLE", false); return; }
    if (search.matches().size() == 1) { confirm(op, access.tenantId(), search.matches().getFirst()); return; }
    XeroInvoiceClient.WorkflowInvoice invoice;
    try {
      tx.executeWithoutResult(s -> operations.sending(op, access.tenantId()));
      invoice = gateway.create(access, draft, op.operationId());
    } catch (RuntimeException failure) {
      if (budget(failure)) tx.executeWithoutResult(s -> operations.requeue(op));
      else if (failure instanceof XeroInvoiceValidationFailure) fail(op, "XERO_INVOICE_REJECTED", false);
      else if (failure instanceof ProviderFailure provider && provider.upstreamStatus() >= 400 && provider.upstreamStatus() < 500
          && provider.upstreamStatus() != 408 && provider.upstreamStatus() != 409)
        fail(op, "XERO_INVOICE_REJECTED", false);
      else fail(op, "XERO_OUTCOME_UNKNOWN", true);
      return;
    }
    confirm(op, access.tenantId(), invoice);
  }

  private void reconcile(VisitInvoiceRepository.Operation op) {
    try {
      var access = connections.systemAccess(op.entityId());
      if (access.tenantId().equals(op.contactTenantId())) {
        var receipt = operations.receiptId(op, access.tenantId());
        if (receipt.isPresent()) {
          var invoice = gateway.read(access, receipt.get());
          if (invoice != null && receipt.get().equals(invoice.id())) {
            confirm(op, access.tenantId(), invoice);
            return;
          }
          tx.executeWithoutResult(s -> operations.lookedUp(op, true));
          return;
        }
        // Only pre-change drafts can be identified by their unique legacy reference.
        var search = gateway.find(access, op.reference(), null);
        if (search != null && search.complete() && search.matches().size() == 1) {
          confirm(op, access.tenantId(), search.matches().getFirst());
          return;
        }
      }
      tx.executeWithoutResult(s -> operations.lookedUp(op, true));
    } catch (RuntimeException failure) {
      tx.executeWithoutResult(s -> operations.lookedUp(op, !budget(failure)));
    }
  }

  private void confirm(VisitInvoiceRepository.Operation op, UUID tenant, XeroInvoiceClient.WorkflowInvoice invoice) {
    try {
      tx.executeWithoutResult(s -> operations.receipt(op, tenant, invoice.id()));
    } catch (RuntimeException failure) {
      log.warn("Could not checkpoint visit invoice for operation {}", op.operationId());
    }
    try {
      tx.executeWithoutResult(s -> { if (operations.created(op, tenant, invoice)) refresh(op); });
    } catch (RuntimeException failure) {
      // Reconcile by receipt ID after the pending operation expires.
      log.error("Confirmed Xero invoice {} could not be recorded for operation {}", invoice.id(), op.operationId());
    }
  }
  private void fail(VisitInvoiceRepository.Operation op, String code, boolean unknown) {
    tx.executeWithoutResult(s -> { operations.failed(op, code, unknown); refresh(op); });
  }
  private void refresh(VisitInvoiceRepository.Operation op) { if (op.requestId() != null) refresher.refresh(List.of(op.requestId())); }
  private static boolean budget(RuntimeException failure) {
    return failure instanceof ApiFailure api && "XERO_DAILY_BUDGET_RESERVED".equals(api.code());
  }
}
