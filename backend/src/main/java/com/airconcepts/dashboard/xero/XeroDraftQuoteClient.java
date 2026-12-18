package com.airconcepts.dashboard.xero;

import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.client.RestClient;

/** A single draft write. The caller must reserve the operation before invoking this client. */
public class XeroDraftQuoteClient {
  /** Explicit validation errors with no created quote ID are a confirmed rejection. */
  public static final class Rejected extends RuntimeException {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Envelope(@JsonProperty("Quotes") List<Quote> quotes) {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Quote(@JsonProperty("QuoteID") UUID id, @JsonProperty("Status") String status,
      @JsonProperty("HasErrors") Boolean hasErrors) {}
  private record Payload(@JsonValue Map<String,Object> value) {
    @Override public String toString() { return "DraftQuotePayload[redacted]"; }
  }
  /** A line. The unit amount excludes GST. Quantity and amount are null when not yet known (QP-04). */
  public record Line(String description, BigDecimal quantity, BigDecimal unitAmount) {
    @Override public String toString() { return "DraftQuoteLine[redacted]"; }
  }
  /** NZ "GST on Income". Configurable because it is not yet confirmed against the client's organisation. */
  public static final String DEFAULT_SALES_TAX_TYPE = "OUTPUT2";
  /** Xero's quote Title limit; the title and the single line carry the same label. */
  static final int TITLE_MAX = 100;
  static final String LABEL = "Service request ";
  private final RestClient api;
  private final Clock clock;
  private final XeroForecastClient.Pacer pacer;

  private final String salesTaxType;

  public XeroDraftQuoteClient(RestClient api, Clock clock, XeroForecastClient.Pacer pacer) {
    this(api,clock,pacer,DEFAULT_SALES_TAX_TYPE);
  }
  public XeroDraftQuoteClient(RestClient api, Clock clock, XeroForecastClient.Pacer pacer, String salesTaxType) {
    this.salesTaxType=Objects.requireNonNull(salesTaxType);
    this.api=Objects.requireNonNull(api); this.clock=Objects.requireNonNull(clock); this.pacer=Objects.requireNonNull(pacer);
  }

  /** With no lines the draft carries one unpriced, description-only line (DEF-003). */
  public UUID create(TenantAccess access, UUID contact, String reference, UUID operation, LocalDate expiry, List<Line> lines) {
    Objects.requireNonNull(access); Objects.requireNonNull(contact); Objects.requireNonNull(operation);
    if (reference==null || reference.isBlank() || reference.length()>TITLE_MAX-LABEL.length()
        || reference.chars().anyMatch(Character::isISOControl))
      throw new IllegalArgumentException("Invalid service request reference");
    XeroScopes.require(access.grantedScopes(), XeroScopes.INVOICES_WRITE);
    pacer.await(access.tenantId());
    // DEF-003: every value Xero validates is sent explicitly. The Test organisation rejected a quote with no Date
    // ("Date cannot be empty"; the OpenAPI default does not apply) and with no line items ("Description for line items
    // cannot be empty"). One description-only line, the documented form with no quantity or price, keeps the draft
    // unpriced and avoids account and tax validation. Currency keeps the organisation's default.
    String label = LABEL + reference;
    Map<String,Object> draft = new LinkedHashMap<>();
    draft.put("Contact", Map.of("ContactID", contact));
    draft.put("Date", BusinessTime.today(clock).toString());
    draft.put("ExpiryDate", Objects.requireNonNull(expiry).toString());
    draft.put("Status", "DRAFT");
    draft.put("Reference", reference);
    draft.put("Title", label);
    if (lines.isEmpty()) {
      draft.put("LineItems", List.of(Map.of("Description", label)));
    } else {
      // DEF-096: prices are entered excluding GST, so Xero is told to add it.
      draft.put("LineAmountTypes", "EXCLUSIVE");
      draft.put("LineItems", lines.stream().map(this::item).toList());
    }
    var payload = Map.<String,Object>of("Quotes", List.of(draft));
    try {
      var response = XeroReadErrors.call(() -> api.put().uri("/api.xro/2.0/Quotes")
          .header(HttpHeaders.AUTHORIZATION, "Bearer " + access.accessToken())
          .header("xero-tenant-id", access.tenantId().toString())
          .header("Idempotency-Key", operation.toString())
          .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
          .body(new Payload(payload)).retrieve().body(Envelope.class), clock);
      if (response==null || response.quotes()==null || response.quotes().size()!=1) throw XeroReadErrors.malformed();
      var quote=response.quotes().getFirst();
      if (quote!=null && quote.id()==null && Boolean.TRUE.equals(quote.hasErrors())) throw new Rejected();
      if (quote==null || quote.id()==null || !"DRAFT".equals(quote.status()) || Boolean.TRUE.equals(quote.hasErrors())) throw XeroReadErrors.malformed();
      return quote.id();
    } catch (ProviderFailure failure) {
      throw new ProviderFailure(failure.code(), "Xero did not confirm the draft quote. Review the outcome before retrying.",
          failure.upstreamStatus(), failure.retryAfterSeconds());
    }
  }

  /** Unknown values are left out, never sent as zero, so they are finished in Xero. */
  private Map<String,Object> item(Line line) {
    Map<String,Object> item = new LinkedHashMap<>();
    item.put("Description", line.description());
    if (line.quantity()!=null) item.put("Quantity", line.quantity());
    if (line.unitAmount()!=null) {
      item.put("UnitAmount", line.unitAmount());
      item.put("TaxType", salesTaxType);
    }
    return item;
  }
}
