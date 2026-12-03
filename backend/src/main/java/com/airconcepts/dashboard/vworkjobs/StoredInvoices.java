package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.workitems.operations.MockInvoiceGateway;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroInvoiceClient;
import com.airconcepts.dashboard.xero.XeroSyncCursors;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * GL-XB-03: a refresh asks Xero once for the sales invoices changed since the last one, keeps a local copy, and lets the
 * completed-job workflow judge jobs against that copy instead of searching Xero job by job. The search made before
 * creating an invoice does not use this copy.
 */
@Service
public class StoredInvoices {
  static final Duration OVERLAP = Duration.ofMinutes(5);
  static final Duration FIRST_LOAD = Duration.ofDays(365);
  private static final int MAX_PAGES = 200;
  private final XeroInvoiceClient client;
  private final StoredInvoiceRepository copy;
  private final XeroSyncCursors cursors;
  private final InvoiceGateway gateway;
  private final Clock clock;
  public StoredInvoices(XeroInvoiceClient client, StoredInvoiceRepository copy, XeroSyncCursors cursors,
      InvoiceGateway gateway, Clock clock) {
    this.client = client; this.copy = copy; this.cursors = cursors; this.gateway = gateway; this.clock = clock;
  }

  /** The synthetic local/test gateway has no provider copy; those profiles keep the direct reads. */
  public boolean enabled() { return !(gateway instanceof MockInvoiceGateway); }

  /** Not transactional. Upserts are repeatable; the cursor moves only once everything has been read. */
  public void refresh(UUID entity, TenantAccess access) {
    if (!entity.equals(access.entityId())) throw new IllegalArgumentException("Xero access belongs to another entity");
    UUID tenant = access.tenantId();
    Instant started = clock.instant();
    Instant since = cursors.find(entity, XeroSyncCursors.Kind.INVOICES)
        .filter(c -> tenant.equals(c.tenantId()) && c.syncedTo() != null)
        .map(c -> c.syncedTo().minus(OVERLAP)).orElseGet(() -> started.minus(FIRST_LOAD));
    var seen = new HashSet<UUID>();
    for (int page = 1; ; page++) {
      if (page > MAX_PAGES) throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_REFRESH_PAGE_LIMIT", "The invoice refresh exceeded its page limit.");
      var result = client.salesInvoices(access, since, page);
      copy.upsert(entity, tenant, result.invoices());
      result.invoices().forEach(invoice -> seen.add(invoice.id()));
      if (!result.more()) break;
    }
    // Xero does not document that sending an invoice changes its modified time, so those awaiting it are read by ID.
    List<UUID> linked = copy.linkedToRead(entity, tenant).stream().filter(id -> !seen.contains(id)).toList();
    if (!linked.isEmpty()) {
      var found = client.salesInvoicesById(access, linked);
      copy.upsert(entity, tenant, found);
      var returned = found.stream().map(XeroInvoiceClient.WorkflowInvoice::id).collect(Collectors.toSet());
      linked.stream().filter(id -> !returned.contains(id)).forEach(id -> copy.remove(entity, tenant, id));
    }
    cursors.synced(entity, XeroSyncCursors.Kind.INVOICES, tenant, started, null);
  }

  /** Reads from the copy, with the same matching rules as the live gateway. Call only after a successful refresh. */
  CompletedJobWorkflow.InvoiceReads reads(UUID entity) {
    return new CompletedJobWorkflow.InvoiceReads() {
      @Override public XeroInvoiceClient.WorkflowInvoice read(TenantAccess access, UUID id) {
        // One live read when the copy cannot answer: no row, or an approved invoice with no sent flag.
        return copy.find(entity, access.tenantId(), id)
            .filter(i -> i.status() != InvoiceStatus.AUTHORISED || i.sentToContact() != null)
            .orElseGet(() -> gateway.read(access, id));
      }
      @Override public InvoiceGateway.Search find(TenantAccess access, String jobKey, String quoteNumber) {
        var terms = Stream.of(jobKey, quoteNumber).filter(Objects::nonNull).map(String::strip).filter(t -> !t.isEmpty()).distinct().toList();
        return new InvoiceGateway.Search(copy.search(entity, access.tenantId(), terms).stream()
            .filter(i -> XeroInvoiceGateway.hasToken(i.reference(), jobKey) || XeroInvoiceGateway.hasToken(i.reference(), quoteNumber))
            .toList(), true);
      }
    };
  }
}
