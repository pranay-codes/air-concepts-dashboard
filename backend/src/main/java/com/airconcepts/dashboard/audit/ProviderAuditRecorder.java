package com.airconcepts.dashboard.audit;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Best-effort diagnostic storage. Provider calls must never fail because this component failed. */
@Service
public class ProviderAuditRecorder {
  private static final Logger LOG = LoggerFactory.getLogger(ProviderAuditRecorder.class);
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final int retentionDays;
  private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
      new ArrayBlockingQueue<>(1024), task -> { var thread = new Thread(task, "provider-audit"); thread.setDaemon(true); return thread; });

  public ProviderAuditRecorder(JdbcTemplate jdbc, PlatformTransactionManager manager, Clock clock,
      @Value("${dashboard.provider-audit.retention-days:30}") int retentionDays) {
    if (retentionDays < 1 || retentionDays > 3650) throw new IllegalArgumentException("Invalid audit retention");
    this.jdbc = jdbc; this.clock = clock; this.retentionDays = retentionDays;
    this.tx = new TransactionTemplate(manager);
    tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  public void record(String provider, String method, String operation, Integer status, long elapsed,
      String requestBody, String responseBody) {
    record(provider, method, operation, status, elapsed, requestBody, responseBody, null, null);
  }

  public void record(String provider, String method, String operation, Integer status, long elapsed,
      String requestBody, String responseBody, String rateLimitProblem, Integer dayLimitRemaining) {
    try {
      worker.execute(() -> {
        try {
          tx.executeWithoutResult(ignored -> jdbc.update("insert into public.provider_api_audit "
              + "(provider,method,operation,status,duration_ms,request_body,response_body,rate_limit_problem,day_limit_remaining) "
              + "values (?,?,?,?,?,?,?,?,?)",
              provider, method, operation, status, Math.max(0, elapsed), requestBody, responseBody, rateLimitProblem, dayLimitRemaining));
        } catch (RuntimeException failure) { LOG.warn("Provider audit recording failed"); }
      });
    } catch (RejectedExecutionException failure) { LOG.warn("Provider audit queue full or stopped"); }
  }

  @PreDestroy public void shutdown() {
    worker.shutdown();
    try { worker.awaitTermination(5, TimeUnit.SECONDS); }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
  }

  @Scheduled(initialDelayString = "${dashboard.provider-audit.cleanup-interval-ms:300000}",
      fixedDelayString = "${dashboard.provider-audit.cleanup-interval-ms:300000}")
  public void cleanup() {
    try {
      tx.executeWithoutResult(ignored -> jdbc.update("delete from public.provider_api_audit where id in "
          + "(select id from public.provider_api_audit where created_at < ? order by created_at limit 10000)",
          Timestamp.from(clock.instant().minus(java.time.Duration.ofDays(retentionDays)))));
    } catch (RuntimeException failure) { LOG.warn("Provider audit cleanup failed"); }
  }
}
