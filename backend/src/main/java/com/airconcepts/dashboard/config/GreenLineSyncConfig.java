package com.airconcepts.dashboard.config;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.workitems.sync.*;
import com.airconcepts.dashboard.xero.*;
import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.workitems.operations.MockQuoteAcceptGateway;
import com.airconcepts.dashboard.workitems.operations.QuoteAcceptGateway;
import com.airconcepts.dashboard.workitems.operations.MockInvoiceGateway;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Sync wiring; scheduled execution is separately opt-in. */
@Configuration
public class GreenLineSyncConfig {
  /** Real Xero writes are available in deployed profiles; local/test profiles use a synthetic tenant-scoped gateway. */
  @Bean InvoiceGateway invoiceGateway(Environment environment, XeroInvoiceClient invoices, XeroInvoiceWriteClient writer) {
    if (environment.acceptsProfiles(Profiles.of("local", "test"))) return new MockInvoiceGateway();
    return new com.airconcepts.dashboard.vworkjobs.XeroInvoiceGateway(invoices, writer);
  }
  /** Quote acceptance is off unless a mock mode is chosen for local or test profiles; live Xero writes stay disabled. */
  @Bean QuoteAcceptGateway quoteAcceptGateway(@Value("${dashboard.xero.quote-accept-mode:disabled}") String mode, Environment environment) {
    if ("mock".equals(mode) && environment.acceptsProfiles(Profiles.of("local","test"))) return new MockQuoteAcceptGateway();
    if (!"disabled".equals(mode)) throw new IllegalArgumentException("Unsupported quote accept mode");
    return new QuoteAcceptGateway() {
      public boolean available() { return false; }
      public com.airconcepts.dashboard.xero.XeroQuoteWriteClient.Receipt accept(TenantAccess access, java.util.UUID quoteId, java.util.UUID operation) {
        throw new IllegalStateException("Quote accept provider disabled");
      }
    };
  }
  @Bean QuoteSync greenLineQuoteSync(QuoteMirrorService mirror, XeroQuoteClient quotes, XeroInvoiceClient invoices, InvoiceGateway gateway) {
    if (gateway instanceof MockInvoiceGateway mock && quotes instanceof MockXeroQuoteClient) {
      QuoteSync.Source source=(access,status,page,modified) -> {
        var rows=quotes.page(access,page,status,modified);
        return new QuoteSync.Page(rows,rows.size()==100?QuoteSync.Continuation.MORE:QuoteSync.Continuation.COMPLETE);
      };
      QuoteSync.InvoiceLookup lookup=(access,quote) -> mock.find(access,quote.reference(),quote.number()).matches().isEmpty()
          ? QuoteMirrorService.InvoiceMatch.NOT_FOUND : QuoteMirrorService.InvoiceMatch.FOUND;
      return new QuoteSync(mirror,source,lookup);
    }
    return new QuoteSync(mirror, new DocumentedQuoteSource(quotes), new InvoiceReferenceLookup(invoices));
  }

  @Bean GreenLineSyncService greenLineSyncService(GreenLineSyncRunRepository repository, QuoteSync quotes,
      XeroConnectionService connections, EntityService entities, Clock clock, VworkSync vwork, VworkConnectionService vworkConnections,
      InvoiceStatusRefresh invoiceStatuses, XeroSyncCursors cursors,
      com.airconcepts.dashboard.security.ModulePermissionService permissions) {
    return new GreenLineSyncService(permissions, repository, quotes, connections, entities, clock, vwork, vworkConnections, invoiceStatuses, cursors);
  }
}
