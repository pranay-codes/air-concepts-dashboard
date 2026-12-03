package com.airconcepts.dashboard.xero;

import com.airconcepts.dashboard.web.ApiFailure;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;

/**
 * GL-XB-02: one view of each Xero organisation's limits across every accounting call, held in memory on the single API
 * host. Background work stops short of the daily limit and honours Retry-After. A person's own action is never refused
 * here, and a local refusal is not a provider failure, so it does not mark the connection unhealthy.
 */
@Component
public class XeroCallBudget implements ClientHttpRequestInterceptor {
  static final int RESERVE = 200;
  static final Duration RECHECK = Duration.ofMinutes(15);
  private static final ThreadLocal<Boolean> BACKGROUND = new ThreadLocal<>();
  private record State(Integer remaining, Instant observedAt, Instant pausedUntil) {}
  private final Clock clock;
  private final Map<String, State> tenants = new ConcurrentHashMap<>();
  public XeroCallBudget(Clock clock) { this.clock = clock; }

  /** Marks the Xero calls made on this thread by the work as background calls. */
  public static void inBackground(Runnable work) {
    Boolean previous = BACKGROUND.get();
    BACKGROUND.set(Boolean.TRUE);
    try { work.run(); }
    finally { if (previous == null) BACKGROUND.remove(); else BACKGROUND.set(previous); }
  }

  @Override public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution) throws IOException {
    String tenant = request.getHeaders().getFirst("xero-tenant-id");
    if (tenant == null) return execution.execute(request, body);
    if (BACKGROUND.get() != null) check(tenants.get(tenant));
    ClientHttpResponse response = execution.execute(request, body);
    Instant now = clock.instant();
    Integer remaining = number(response.getHeaders().getFirst("X-DayLimit-Remaining"));
    Instant paused = null;
    if (response.getStatusCode().value() == 429) {
      Integer wait = number(response.getHeaders().getFirst("Retry-After"));
      Duration pause = Duration.ofSeconds(wait == null ? 60 : wait);
      paused = now.plus(pause.compareTo(RECHECK) > 0 ? RECHECK : pause);
    }
    tenants.put(tenant, new State(remaining, now, paused));
    return response;
  }

  private void check(State state) {
    if (state == null) return;
    Instant now = clock.instant();
    boolean paused = state.pausedUntil() != null && now.isBefore(state.pausedUntil());
    boolean low = state.remaining() != null && state.remaining() <= RESERVE && now.isBefore(state.observedAt().plus(RECHECK));
    if (paused || low) throw new ApiFailure(HttpStatus.TOO_MANY_REQUESTS, "XERO_DAILY_BUDGET_RESERVED",
        "Xero's daily request allowance is nearly used. Background updates are paused.");
  }

  private static Integer number(String value) {
    if (value == null) return null;
    try { int parsed = Integer.parseInt(value.strip()); return parsed < 0 ? null : parsed; }
    catch (NumberFormatException invalid) { return null; }
  }
}
