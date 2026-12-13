package com.airconcepts.dashboard.xero;

import com.airconcepts.dashboard.web.ProviderFailure;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.Clock;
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
  private final RestClient api;
  private final Clock clock;
  private final XeroForecastClient.Pacer pacer;

  public XeroDraftQuoteClient(RestClient api, Clock clock, XeroForecastClient.Pacer pacer) {
    this.api=Objects.requireNonNull(api); this.clock=Objects.requireNonNull(clock); this.pacer=Objects.requireNonNull(pacer);
  }

  public UUID create(TenantAccess access, UUID contact, String reference, UUID operation) {
    Objects.requireNonNull(access); Objects.requireNonNull(contact); Objects.requireNonNull(operation);
    if (reference==null || reference.isBlank() || reference.length()>255 || reference.chars().anyMatch(Character::isISOControl))
      throw new IllegalArgumentException("Invalid service request reference");
    XeroScopes.require(access.grantedScopes(), XeroScopes.INVOICES_WRITE);
    pacer.await(access.tenantId());
    var payload = Map.<String,Object>of("Quotes", List.of(Map.of("Contact", Map.of("ContactID", contact),
        "Reference", reference, "Status", "DRAFT", "LineItems", List.of())));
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
}
