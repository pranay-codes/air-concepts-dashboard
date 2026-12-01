package com.airconcepts.dashboard.audit;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.sql.Timestamp;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class ProviderAuditRecorderTest {
  @Test void audit04_fullQueueDoesNotEscapeToProviderCaller() throws Exception {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
    when(transactions.getTransaction(any())).thenAnswer(call -> { entered.countDown(); release.await(10, TimeUnit.SECONDS); return new SimpleTransactionStatus(); });
    var recorder = new ProviderAuditRecorder(jdbc, transactions, Clock.systemUTC(), 30);
    recorder.record("VWORK", "POST", "/jobs", 200, 1, null, null);
    if (!entered.await(5, TimeUnit.SECONDS)) throw new AssertionError("no audit worker");
    try {
      for (int i = 0; i < 1024; i++) recorder.record("VWORK", "POST", "/jobs", 200, 1, null, null);
      assertThatCode(() -> recorder.record("VWORK", "POST", "/jobs", 200, 1, null, null)).doesNotThrowAnyException();
    } finally { release.countDown(); recorder.shutdown(); }
  }
  @Test void audit04_slowDatabaseDoesNotBlockTheProviderThread() throws Exception {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
    when(transactions.getTransaction(any())).thenAnswer(call -> { entered.countDown(); release.await(5, TimeUnit.SECONDS); return new SimpleTransactionStatus(); });
    var recorder = new ProviderAuditRecorder(jdbc, transactions, Clock.systemUTC(), 30);
    long start = System.nanoTime();
    recorder.record("VWORK", "POST", "/jobs/clone.xml", 200, 1, null, null);
    assertThatCode(() -> { if ((System.nanoTime() - start) > TimeUnit.SECONDS.toNanos(3)) throw new AssertionError("audit blocked caller"); }).doesNotThrowAnyException();
    assertThatCode(() -> { if (!entered.await(3, TimeUnit.SECONDS)) throw new AssertionError("no audit worker"); }).doesNotThrowAnyException();
    release.countDown();
  }
  @Test void audit05_cleanupUsesConfiguredCutoffAndBoundedBatch() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    var recorder = new ProviderAuditRecorder(jdbc, transactions, Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC), 30);
    recorder.cleanup();
    verify(jdbc).update(contains("limit 10000"), eq(Timestamp.from(Instant.parse("2026-11-01T00:00:00Z"))));
  }

  @Test void audit05_retentionMustBePositive() {
    assertThatThrownBy(() -> new ProviderAuditRecorder(mock(JdbcTemplate.class), mock(PlatformTransactionManager.class), Clock.systemUTC(), 0))
        .isInstanceOf(IllegalArgumentException.class);
  }
  @Test void audit04_databaseFailureDoesNotEscapeToProviderCaller() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    when(jdbc.update(anyString(), any(Object[].class))).thenThrow(new IllegalStateException("private secret"));
    var recorder = new ProviderAuditRecorder(jdbc, transactions, Clock.systemUTC(), 30);
    assertThatCode(() -> recorder.record("VWORK", "POST", "/jobs/clone.xml", 500, 10L, null, null))
        .doesNotThrowAnyException();
  }
}
