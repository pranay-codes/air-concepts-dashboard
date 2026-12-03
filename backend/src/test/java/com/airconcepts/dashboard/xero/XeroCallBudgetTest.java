package com.airconcepts.dashboard.xero;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.airconcepts.dashboard.web.ApiFailure;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** GL-XB-02: background work stops short of Xero's limits; a person's own action is left to Xero. */
class XeroCallBudgetTest {
  private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-04T00:00:00Z"));
  private final Clock clock = mock(Clock.class);
  private final RestClient.Builder builder = RestClient.builder().baseUrl("https://api.xero.com");
  private final MockRestServiceServer server;
  private final RestClient api;

  XeroCallBudgetTest() {
    when(clock.instant()).thenAnswer(call -> now.get());
    builder.requestInterceptor(new XeroCallBudget(clock));
    server = MockRestServiceServer.bindTo(builder).build();
    api = builder.build();
  }

  private void remaining(String value) {
    var headers = new HttpHeaders();
    headers.add("X-DayLimit-Remaining", value);
    server.expect(manyTimes(), anything()).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON).headers(headers));
  }
  private String call(String tenant) {
    return api.get().uri("/api.xro/2.0/Invoices").header("xero-tenant-id", tenant).retrieve().body(String.class);
  }
  private void background(String tenant) { XeroCallBudget.inBackground(() -> call(tenant)); }
  private void assertPaused(String tenant) {
    assertThatThrownBy(() -> background(tenant)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("XERO_DAILY_BUDGET_RESERVED"));
  }

  @Test void glXb02_backgroundWorkStopsAtTheReserveAndLooksAgainLater() {
    remaining("200");
    background("a");
    assertPaused("a");
    now.set(now.get().plus(Duration.ofMinutes(15)));
    background("a");
  }

  @Test void glXb02_backgroundWorkContinuesAboveTheReserve() {
    remaining("201");
    background("a");
    background("a");
  }

  @Test void glXb02_aPersonsActionIsNeverRefusedAndTenantsAreSeparate() {
    remaining("0");
    background("a");
    assertThat(call("a")).isEqualTo("{}");
    assertPaused("a");
    background("b");
  }

  @Test void glXb02_aRetryAfterPausesBackgroundWork() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.RETRY_AFTER, "60");
    server.expect(anything()).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(headers));
    server.expect(anything()).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> call("a")).isNotInstanceOf(ApiFailure.class);
    assertPaused("a");
    now.set(now.get().plusSeconds(60));
    background("a");
    server.verify();
  }

  @Test void glXb02_theBackgroundMarkIsClearedAfterTheWork() {
    remaining("0");
    background("a");
    assertThatThrownBy(() -> XeroCallBudget.inBackground(() -> { throw new IllegalStateException("work"); }))
        .isInstanceOf(IllegalStateException.class);
    assertThat(call("a")).isEqualTo("{}");
  }
}
