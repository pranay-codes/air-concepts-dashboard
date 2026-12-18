package com.airconcepts.dashboard.xero;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class XeroDraftQuoteClientTest {
  private final RestClient.Builder builder = RestClient.builder().baseUrl("https://api.xero.com");
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  // 12:00 UTC on 13 December is 01:00 on 14 December in Auckland: the quote date must follow the business calendar.
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC);
  private final TenantAccess access = new TenantAccess(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
      "synthetic-token", Set.of(XeroScopes.INVOICES_WRITE));
  private final UUID contact = UUID.randomUUID(), operation = UUID.randomUUID(), quote = UUID.randomUUID();
  private final LocalDate expiry = LocalDate.parse("2026-12-28");
  private final XeroDraftQuoteClient client = new XeroDraftQuoteClient(builder.build(), clock, tenant -> {});

  /**
   * DEF-003: Xero rejects a quote without a Date ("Date cannot be empty") and an empty line-item array ("Description
   * for line items cannot be empty"), as recorded from the Test organisation. The closest valid draft to "no line
   * items" is one unpriced, description-only line.
   */
  @Test void def003_createsAnUnpricedDraftXeroAcceptsInTheMappedTenantWithTheServiceRequestReference() {
    server.expect(requestTo("https://api.xero.com/api.xro/2.0/Quotes"))
        .andExpect(method(HttpMethod.PUT))
        .andExpect(header("xero-tenant-id", access.tenantId().toString()))
        .andExpect(header("Idempotency-Key", operation.toString()))
        .andExpect(content().json("{\"Quotes\":[{\"Contact\":{\"ContactID\":\"" + contact
            + "\"},\"Date\":\"2026-12-14\",\"ExpiryDate\":\"2026-12-28\",\"Reference\":\"SR-123\",\"Status\":\"DRAFT\","
            + "\"Title\":\"Service request SR-123\",\"LineItems\":[{\"Description\":\"Service request SR-123\"}]}]}", true))
        .andRespond(withSuccess("{\"Quotes\":[{\"QuoteID\":\"" + quote
            + "\",\"Status\":\"DRAFT\"}]}", MediaType.APPLICATION_JSON));
    assertThat(client.create(access, contact, "SR-123", operation, expiry, List.of())).isEqualTo(quote);
    server.verify();
  }

  @Test void def003_unconfirmedOrWrongStatusIsNeverReportedAsCreated() {
    server.expect(anything()).andRespond(withSuccess("{\"Quotes\":[{\"QuoteID\":\"" + quote
        + "\",\"Status\":\"SENT\"}]}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.create(access, contact, "SR-123", operation, expiry, List.of())).isInstanceOf(ProviderFailure.class);
  }

  @Test void def003_validationErrorsAreNeverReportedAsCreated() {
    server.expect(anything()).andRespond(withSuccess("{\"Quotes\":[{\"QuoteID\":\"" + quote
        + "\",\"Status\":\"DRAFT\",\"HasErrors\":true}]}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.create(access, contact, "SR-123", operation, expiry, List.of())).isInstanceOf(ProviderFailure.class);
  }

  @Test void def003_validationErrorsWithoutAnIdAreAConfirmedRejection() {
    server.expect(anything()).andRespond(withSuccess("{\"Quotes\":[{\"HasErrors\":true}]}",MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.create(access,contact,"SR-123",operation, expiry, List.of())).isInstanceOf(XeroDraftQuoteClient.Rejected.class);
  }

  @Test void def003_xeroValidationExceptionIsARejectionWithItsUpstreamStatus() {
    server.expect(anything()).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON).body("""
        {"ErrorNumber":10,"Type":"ValidationException","Message":"A validation exception occurred",
         "Elements":[{"ValidationErrors":[{"Message":"Date cannot be empty"}]}]}"""));
    assertThatThrownBy(() -> client.create(access, contact, "SR-123", operation, expiry, List.of()))
        .isInstanceOfSatisfying(ProviderFailure.class, failure -> assertThat(failure.upstreamStatus()).isEqualTo(400));
  }

  @Test void def003_aReferenceTooLongForTheXeroTitleStopsBeforeTheProviderCall() {
    String tooLong = "SR-" + "9".repeat(XeroDraftQuoteClient.TITLE_MAX - XeroDraftQuoteClient.LABEL.length() - 2);
    assertThatThrownBy(() -> client.create(access, contact, tooLong, operation, expiry, List.of())).isInstanceOf(IllegalArgumentException.class);
    server.verify();
  }

  @Test void def003_missingWriteScopeStopsBeforeTheProviderCall() {
    var readOnly = new TenantAccess(access.entityId(), access.tenantId(), access.grantId(), "synthetic-token",
        Set.of(XeroScopes.QUOTES_READ));
    assertThatThrownBy(() -> client.create(readOnly, contact, "SR-123", operation, expiry, List.of())).isInstanceOf(ApiFailure.class);
    server.verify();
  }

  @Test void def003_rateLimitIsNotReportedAsSuccess() {
    server.expect(anything()).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After","60"));
    assertThatThrownBy(() -> client.create(access, contact, "SR-123", operation, expiry, List.of()))
        .isInstanceOfSatisfying(ProviderFailure.class, failure -> assertThat(failure.upstreamStatus()).isEqualTo(429));
  }

  @Test void def096_sendsPricedLinesExcludingGstWithTheChosenExpiry() {
    server.expect(requestTo("https://api.xero.com/api.xro/2.0/Quotes"))
        .andExpect(header("Idempotency-Key", operation.toString()))
        .andExpect(content().json("{\"Quotes\":[{\"Contact\":{\"ContactID\":\"" + contact
            + "\"},\"Date\":\"2026-12-14\",\"ExpiryDate\":\"2026-12-28\",\"Reference\":\"SR-123\",\"Status\":\"DRAFT\","
            + "\"Title\":\"Service request SR-123\",\"LineAmountTypes\":\"EXCLUSIVE\",\"LineItems\":["
            + "{\"Description\":\"Supply and install\",\"Quantity\":2,\"UnitAmount\":150.50,\"TaxType\":\"OUTPUT2\"}]}]}", true))
        .andRespond(withSuccess("{\"Quotes\":[{\"QuoteID\":\"" + quote + "\",\"Status\":\"DRAFT\"}]}", MediaType.APPLICATION_JSON));
    var line = new XeroDraftQuoteClient.Line("Supply and install", new java.math.BigDecimal("2"), new java.math.BigDecimal("150.50"));
    assertThat(client.create(access, contact, "SR-123", operation, expiry, List.of(line))).isEqualTo(quote);
    server.verify();
  }

  @Test void qp04_unknownQuantityAndPriceAreLeftOutRatherThanSentAsZero() {
    server.expect(requestTo("https://api.xero.com/api.xro/2.0/Quotes"))
        .andExpect(content().json("{\"Quotes\":[{\"Contact\":{\"ContactID\":\"" + contact
            + "\"},\"Date\":\"2026-12-14\",\"ExpiryDate\":\"2026-12-28\",\"Reference\":\"SR-123\",\"Status\":\"DRAFT\","
            + "\"Title\":\"Service request SR-123\",\"LineAmountTypes\":\"EXCLUSIVE\",\"LineItems\":["
            + "{\"Description\":\"First\\n\\nSecond\"},{\"Description\":\"Cable\",\"Quantity\":3}]}]}", true))
        .andRespond(withSuccess("{\"Quotes\":[{\"QuoteID\":\"" + quote + "\",\"Status\":\"DRAFT\"}]}", MediaType.APPLICATION_JSON));
    var lines = List.of(new XeroDraftQuoteClient.Line("First\n\nSecond", null, null),
        new XeroDraftQuoteClient.Line("Cable", new java.math.BigDecimal("3"), null));
    assertThat(client.create(access, contact, "SR-123", operation, expiry, lines)).isEqualTo(quote);
    server.verify();
  }
}
