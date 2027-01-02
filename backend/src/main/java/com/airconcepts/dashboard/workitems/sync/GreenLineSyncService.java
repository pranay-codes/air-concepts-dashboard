package com.airconcepts.dashboard.workitems.sync;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.security.RequestAccessPolicy;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroCallBudget;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import com.airconcepts.dashboard.xero.XeroSyncCursors;
import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkFailure;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

/** Coordinates entity-scoped sync and records failures without advancing its successful state. */
public class GreenLineSyncService {
  private final ModulePermissionService permissions;
  private final GreenLineSyncRunRepository repository;
  private final QuoteSync quotes;
  private final XeroConnectionService connections;
  private final EntityService entities;
  private final Clock clock;
  private final VworkSync vwork;
  private final VworkConnectionService vworkConnections;
  private final InvoiceStatusRefresh invoiceStatuses;
  private final XeroSyncCursors cursors;
  private AfterSync afterSync = entity -> {};
  static final Duration FULL_QUOTE_READ_EVERY = Duration.ofHours(24);
  static final Duration QUOTE_OVERLAP = Duration.ofMinutes(5);
  public GreenLineSyncService(ModulePermissionService permissions, GreenLineSyncRunRepository repository, QuoteSync quotes, XeroConnectionService connections,
      EntityService entities, Clock clock) {
    this(permissions, repository, quotes, connections, entities, clock, null, null);
  }
  public GreenLineSyncService(ModulePermissionService permissions, GreenLineSyncRunRepository repository, QuoteSync quotes, XeroConnectionService connections,
      EntityService entities, Clock clock, VworkSync vwork, VworkConnectionService vworkConnections) {
    this(permissions, repository, quotes, connections, entities, clock, vwork, vworkConnections, null);
  }
  public GreenLineSyncService(ModulePermissionService permissions, GreenLineSyncRunRepository repository, QuoteSync quotes, XeroConnectionService connections,
      EntityService entities, Clock clock, VworkSync vwork, VworkConnectionService vworkConnections,
      InvoiceStatusRefresh invoiceStatuses) {
    this(permissions, repository, quotes, connections, entities, clock, vwork, vworkConnections, invoiceStatuses, null);
  }
  /** Without cursors every quote sync is a full read. */
  public GreenLineSyncService(ModulePermissionService permissions, GreenLineSyncRunRepository repository, QuoteSync quotes, XeroConnectionService connections,
      EntityService entities, Clock clock, VworkSync vwork, VworkConnectionService vworkConnections,
      InvoiceStatusRefresh invoiceStatuses, XeroSyncCursors cursors) {
    this.permissions = permissions;
    this.cursors = cursors;
    this.repository = repository; this.quotes = quotes; this.connections = connections; this.entities = entities; this.clock = clock;
    this.vwork = vwork; this.vworkConnections = vworkConnections; this.invoiceStatuses = invoiceStatuses;
  }

  public void setAfterSync(AfterSync afterSync) { this.afterSync = afterSync; }
  /** Every follow-up, in @Order order; one failing never stops the others (DEF-005 adds automatic vWork jobs). */
  @Autowired(required = false)
  public void setAfterSyncs(java.util.List<AfterSync> all) {
    var ordered = java.util.List.copyOf(all);
    this.afterSync = entity -> {
      for (var next : ordered) {
        try { next.synced(entity); }
        catch (RuntimeException failure) { LoggerFactory.getLogger(GreenLineSyncService.class).warn("Follow-up after a sync failed"); }
      }
    };
  }

  /** What each step of one sync reported; a null failure means the step succeeded. */
  public record Outcome(UUID xeroRun, ApiFailure quotes, ApiFailure vwork, ApiFailure invoiceStatuses) {
    UUID orThrow() {
      if (quotes != null) throw quotes;
      if (vwork != null) throw vwork;
      if (invoiceStatuses != null) throw invoiceStatuses;
      return xeroRun;
    }
  }

  public UUID runManual(CurrentUser user, UUID entity) {
    return runWorkflow(user, entity).orThrow();
  }

  /** The manual sync with each step's outcome. A refused sync (disabled, running or rate limited) throws. */
  public Outcome runWorkflow(CurrentUser user, UUID entity) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    entities.get(user, entity);
    UUID actor = actor(user);
    if (!maySync(user, entity))
      throw new AccessDeniedException("Service requests or forecasting write access is required.");
    return runBoth(entity, "MANUAL", actor, () -> connections.authorisedAccess(user, entity));
  }

  /** Whether this user may sync the entity's workflow: a sync write grant, or being its designated Service Manager. */
  public boolean mayRun(CurrentUser user, UUID entity) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    entities.get(user, entity);
    return maySync(user, entity);
  }

  private boolean maySync(CurrentUser user, UUID entity) {
    return RequestAccessPolicy.maySync(permissions, user) || repository.isServiceManager(entity, actor(user));
  }

  private static UUID actor(CurrentUser user) {
    try { return UUID.fromString(user.subject()); }
    catch (IllegalArgumentException | NullPointerException invalid) { throw new AccessDeniedException("Active user access is required."); }
  }

  public GreenLineSyncViews.Status status(CurrentUser user, UUID entity) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    entities.get(user, entity);
    return repository.status(entity);
  }

  public void runScheduledDue() {
    XeroCallBudget.inBackground(this::runDue);
  }

  private void runDue() {
    for (UUID entity : repository.claimDue(clock.instant())) {
      try { runBoth(entity, "SCHEDULED", null, () -> connections.systemAccess(entity)); }
      catch (RuntimeException failure) { /* Failures are recorded by the existing sync runs. */ }
    }
  }

  /** The one sync, whether a person or the schedule asked: quotes, changed vWork jobs, then invoice status (GL-STATUS-09). */
  private Outcome runBoth(UUID entity, String trigger, UUID actor, Supplier<TenantAccess> resolve) {
    UUID xeroRun = null;
    ApiFailure xeroFailure = null, vworkFailure = null, invoiceFailure = null;
    try { xeroRun = run(entity, trigger, actor, resolve); }
    catch (ApiFailure failure) {
      if ("SYNC_IN_PROGRESS".equals(failure.code()) || "SYNC_RATE_LIMITED".equals(failure.code())
          || "GREEN_LINE_DISABLED".equals(failure.code())) throw failure;
      xeroFailure = failure;
    }
    if (vwork != null && vworkConnections != null) {
      try { runVwork(entity, trigger, actor); }
      catch (ApiFailure failure) { vworkFailure = failure; }
    }
    if (invoiceStatuses != null) {
      try { checkInvoiceStatuses(entity, resolve); }
      catch (ApiFailure failure) { invoiceFailure = failure; }
    }
    try { afterSync.synced(entity); }
    catch (RuntimeException failure) { LoggerFactory.getLogger(GreenLineSyncService.class).warn("Follow-up after a sync failed"); }
    return new Outcome(xeroRun, xeroFailure, vworkFailure, invoiceFailure);
  }

  private void checkInvoiceStatuses(UUID entity, Supplier<TenantAccess> resolve) {
    InvoiceStatusRefresh.Result result;
    try { result = invoiceStatuses.refresh(entity, resolve); }
    catch (ApiFailure failure) { throw failure; }
    catch (RuntimeException failure) {
      throw new ApiFailure(HttpStatus.INTERNAL_SERVER_ERROR, "INVOICE_STATUS_CHECK_FAILED", "Invoice statuses were not checked. Retry the refresh.");
    }
    if (result.failed() > 0)
      throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_STATUS_PARTIAL", "Some invoices could not be checked in Xero. Retry the refresh.");
    if (result.remaining() > 0)
      throw new ApiFailure(HttpStatus.CONFLICT, "INVOICE_STATUS_REMAINING", "Not all invoices were checked. The rest are checked on the next sync.");
  }

  private void runVwork(UUID entity, String trigger, UUID actor) {
    UUID run = repository.beginVwork(entity, trigger, actor, clock.instant());
    VworkConnectionService.Access access = null;
    try {
      access = vworkConnections.syncAccess();
      var result = vwork.run(entity, vworkConnections::syncAccess);
      repository.succeedVwork(entity, run, access, result, clock.instant());
    } catch (ApiFailure failure) {
      repository.failVwork(entity, run, failure.code(), null, clock.instant());
      throw failure;
    } catch (VworkFailure failure) {
      vworkConnections.recordRateLimit(access, failure);
      String code = failure.code() != null && failure.code().matches("[A-Z0-9_]{1,80}") ? failure.code() : "VWORK_PROVIDER_FAILED";
      Integer upstream = failure.upstreamStatus() >= 100 && failure.upstreamStatus() <= 599 ? failure.upstreamStatus() : null;
      repository.failVwork(entity, run, code, upstream, clock.instant());
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, code, "vWork refresh did not complete. Check the connection and retry.");
    } catch (RuntimeException failure) {
      repository.failVwork(entity, run, "VWORK_SYNC_FAILED", null, clock.instant());
      throw new ApiFailure(HttpStatus.INTERNAL_SERVER_ERROR, "VWORK_SYNC_FAILED", "vWork refresh did not complete. Check history and retry.");
    }
  }

  /** Null asks for a full read: none yet, another Xero organisation, or the last full read is over a day old. */
  private Instant changedSince(UUID entity, TenantAccess access, Instant now) {
    if (cursors == null) return null;
    return cursors.find(entity, XeroSyncCursors.Kind.QUOTES)
        .filter(c -> access.tenantId().equals(c.tenantId()) && c.syncedTo() != null
            && c.fullAt() != null && c.fullAt().isAfter(now.minus(FULL_QUOTE_READ_EVERY)))
        .map(c -> c.syncedTo().minus(QUOTE_OVERLAP)).orElse(null);
  }

  private UUID run(UUID entity, String trigger, UUID actor, Supplier<TenantAccess> resolve) {
    UUID run = repository.begin(entity, trigger, actor, clock.instant());
    try {
      var access = resolve.get();
      Instant started = clock.instant();
      Instant since = changedSince(entity, access, started);
      var result = quotes.run(entity, resolve, since);
      repository.succeed(entity, run, access, result, clock.instant());
      if (cursors != null) cursors.synced(entity, XeroSyncCursors.Kind.QUOTES, access.tenantId(), started, since == null ? started : null);
      return run;
    } catch (ApiFailure failure) {
      Integer upstream = failure instanceof ProviderFailure p && p.upstreamStatus() >= 100 ? p.upstreamStatus() : null;
      repository.fail(entity, run, failure.code(), upstream, clock.instant());
      throw failure;
    } catch (RuntimeException failure) {
      repository.fail(entity, run, "GREEN_LINE_SYNC_FAILED", null, clock.instant());
      throw new ApiFailure(HttpStatus.INTERNAL_SERVER_ERROR, "GREEN_LINE_SYNC_FAILED", "Sync did not complete. Check history and retry.");
    }
  }
}
