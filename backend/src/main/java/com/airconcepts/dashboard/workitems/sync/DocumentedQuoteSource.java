package com.airconcepts.dashboard.workitems.sync;

import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroQuoteClient;
import java.time.Instant;
import java.util.Objects;

/**
 * A full read continues until an empty page, following Xero's general paging guidance. A changed-since read (no status)
 * stops at the first page with fewer than 100 quotes; the daily full read covers anything that rule could miss.
 */
public final class DocumentedQuoteSource implements QuoteSync.Source {
  private final XeroQuoteClient client;
  public DocumentedQuoteSource(XeroQuoteClient client) { this.client = Objects.requireNonNull(client); }
  @Override public QuoteSync.Page page(TenantAccess access, XeroQuoteClient.Status status, int page, Instant modifiedSince) {
    var rows = client.page(access, page, status, modifiedSince);
    return new QuoteSync.Page(rows, rows.isEmpty() || (status == null && rows.size() < 100) ? QuoteSync.Continuation.COMPLETE : QuoteSync.Continuation.MORE);
  }
}
