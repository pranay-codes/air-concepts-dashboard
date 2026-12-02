package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.workitems.sync.ManualInvoiceLookup;
import com.airconcepts.dashboard.xero.*;
import java.util.*;

/**
 * Live Xero boundary for the vWork Jobs invoicing workflow. Reads use the budgeted client; the only write is the documented
 * draft sales invoice PUT, which callers reserve and reconcile first. An empty search is trusted only when it is complete.
 */
public final class XeroInvoiceGateway implements InvoiceGateway {
  private final XeroInvoiceClient invoices;
  private final XeroInvoiceWriteClient writer;
  private final ManualInvoiceLookup lookup;
  public XeroInvoiceGateway(XeroInvoiceClient invoices, XeroInvoiceWriteClient writer) {
    this.invoices = Objects.requireNonNull(invoices); this.writer = Objects.requireNonNull(writer);
    this.lookup = new ManualInvoiceLookup(invoices, true);
  }
  @Override public boolean available() { return true; }

  @Override public Search find(TenantAccess access, String jobId, String quoteNumber) {
    Set<UUID> ids;
    try { ids = lookup.find(access, jobId, quoteNumber); }
    catch (ApiFailure incomplete) {
      if ("INVOICE_LOOKUP_INCOMPLETE".equals(incomplete.code())) return new Search(List.of(), false);
      throw incomplete;
    }
    var matches = new ArrayList<XeroInvoiceClient.WorkflowInvoice>();
    for (UUID id : ids) {
      var invoice = invoices.workflowInvoice(access, id, true);
      if (invoice.status() == com.airconcepts.dashboard.invoices.InvoiceStatus.VOIDED
          || invoice.status() == com.airconcepts.dashboard.invoices.InvoiceStatus.DELETED) continue;
      if (hasToken(invoice.reference(), jobId) || hasToken(invoice.reference(), quoteNumber)) matches.add(invoice);
    }
    return new Search(matches, true);
  }

  @Override public XeroInvoiceClient.WorkflowInvoice read(TenantAccess access, UUID invoiceId) {
    return invoices.workflowInvoice(access, invoiceId, true);
  }

  /** The invoice may exist even when this read fails, so the caller still treats a failed read as a confirmed create. */
  @Override public XeroInvoiceClient.WorkflowInvoice create(TenantAccess access, DraftInvoice draft, UUID operation) {
    var receipt = writer.create(access, draft, operation);
    try { return invoices.workflowInvoice(access, receipt.id(), true); }
    catch (RuntimeException unreadable) {
      return new XeroInvoiceClient.WorkflowInvoice(receipt.id(), null, com.airconcepts.dashboard.invoices.InvoiceStatus.DRAFT,
          draft.quoteTotal(), draft.quoteTotal(), null, false, draft.reference(), draft.contactId());
    }
  }

  /** The term must stand alone in the reference, so Q-1 does not match Q-10. */
  static boolean hasToken(String reference, String term) {
    if (reference == null || term == null || term.isBlank()) return false;
    String text = reference.toLowerCase(Locale.ROOT), needle = term.strip().toLowerCase(Locale.ROOT);
    for (int from = text.indexOf(needle); from >= 0; from = text.indexOf(needle, from + 1)) {
      boolean before = from == 0 || !Character.isLetterOrDigit(text.charAt(from - 1));
      int end = from + needle.length();
      boolean after = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
      if (before && after) return true;
    }
    return false;
  }
}
