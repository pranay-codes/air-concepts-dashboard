package com.airconcepts.dashboard.config;

import com.airconcepts.dashboard.xero.*;
import com.airconcepts.dashboard.audit.ProviderAuditRecorder;
import com.airconcepts.dashboard.audit.ProviderAuditInterceptor;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.workitems.operations.MockInvoiceGateway;
import java.net.http.HttpClient;
import java.time.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class XeroConfig {
  /** Request diagnostics are off unless dashboard.diagnostics.xero.enabled=true (Test environment only). */
  @Bean RestClient xeroAccountingRestClient(
      ProviderAuditRecorder audit, XeroCallBudget budget,
      @Value("${dashboard.diagnostics.xero.enabled:false}") boolean diagnostics,
      @Value("${dashboard.diagnostics.xero.include-bodies:false}") boolean includeBodies,
      @Value("${dashboard.diagnostics.xero.max-body-chars:4000}") int maxBodyChars) {
    var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    var requests = new JdkClientHttpRequestFactory(http);
    requests.setReadTimeout(Duration.ofSeconds(20));
    return RestClient.builder().baseUrl("https://api.xero.com").requestFactory(requests)
        .requestInterceptor(budget)
        .requestInterceptor(new ProviderAuditInterceptor(audit, "XERO", false))
        .requestInterceptor(new XeroRequestDiagnostics(diagnostics, includeBodies, maxBodyChars)).build();
  }
  @Bean XeroInvoiceClient xeroInvoiceClient(RestClient xeroAccountingRestClient, Clock clock, ForecastRequestPacer pacer) { return new XeroInvoiceClient(xeroAccountingRestClient, clock, pacer); }
  /** The documented Idempotency-Key header is only sent once a spike confirms its behaviour for this app. */
  @Bean XeroInvoiceWriteClient xeroInvoiceWriteClient(RestClient xeroAccountingRestClient, Clock clock, ForecastRequestPacer pacer,
      @Value("${dashboard.xero.invoice-idempotency-verified:false}") boolean idempotencyVerified) {
    return new XeroInvoiceWriteClient(xeroAccountingRestClient, clock, pacer, idempotencyVerified);
  }
  @Bean XeroQuoteClient xeroQuoteClient(RestClient xeroAccountingRestClient, Clock clock, ForecastRequestPacer pacer, InvoiceGateway gateway) {
    return gateway instanceof MockInvoiceGateway ? new MockXeroQuoteClient(xeroAccountingRestClient,clock,pacer)
        : new XeroQuoteClient(xeroAccountingRestClient, clock, pacer);
  }
  @Bean XeroDraftQuoteClient xeroDraftQuoteClient(RestClient xeroAccountingRestClient, Clock clock, ForecastRequestPacer pacer,
      XeroQuoteClient quotes, @Value("${dashboard.xero.quote-sales-tax-type:OUTPUT2}") String salesTaxType) {
    return quotes instanceof MockXeroQuoteClient mock
        ? new MockXeroDraftQuoteClient(xeroAccountingRestClient,clock,pacer,mock)
        : new XeroDraftQuoteClient(xeroAccountingRestClient,clock,pacer,salesTaxType);
  }
  /** QV-04: follows the quote reader, so the mock profile never writes to Xero. */
  @Bean XeroQuoteUpdateClient xeroQuoteUpdateClient(RestClient xeroAccountingRestClient, Clock clock, ForecastRequestPacer pacer,
      XeroQuoteClient quotes, @Value("${dashboard.xero.quote-sales-tax-type:OUTPUT2}") String salesTaxType) {
    return quotes instanceof MockXeroQuoteClient mock
        ? new MockXeroQuoteUpdateClient(xeroAccountingRestClient,clock,pacer,mock)
        : new XeroQuoteUpdateClient(xeroAccountingRestClient,clock,pacer,salesTaxType);
  }
  @Bean XeroContactClient xeroContactClient(RestClient xeroAccountingRestClient, Clock clock, ForecastRequestPacer pacer, InvoiceGateway gateway) {
    return gateway instanceof MockInvoiceGateway ? new MockXeroContactClient(xeroAccountingRestClient,clock,pacer)
        : new XeroContactClient(xeroAccountingRestClient, clock, pacer);
  }
  /** Follows the contact reader: the mock profile never writes to Xero. Calls are refused unless the feature is enabled. */
  @Bean XeroContactWriteClient xeroContactWriteClient(RestClient xeroAccountingRestClient, Clock clock, ForecastRequestPacer pacer,
      XeroContactClient contacts) {
    return contacts instanceof MockXeroContactClient mock
        ? new MockXeroContactWriteClient(xeroAccountingRestClient, clock, pacer, mock)
        : new XeroContactWriteClient(xeroAccountingRestClient, clock, pacer);
  }
  @Bean XeroForecastClient xeroForecastClient(RestClient xeroAccountingRestClient, Clock clock, ForecastRequestPacer pacer) {
    return new XeroForecastClient(xeroAccountingRestClient, clock, pacer);
  }
  @Bean XeroAttachmentClient xeroAttachmentClient(RestClient xeroAccountingRestClient, Clock clock) { return new XeroAttachmentClient(xeroAccountingRestClient, clock); }
  /** Instants are unchanged; a zone-less LocalDate.now(clock) therefore reads the business calendar, Auckland. */
  @Bean Clock dashboardClock() { return Clock.system(com.airconcepts.dashboard.time.BusinessTime.ZONE); }
  @Bean TokenCipher xeroTokenCipher(@Value("${XERO_TOKEN_ENCRYPTION_KEY:}") String key) { return new TokenCipher(key); }
  @Bean XeroSettings xeroSettings(@Value("${XERO_CLIENT_ID:}") String clientId,
      @Value("${XERO_CLIENT_SECRET:}") String secret, @Value("${XERO_REDIRECT_URI:}") String redirect,
      @Value("${XERO_FRONTEND_CALLBACK_URI:}") String frontendCallback,
      @Value("${dashboard.xero.quote-workflow-enabled:false}") boolean quoteWorkflow,
      @Value("${dashboard.xero.attachment-write-enabled:true}") boolean attachmentWrite) {
    return new XeroSettings(clientId, secret, redirect, frontendCallback, quoteWorkflow, attachmentWrite);
  }
  @Bean XeroOAuthClient xeroOAuthClient(XeroSettings settings, Clock clock, ProviderAuditRecorder audit) {
    var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    var requests = new JdkClientHttpRequestFactory(http);
    requests.setReadTimeout(Duration.ofSeconds(20));
    return new XeroOAuthClient(RestClient.builder().baseUrl("https://identity.xero.com").requestFactory(requests)
        .requestInterceptor(new ProviderAuditInterceptor(audit, "XERO", true)).build(),
        RestClient.builder().baseUrl("https://api.xero.com").requestFactory(requests)
            .requestInterceptor(new ProviderAuditInterceptor(audit, "XERO", true)).build(), settings, clock);
  }
}
