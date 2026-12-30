package com.airconcepts.dashboard.xero;

import com.airconcepts.dashboard.web.ProviderFailure;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.Clock;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.client.RestClient;

/** Documented invoice PUT boundary. Callers must reserve and reconcile an operation before invoking it. */
public final class XeroInvoiceWriteClient {
  public record Receipt(UUID id) {}
  @JsonIgnoreProperties(ignoreUnknown=true)
  private record Envelope(@JsonProperty("Invoices") List<Invoice> invoices, @JsonProperty("Elements") List<Invoice> elements) {}
  private record ValidationError(@JsonProperty("Message") String message) {}
  @JsonIgnoreProperties(ignoreUnknown=true)
  private record Invoice(@JsonProperty("InvoiceID") UUID id, @JsonProperty("Type") String type,
      @JsonProperty("Status") String status, @JsonProperty("HasErrors") Boolean hasErrors,
      @JsonProperty("ValidationErrors") List<ValidationError> validationErrors) {}
  private record Payload(@JsonValue Map<String,Object> value) {
    @Override public String toString() { return "InvoicePayload[redacted]"; }
  }
  private final RestClient api;
  private final Clock clock;
  private final XeroForecastClient.Pacer pacer;
  private final boolean idempotencyVerified;
  public XeroInvoiceWriteClient(RestClient api, Clock clock, XeroForecastClient.Pacer pacer, boolean idempotencyVerified) {
    this.api=Objects.requireNonNull(api); this.clock=Objects.requireNonNull(clock);
    this.pacer=Objects.requireNonNull(pacer); this.idempotencyVerified=idempotencyVerified;
  }
  public Receipt create(TenantAccess access, DraftInvoice draft, UUID operation) {
    Objects.requireNonNull(access); Objects.requireNonNull(draft); Objects.requireNonNull(operation);
    XeroScopes.require(access.grantedScopes(),XeroScopes.INVOICES_WRITE);
    pacer.await(access.tenantId());
    try {
      var request=api.put().uri("/api.xro/2.0/Invoices?unitdp=4")
          .header(HttpHeaders.AUTHORIZATION,"Bearer "+access.accessToken())
          .header("xero-tenant-id",access.tenantId().toString())
          .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON);
      if (idempotencyVerified) request.header("Idempotency-Key",operation.toString());
      var response=XeroReadErrors.call(() -> request.body(new Payload(payload(draft))).retrieve().body(Envelope.class),clock);
      if (response == null) throw XeroReadErrors.malformed();
      List<Invoice> returned = response.invoices() != null ? response.invoices() : response.elements();
      if (returned != null && returned.size() == 1 && rejected(returned.getFirst())) {
        var rejected = returned.getFirst();
        if (rejected.id() == null || new UUID(0, 0).equals(rejected.id()))
          throw new XeroInvoiceValidationFailure(validationMessages(rejected));
      }
      if (returned == null || returned.size()!=1) throw XeroReadErrors.malformed();
      var invoice=returned.getFirst();
      if (invoice==null || invoice.id()==null || new UUID(0, 0).equals(invoice.id()) || !"ACCREC".equals(invoice.type())
          || !"DRAFT".equals(invoice.status()) || Boolean.TRUE.equals(invoice.hasErrors())) throw XeroReadErrors.malformed();
      return new Receipt(invoice.id());
    } catch (ProviderFailure failure) {
      if (failure.upstreamStatus() >= 400 && failure.upstreamStatus() < 500) {
        if (Set.of("XERO_RECONNECT_REQUIRED", "XERO_ORGANISATION_ACCESS_DENIED", "XERO_RATE_LIMITED").contains(failure.code()))
          throw failure;
        throw new ProviderFailure("XERO_INVOICE_REJECTED", "Xero rejected the draft invoice. Check the invoice details and retry.",
            failure.upstreamStatus(), failure.retryAfterSeconds());
      }
      throw new ProviderFailure(failure.code(),"The invoice outcome could not be confirmed. Review before retrying.",
          failure.upstreamStatus(),failure.retryAfterSeconds());
    }
  }
  private static Map<String,Object> payload(DraftInvoice draft) {
    Map<String,Object> invoice=new LinkedHashMap<>();
    invoice.put("Type","ACCREC"); invoice.put("Status","DRAFT");
    invoice.put("Contact",Map.of("ContactID",draft.contactId()));
    invoice.put("Date",draft.date().toString()); invoice.put("Reference",draft.reference());
    // Only an unpriced draft has neither; Xero then uses the organisation's own settings (FR-02).
    put(invoice,"CurrencyCode",draft.currency());
    if (draft.lineAmountTypes()!=null) invoice.put("LineAmountTypes",canonicalLineAmountTypes(draft.lineAmountTypes()));
    put(invoice,"BrandingThemeID",draft.brandingThemeId());
    List<Map<String,Object>> lines=new ArrayList<>();
    for (var source : draft.lines()) {
      Map<String,Object> line=new LinkedHashMap<>();
      put(line,"Description",source.description()); put(line,"Quantity",source.quantity()); put(line,"UnitAmount",source.unitAmount());
      put(line,"ItemCode",source.itemCode()); put(line,"AccountCode",source.accountCode()); put(line,"TaxType",source.taxType());
      put(line,"DiscountRate",source.discountRate());
      if (!source.tracking().isEmpty()) {
        List<Map<String,Object>> tracking=new ArrayList<>();
        for (var sourceTracking : source.tracking()) {
          Map<String,Object> value=new LinkedHashMap<>();
          put(value,"TrackingCategoryID",sourceTracking.categoryId()); put(value,"TrackingOptionID",sourceTracking.optionId());
          put(value,"Name",sourceTracking.name()); put(value,"Option",sourceTracking.option()); tracking.add(value);
        }
        line.put("Tracking",tracking);
      }
      lines.add(line);
    }
    invoice.put("LineItems",lines);
    return Map.of("Invoices",List.of(invoice));
  }
  private static void put(Map<String,Object> target,String name,Object value) { if (value!=null) target.put(name,value); }
  private static boolean rejected(Invoice invoice) {
    return invoice != null && (Boolean.TRUE.equals(invoice.hasErrors())
        || (invoice.validationErrors() != null && !invoice.validationErrors().isEmpty()));
  }
  private static List<String> validationMessages(Invoice invoice) {
    return invoice == null || invoice.validationErrors() == null ? List.of()
        : invoice.validationErrors().stream().filter(Objects::nonNull).map(ValidationError::message).filter(Objects::nonNull).toList();
  }
  private static String canonicalLineAmountTypes(String value) {
    String canonical = DraftInvoice.lineAmountTypes(value);
    if (canonical == null) throw XeroReadErrors.malformed("LineAmountTypes invalid");
    return canonical;
  }
}
