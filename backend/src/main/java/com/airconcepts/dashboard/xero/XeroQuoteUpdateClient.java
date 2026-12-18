package com.airconcepts.dashboard.xero;

import com.airconcepts.dashboard.web.ProviderFailure;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.client.RestClient;

/**
 * QV-04: updates the lines and expiry date of an existing Draft quote. Xero does not document whether omitted lines or
 * fields are kept, so every existing header and line field is sent back (docs/spikes/qv-xero-quote-update.md). The write
 * is made once; any failure that is not a confirmed rejection leaves the outcome unknown.
 */
public class XeroQuoteUpdateClient {
  /** Explicit validation errors: Xero did not change the quote. */
  public static final class Rejected extends RuntimeException {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Envelope(@JsonProperty("Quotes") List<Quote> quotes) {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Quote(@JsonProperty("QuoteID") UUID id, @JsonProperty("HasErrors") Boolean hasErrors) {}
  private record Payload(@JsonValue Map<String, Object> value) {
    @Override public String toString() { return "QuoteUpdatePayload[redacted]"; }
  }

  private final RestClient api;
  private final Clock clock;
  private final XeroForecastClient.Pacer pacer;
  private final String salesTaxType;

  public XeroQuoteUpdateClient(RestClient api, Clock clock, XeroForecastClient.Pacer pacer, String salesTaxType) {
    this.api = Objects.requireNonNull(api);
    this.clock = Objects.requireNonNull(clock);
    this.pacer = Objects.requireNonNull(pacer);
    this.salesTaxType = Objects.requireNonNull(salesTaxType);
  }

  /** {@code lines} is the complete new set, in order; kept lines carry their LineItemID and accounting fields. */
  public void update(TenantAccess access, XeroQuoteClient.Document current, LocalDate expiry,
      List<XeroQuoteClient.DocumentLine> lines, UUID operation) {
    XeroScopes.require(access.grantedScopes(), XeroScopes.INVOICES_WRITE);
    var quote = current.quote();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("QuoteID", quote.id());
    put(body, "QuoteNumber", quote.number());
    if (quote.contactId() != null) body.put("Contact", Map.of("ContactID", quote.contactId()));
    put(body, "Date", quote.date() == null ? null : quote.date().toString());
    put(body, "ExpiryDate", expiry == null ? null : expiry.toString());
    body.put("Status", quote.status().name());
    put(body, "Reference", quote.reference());
    put(body, "Title", current.title());
    put(body, "Summary", current.summary());
    put(body, "Terms", current.terms());
    put(body, "BrandingThemeID", quote.brandingThemeId());
    put(body, "CurrencyCode", quote.currency());
    put(body, "CurrencyRate", current.currencyRate());
    put(body, "LineAmountTypes", quote.lineAmountTypes());
    boolean taxed = !"NOTAX".equals(quote.lineAmountTypes());
    body.put("LineItems", lines.stream().map(line -> item(line, taxed)).toList());
    var payload = new Payload(Map.of("Quotes", List.of(body)));

    pacer.await(access.tenantId());
    try {
      var response = XeroReadErrors.call(() -> api.post().uri("/api.xro/2.0/Quotes/{id}", quote.id())
          .header(HttpHeaders.AUTHORIZATION, "Bearer " + access.accessToken())
          .header("xero-tenant-id", access.tenantId().toString())
          .header("Idempotency-Key", operation.toString())
          .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
          .body(payload).retrieve().body(Envelope.class), clock);
      if (response == null || response.quotes() == null || response.quotes().size() != 1) throw XeroReadErrors.malformed();
      var updated = response.quotes().getFirst();
      if (updated != null && Boolean.TRUE.equals(updated.hasErrors())) throw new Rejected();
      if (updated == null || !quote.id().equals(updated.id())) throw XeroReadErrors.malformed();
    } catch (ProviderFailure failure) {
      if (failure.upstreamStatus() == 400) throw new Rejected();
      throw failure;
    }
  }

  private Map<String, Object> item(XeroQuoteClient.DocumentLine line, boolean taxed) {
    Map<String, Object> item = new LinkedHashMap<>();
    put(item, "LineItemID", line.lineItemId());
    item.put("Description", line.description());
    put(item, "Quantity", line.quantity());
    put(item, "UnitAmount", line.unitAmount());
    put(item, "AccountCode", line.accountCode());
    put(item, "ItemCode", line.itemCode());
    put(item, "TaxType", line.taxType() != null || !taxed || line.unitAmount() == null ? line.taxType() : salesTaxType);
    if (line.tracking() != null && !line.tracking().isEmpty()) {
      item.put("Tracking", line.tracking().stream().map(t -> {
        Map<String, Object> entry = new LinkedHashMap<>();
        put(entry, "TrackingCategoryID", t.categoryId());
        put(entry, "TrackingOptionID", t.optionId());
        put(entry, "Name", t.name());
        put(entry, "Option", t.option());
        return entry;
      }).toList());
    }
    return item;
  }

  /** Unknown values are left out, never sent as null or zero. */
  private static void put(Map<String, Object> target, String name, Object value) {
    if (value != null) target.put(name, value);
  }
}
