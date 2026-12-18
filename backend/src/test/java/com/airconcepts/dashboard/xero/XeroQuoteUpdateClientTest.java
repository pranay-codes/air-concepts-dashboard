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

/** QV-04: the update sends everything back, is made once, and never guesses an outcome. */
class XeroQuoteUpdateClientTest {
  private final RestClient.Builder builder = RestClient.builder().baseUrl("https://api.xero.com");
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  private final TenantAccess access = new TenantAccess(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
      "synthetic-token", Set.of(XeroScopes.INVOICES_WRITE));
  private final UUID quote = UUID.randomUUID(), contact = UUID.randomUUID(), line = UUID.randomUUID(),
      category = UUID.randomUUID(), option = UUID.randomUUID(), theme = UUID.randomUUID(), operation = UUID.randomUUID();
  private final XeroQuoteUpdateClient client =
      new XeroQuoteUpdateClient(builder.build(), Clock.systemUTC(), tenant -> {}, "OUTPUT2");
  private final XeroQuoteClient.Document current = new XeroQuoteClient.Document(new XeroQuoteClient.Quote(quote, "QU-1",
      "SR-1", XeroQuoteClient.Status.DRAFT, contact, "Customer", LocalDate.parse("2026-12-01"),
      LocalDate.parse("2026-12-15"), Instant.parse("2026-12-01T00:00:00Z"), new BigDecimal("115"), "NZD", "EXCLUSIVE",
      null, theme), new BigDecimal("100"), new BigDecimal("15"), null, "Heat pump", "Summary", "Terms", List.of());
  private final List<XeroQuoteClient.DocumentLine> lines = List.of(
      new XeroQuoteClient.DocumentLine(line, "Kept\nline", BigDecimal.ONE, new BigDecimal("100"), null, "OUTPUT2", "200",
          null, null, null, List.of(new XeroQuoteClient.Tracking(category, option, "Region", "North"))),
      new XeroQuoteClient.DocumentLine(null, "New priced", BigDecimal.ONE, new BigDecimal("5"), null, null, null, null,
          null, null, null),
      new XeroQuoteClient.DocumentLine(null, "New unpriced", null, null, null, null, null, null, null, null, null));

  private void update() { client.update(access, current, LocalDate.parse("2026-12-20"), lines, operation); }

  private String response(boolean errors) {
    return "{\"Quotes\":[{\"QuoteID\":\"" + quote + "\",\"HasErrors\":" + errors + "}]}";
  }

  @Test void qv04_sendsEveryExistingHeaderAndLineFieldBack() {
    server.expect(requestTo("https://api.xero.com/api.xro/2.0/Quotes/" + quote))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("xero-tenant-id", access.tenantId().toString()))
        .andExpect(header("Idempotency-Key", operation.toString()))
        .andExpect(content().json("{\"Quotes\":[{\"QuoteID\":\"" + quote + "\",\"QuoteNumber\":\"QU-1\",\"Contact\":{\"ContactID\":\""
            + contact + "\"},\"Date\":\"2026-12-01\",\"ExpiryDate\":\"2026-12-20\",\"Status\":\"DRAFT\",\"Reference\":\"SR-1\","
            + "\"Title\":\"Heat pump\",\"Summary\":\"Summary\",\"Terms\":\"Terms\",\"BrandingThemeID\":\"" + theme
            + "\",\"CurrencyCode\":\"NZD\",\"LineAmountTypes\":\"EXCLUSIVE\",\"LineItems\":["
            + "{\"LineItemID\":\"" + line + "\",\"Description\":\"Kept\\nline\",\"Quantity\":1,\"UnitAmount\":100,"
            + "\"AccountCode\":\"200\",\"TaxType\":\"OUTPUT2\",\"Tracking\":[{\"TrackingCategoryID\":\"" + category
            + "\",\"TrackingOptionID\":\"" + option + "\",\"Name\":\"Region\",\"Option\":\"North\"}]},"
            + "{\"Description\":\"New priced\",\"Quantity\":1,\"UnitAmount\":5,\"TaxType\":\"OUTPUT2\"},"
            + "{\"Description\":\"New unpriced\"}]}]}", true))
        .andRespond(withSuccess(response(false), MediaType.APPLICATION_JSON));
    update();
    server.verify();
  }

  @Test void qv04_validationErrorsAreARejection() {
    server.expect(method(HttpMethod.POST)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
    assertThatThrownBy(this::update).isInstanceOf(XeroQuoteUpdateClient.Rejected.class);
    server.reset();
    server.expect(method(HttpMethod.POST)).andRespond(withSuccess(response(true), MediaType.APPLICATION_JSON));
    assertThatThrownBy(this::update).isInstanceOf(XeroQuoteUpdateClient.Rejected.class);
  }

  @Test void qv04_aServerFailureIsNotARejectionAndIsNotRetried() {
    server.expect(method(HttpMethod.POST)).andRespond(withServerError());
    assertThatThrownBy(this::update).isInstanceOf(ProviderFailure.class);
    server.verify();
  }

  @Test void qv04_requiresTheWriteScope() {
    var readOnly = new TenantAccess(access.entityId(), access.tenantId(), access.grantId(), "t",
        Set.of(XeroScopes.QUOTES_READ));
    assertThatThrownBy(() -> client.update(readOnly, current, null, lines, operation)).isInstanceOf(RuntimeException.class);
    server.verify();
  }
}
