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
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-13T00:00:00Z"), ZoneOffset.UTC);
  private final TenantAccess access = new TenantAccess(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
      "synthetic-token", Set.of(XeroScopes.INVOICES_WRITE));
  private final UUID contact = UUID.randomUUID(), operation = UUID.randomUUID(), quote = UUID.randomUUID();
  private final XeroDraftQuoteClient client = new XeroDraftQuoteClient(builder.build(), clock, tenant -> {});

  @Test void def003_createsAnEmptyDraftInTheMappedTenantWithTheServiceRequestReference() {
    server.expect(requestTo("https://api.xero.com/api.xro/2.0/Quotes"))
        .andExpect(method(HttpMethod.PUT))
        .andExpect(header("xero-tenant-id", access.tenantId().toString()))
        .andExpect(header("Idempotency-Key", operation.toString()))
        .andExpect(content().json("{\"Quotes\":[{\"Contact\":{\"ContactID\":\"" + contact
            + "\"},\"Reference\":\"SR-123\",\"Status\":\"DRAFT\",\"LineItems\":[]}]}"))
        .andRespond(withSuccess("{\"Quotes\":[{\"QuoteID\":\"" + quote
            + "\",\"Status\":\"DRAFT\"}]}", MediaType.APPLICATION_JSON));
    assertThat(client.create(access, contact, "SR-123", operation)).isEqualTo(quote);
    server.verify();
  }

  @Test void def003_unconfirmedOrWrongStatusIsNeverReportedAsCreated() {
    server.expect(anything()).andRespond(withSuccess("{\"Quotes\":[{\"QuoteID\":\"" + quote
        + "\",\"Status\":\"SENT\"}]}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.create(access, contact, "SR-123", operation)).isInstanceOf(ProviderFailure.class);
  }

  @Test void def003_validationErrorsAreNeverReportedAsCreated() {
    server.expect(anything()).andRespond(withSuccess("{\"Quotes\":[{\"QuoteID\":\"" + quote
        + "\",\"Status\":\"DRAFT\",\"HasErrors\":true}]}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.create(access, contact, "SR-123", operation)).isInstanceOf(ProviderFailure.class);
  }

  @Test void def003_validationErrorsWithoutAnIdAreAConfirmedRejection() {
    server.expect(anything()).andRespond(withSuccess("{\"Quotes\":[{\"HasErrors\":true}]}",MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.create(access,contact,"SR-123",operation)).isInstanceOf(XeroDraftQuoteClient.Rejected.class);
  }

  @Test void def003_missingWriteScopeStopsBeforeTheProviderCall() {
    var readOnly = new TenantAccess(access.entityId(), access.tenantId(), access.grantId(), "synthetic-token",
        Set.of(XeroScopes.QUOTES_READ));
    assertThatThrownBy(() -> client.create(readOnly, contact, "SR-123", operation)).isInstanceOf(ApiFailure.class);
    server.verify();
  }

  @Test void def003_rateLimitIsNotReportedAsSuccess() {
    server.expect(anything()).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After","60"));
    assertThatThrownBy(() -> client.create(access, contact, "SR-123", operation))
        .isInstanceOfSatisfying(ProviderFailure.class, failure -> assertThat(failure.upstreamStatus()).isEqualTo(429));
  }
}
