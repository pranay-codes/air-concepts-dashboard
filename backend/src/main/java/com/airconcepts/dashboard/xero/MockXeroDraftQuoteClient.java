package com.airconcepts.dashboard.xero;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.web.client.RestClient;

/** Tenant-scoped synthetic writes for local and test profiles. */
public final class MockXeroDraftQuoteClient extends XeroDraftQuoteClient {
  private final MockXeroQuoteClient quotes;
  private final Clock clock;
  public MockXeroDraftQuoteClient(RestClient api, Clock clock, XeroForecastClient.Pacer pacer, MockXeroQuoteClient quotes) {
    super(api,clock,pacer); this.quotes=quotes; this.clock=clock;
  }
  @Override public UUID create(TenantAccess access, UUID contact, String reference, UUID operation, LocalDate expiry, List<Line> lines) {
    XeroScopes.require(access.grantedScopes(),XeroScopes.INVOICES_WRITE);
    quotes.seed(access.tenantId(),new XeroQuoteClient.Quote(operation,"QU-"+operation.toString().substring(0,8),reference,
        XeroQuoteClient.Status.DRAFT,contact,"Synthetic customer",com.airconcepts.dashboard.time.BusinessTime.today(clock),expiry,clock.instant(),
        lines.stream().map(line -> line.quantity().multiply(line.unitAmount())).reduce(BigDecimal.ZERO,BigDecimal::add),
        "NZD",null,List.of()));
    return operation;
  }
}
