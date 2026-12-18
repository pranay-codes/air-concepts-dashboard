package com.airconcepts.dashboard.xero;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import org.springframework.web.client.RestClient;

/** Tenant-scoped synthetic updates for local and test profiles. */
public final class MockXeroQuoteUpdateClient extends XeroQuoteUpdateClient {
  private final MockXeroQuoteClient quotes;
  private final Clock clock;

  public MockXeroQuoteUpdateClient(RestClient api, Clock clock, XeroForecastClient.Pacer pacer, MockXeroQuoteClient quotes) {
    super(api, clock, pacer, XeroDraftQuoteClient.DEFAULT_SALES_TAX_TYPE);
    this.quotes = quotes;
    this.clock = clock;
  }

  @Override public void update(TenantAccess access, XeroQuoteClient.Document current, LocalDate expiry,
      List<XeroQuoteClient.DocumentLine> lines, UUID operation) {
    XeroScopes.require(access.grantedScopes(), XeroScopes.INVOICES_WRITE);
    var saved = lines.stream().map(line -> {
      BigDecimal amount = line.quantity() == null || line.unitAmount() == null ? null
          : line.quantity().multiply(line.unitAmount()).setScale(2, RoundingMode.HALF_UP);
      return new XeroQuoteClient.DocumentLine(line.lineItemId() == null ? UUID.randomUUID() : line.lineItemId(),
          line.description(), line.quantity(), line.unitAmount(), amount, line.taxType(), line.accountCode(),
          line.itemCode(), line.discountRate(), line.discountAmount(), line.tracking());
    }).toList();
    BigDecimal subTotal = saved.stream().map(l -> l.lineAmount() == null ? BigDecimal.ZERO : l.lineAmount())
        .reduce(BigDecimal.ZERO, BigDecimal::add);
    var q = current.quote();
    var header = new XeroQuoteClient.Quote(q.id(), q.number(), q.reference(), q.status(), q.contactId(), q.contactName(),
        q.date(), expiry, clock.instant(), subTotal, q.currency(), q.lineAmountTypes(), q.lines(), q.brandingThemeId());
    quotes.seed(access.tenantId(), new XeroQuoteClient.Document(header, subTotal, BigDecimal.ZERO, current.currencyRate(),
        current.title(), current.summary(), current.terms(), saved));
  }
}
