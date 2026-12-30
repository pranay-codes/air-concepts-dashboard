package com.airconcepts.dashboard.xero;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import com.airconcepts.dashboard.web.ProviderFailure;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class XeroInvoiceWriteClientTest {
  private final RestClient.Builder builder=RestClient.builder().baseUrl("https://api.xero.com");
  private final MockRestServiceServer server=MockRestServiceServer.bindTo(builder).build();
  private final Clock clock=Clock.fixed(Instant.parse("2026-11-21T00:00:00Z"),ZoneOffset.UTC);
  private final TenantAccess access=new TenantAccess(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"synthetic",Set.of("accounting.invoices"));
  private final XeroInvoiceWriteClient client=new XeroInvoiceWriteClient(builder.build(),clock,tenant -> {},false);
  private DraftInvoice draft() {
    var line=new DraftInvoice.Line("Synthetic work",new BigDecimal("2.5"),new BigDecimal("40.1234"),null,"200","OUTPUT2",new BigDecimal("5"),List.of());
    return new DraftInvoice(UUID.randomUUID(),"Synthetic customer","Q-1","J-1 / Q-1",LocalDate.of(2026,11,21),"NZD","Exclusive",null,new BigDecimal("100"),List.of(line));
  }
  @Test void gl17_putsPricePreservingDraftToTheResolvedTenant() {
    var id=UUID.randomUUID();
    server.expect(method(HttpMethod.PUT)).andExpect(requestTo("https://api.xero.com/api.xro/2.0/Invoices?unitdp=4"))
        .andExpect(header("xero-tenant-id",access.tenantId().toString()))
        .andExpect(headerDoesNotExist("Idempotency-Key"))
        .andExpect(content().json("{\"Invoices\":[{\"Type\":\"ACCREC\",\"Status\":\"DRAFT\",\"Reference\":\"J-1 / Q-1\",\"LineAmountTypes\":\"Exclusive\",\"LineItems\":[{\"Quantity\":2.5,\"UnitAmount\":40.1234,\"AccountCode\":\"200\",\"TaxType\":\"OUTPUT2\",\"DiscountRate\":5}]}]}"))
        .andRespond(withSuccess("{\"Invoices\":[{\"InvoiceID\":\""+id+"\",\"Type\":\"ACCREC\",\"Status\":\"DRAFT\",\"HasErrors\":false}]}",MediaType.APPLICATION_JSON));
    assertThat(client.create(access,draft(),UUID.randomUUID()).id()).isEqualTo(id);
    server.verify();
  }
  @Test void gl22_ambiguousProviderResponseNeverBecomesSuccessOrLeaksBody() {
    server.expect(anything()).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("private synthetic body"));
    assertThatThrownBy(() -> client.create(access,draft(),UUID.randomUUID())).isInstanceOf(ProviderFailure.class)
        .hasMessageNotContaining("private").hasMessageNotContaining("synthetic");
  }
  @Test void glvj05_aDefiniteHttpRejectionGetsARejectionMessageInsteadOfUnknownOutcome() {
    server.expect(anything()).andRespond(withStatus(HttpStatus.BAD_REQUEST).body("private upstream details"));
    assertThatThrownBy(() -> client.create(access,draft(),UUID.randomUUID()))
        .isInstanceOfSatisfying(ProviderFailure.class, failure -> {
          assertThat(failure.code()).isEqualTo("XERO_INVOICE_REJECTED");
          assertThat(failure.upstreamStatus()).isEqualTo(400);
          assertThat(failure.getMessage()).contains("rejected the draft invoice")
              .doesNotContain("private upstream details").doesNotContain("outcome could not be confirmed");
        });
  }
  @Test void gl22_successWithoutVerifiedDraftIdentityRemainsUnconfirmed() {
    server.expect(anything()).andRespond(withSuccess("{\"Invoices\":[{\"Type\":\"ACCREC\",\"Status\":\"DRAFT\"}]}",MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.create(access,draft(),UUID.randomUUID())).isInstanceOf(ProviderFailure.class)
        .hasMessageContaining("could not be confirmed");
  }
  @Test void glvj05_aValidationRejectionIsReportedAsDefiniteAndIncludesXerosFieldMessage() {
    server.expect(anything()).andRespond(withSuccess("""
        {"ErrorNumber":10,"Type":"ValidationException","Message":"A validation exception occurred","Elements":[
          {"Type":"ACCREC","InvoiceID":"00000000-0000-0000-0000-000000000000","Reference":"J-1 / Q-1","HasErrors":true,
           "Status":"DRAFT","ValidationErrors":[{"Message":"EXCLUSIVE is not a valid value for LineAmountTypes"}]}
        ]}
        """,MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.create(access,draft(),UUID.randomUUID()))
        .isInstanceOfSatisfying(XeroInvoiceValidationFailure.class, failure -> {
          assertThat(failure.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
          assertThat(failure.getMessage()).contains("EXCLUSIVE is not a valid value for LineAmountTypes");
          assertThat(failure.validationErrors()).containsExactly("EXCLUSIVE is not a valid value for LineAmountTypes");
        });
  }
  @Test void glvj05_uppercaseSourceLineAmountTypesAreSerializedUsingXerosDocumentedEnum() {
    var id=UUID.randomUUID();
    var uppercase=new DraftInvoice(draft().contactId(),"Synthetic customer","Q-1","J-1 / Q-1",LocalDate.of(2026,11,21),
        "NZD","EXCLUSIVE",null,new BigDecimal("100"),draft().lines());
    server.expect(content().json("{\"Invoices\":[{\"LineAmountTypes\":\"Exclusive\"}]}"))
        .andRespond(withSuccess("{\"Invoices\":[{\"InvoiceID\":\""+id+"\",\"Type\":\"ACCREC\",\"Status\":\"DRAFT\"}]}",MediaType.APPLICATION_JSON));
    assertThat(client.create(access,uppercase,UUID.randomUUID()).id()).isEqualTo(id);
    server.verify();
  }
  @Test void gl17_preservesQuoteBrandingAndTrackingInTheWritePayload() {
    var category=UUID.randomUUID(); var option=UUID.randomUUID(); var brand=UUID.randomUUID(); var id=UUID.randomUUID();
    var tracking=new XeroQuoteClient.Tracking(category,option,"Region","North");
    var line=new DraftInvoice.Line("Work",BigDecimal.ONE,new BigDecimal("12.3456"),"ITEM","200","OUTPUT2",new BigDecimal("7.5"),List.of(tracking));
    var value=new DraftInvoice(UUID.randomUUID(),"Customer","Q-1","J-1 / Q-1",LocalDate.of(2026,11,21),"NZD","Exclusive",brand,BigDecimal.TEN,List.of(line));
    server.expect(content().json("{\"Invoices\":[{\"BrandingThemeID\":\""+brand+"\",\"LineItems\":[{\"UnitAmount\":12.3456,\"DiscountRate\":7.5,\"Tracking\":[{\"TrackingCategoryID\":\""+category+"\",\"TrackingOptionID\":\""+option+"\"}]}]}]}"))
        .andRespond(withSuccess("{\"Invoices\":[{\"InvoiceID\":\""+id+"\",\"Type\":\"ACCREC\",\"Status\":\"DRAFT\"}]}",MediaType.APPLICATION_JSON));
    assertThat(client.create(access,value,UUID.randomUUID()).id()).isEqualTo(id);
    server.verify();
  }
  @Test void gl22_idempotencyHeaderIsSentOnlyWhenExplicitlyVerified() {
    var operation=UUID.randomUUID(); var id=UUID.randomUUID();
    var verified=new XeroInvoiceWriteClient(builder.build(),clock,tenant -> {},true);
    server.expect(header("Idempotency-Key",operation.toString()))
        .andRespond(withSuccess("{\"Invoices\":[{\"InvoiceID\":\""+id+"\",\"Type\":\"ACCREC\",\"Status\":\"DRAFT\"}]}",MediaType.APPLICATION_JSON));
    assertThat(verified.create(access,draft(),operation).id()).isEqualTo(id);
  }
  @Test void gl22_rateLimitAndTimeoutAreNotAutomaticallyRetried() {
    server.expect(anything()).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER,"60"));
    assertThatThrownBy(() -> client.create(access,draft(),UUID.randomUUID())).isInstanceOfSatisfying(ProviderFailure.class,
        failure -> { assertThat(failure.upstreamStatus()).isEqualTo(429); assertThat(failure.retryAfterSeconds()).isEqualTo(60); });
    server.verify();
    server.reset();
    server.expect(anything()).andRespond(request -> { throw new java.net.SocketTimeoutException("private network detail"); });
    assertThatThrownBy(() -> client.create(access,draft(),UUID.randomUUID())).isInstanceOfSatisfying(ProviderFailure.class,
        failure -> { assertThat(failure.upstreamStatus()).isZero(); assertThat(failure.getMessage()).doesNotContain("private"); });
    server.verify();
  }
  @Test void gl06_missingWriteScopeStopsBeforeAnyRequest() {
    var readOnly=new TenantAccess(access.entityId(),access.tenantId(),access.grantId(),"synthetic",Set.of("accounting.invoices.read"));
    assertThatThrownBy(() -> client.create(readOnly,draft(),UUID.randomUUID())).isInstanceOf(com.airconcepts.dashboard.web.ApiFailure.class);
    server.verify();
  }

  @Test void fr02_anUnpricedDraftSendsOnlyADescriptionAndInventsNothing() {
    var id=UUID.randomUUID(); var contact=UUID.randomUUID();
    var draft=DraftInvoice.unpriced(contact,"Acme","SR-0043-1a2b3c4d",LocalDate.of(2026,12,30),"No cooling");
    server.expect(method(HttpMethod.PUT)).andExpect(content().json("{\"Invoices\":[{\"Type\":\"ACCREC\",\"Status\":\"DRAFT\",\"Contact\":{\"ContactID\":\""+contact
        +"\"},\"Date\":\"2026-12-30\",\"Reference\":\"SR-0043-1a2b3c4d\",\"LineItems\":[{\"Description\":\"No cooling\"}]}]}",org.springframework.test.json.JsonCompareMode.STRICT))
        .andRespond(withSuccess("{\"Invoices\":[{\"InvoiceID\":\""+id+"\",\"Type\":\"ACCREC\",\"Status\":\"DRAFT\"}]}",MediaType.APPLICATION_JSON));
    assertThat(client.create(access,draft,UUID.randomUUID()).id()).isEqualTo(id);
  }
  @Test void fr02_aLongIssueIsCutSoTheSiteAndDateRemain() {
    String text=DraftInvoice.workDescription("x".repeat(4000),"12 Queen Street\nAuckland","Completed",LocalDate.of(2026,12,30));
    assertThat(text).hasSizeLessThanOrEqualTo(4000).endsWith("…\nSite: 12 Queen Street, Auckland\nCompleted: 30 December 2026");
  }
}
