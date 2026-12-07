package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkFailure;
import com.airconcepts.dashboard.vwork.VworkGroupsRepository;
import com.airconcepts.dashboard.vwork.VworkJobMatcher;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.xero.XeroAttachmentClient;
import com.airconcepts.dashboard.xero.XeroCallBudget;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import com.airconcepts.dashboard.xero.XeroScopes;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "dashboard.vwork-jobs.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class JobSheetDelivery {
  private static final int MAX_ATTEMPTS = 5;
  private final AtomicBoolean running = new AtomicBoolean();
  private final java.util.concurrent.ExecutorService executor =
      Executors.newSingleThreadExecutor(Thread.ofPlatform().name("vwork-job-sheet").daemon().factory());
  private final JobSheetRepository sheets;
  private final VworkGroupsRepository groups;
  private final VworkConnectionService vwork;
  private final XeroConnectionService xero;
  private final XeroAttachmentClient attachments;
  private final JobSheetPdf pdf;
  private final Clock clock;

  public JobSheetDelivery(JobSheetRepository sheets, VworkGroupsRepository groups,
      VworkConnectionService vwork, XeroConnectionService xero, XeroAttachmentClient attachments, JobSheetPdf pdf, Clock clock) {
    this.sheets = sheets;
    this.groups = groups;
    this.vwork = vwork;
    this.xero = xero;
    this.attachments = attachments;
    this.pdf = pdf;
    this.clock = clock;
  }

  @Scheduled(fixedDelay = 15000, initialDelay = 25000)
  public void tick() {
    if (executor.isShutdown() || !running.compareAndSet(false, true)) return;
    try {
      executor.execute(() -> {
        try {
          XeroCallBudget.inBackground(() -> sheets.claim(clock.instant().plus(Duration.ofMinutes(10))).ifPresent(this::deliver));
        } catch (RuntimeException failure) {
          LoggerFactory.getLogger(JobSheetDelivery.class).warn("vWork job sheet delivery deferred");
        } finally {
          running.set(false);
        }
      });
    } catch (java.util.concurrent.RejectedExecutionException stopping) {
      running.set(false);
    }
  }

  @PreDestroy
  void shutdown() { executor.shutdownNow(); }

  void deliver(JobSheetRepository.Delivery delivery) {
    boolean uncertain = delivery.uploadSize() != null;
    boolean uploading = false;
    try {
      var access = xero.systemAccess(delivery.entity());
      if (!delivery.entity().equals(access.entityId()) || !delivery.tenant().equals(access.tenantId())) {
        failed(delivery, false, "JOB_SHEET_XERO_ORGANISATION_CHANGED", null, null);
        return;
      }
      XeroScopes.require(access.grantedScopes(), XeroScopes.ATTACHMENTS_WRITE);
      String expectedName = "job-sheet-" + delivery.vworkJobId() + ".pdf";
      String name = expectedName;
      var existing = attachments.list(access, delivery.invoice());
      var match = existing.stream().filter(item -> expectedName.equalsIgnoreCase(item.fileName())).findFirst();
      if (match.isPresent()) {
        var item = match.get();
        if (uncertain && delivery.uploadSize().longValue() == item.size() && "application/pdf".equals(item.contentType())
            && digest(attachments.file(access, delivery.invoice(), item.id()).content()).equals(delivery.uploadSha256())) {
          sheets.attached(delivery, item.id());
          return;
        }
        if (!item.id().equals(delivery.attachmentId())) {
          failed(delivery, uncertain, "JOB_SHEET_FILENAME_IN_USE", null, null);
          return;
        }
        // Use the provider's exact spelling so replacement targets the verified existing filename.
        name = item.fileName();
      }
      uncertain = false;
      if (match.isEmpty() && existing.size() >= 10) {
        failed(delivery, false, "JOB_SHEET_XERO_ATTACHMENT_LIMIT", null, null);
        return;
      }

      var connection = vwork.syncAccess();
      byte[] bytes;
      try {
        var report = connection.provider().jobSheet(connection.credential(), delivery.vworkJobId(), groupIds ->
            delivery.entity().equals(VworkJobMatcher.ownerOf(groupIds, groups.owners()).entity()));
        bytes = pdf.render(report, clock.instant());
      } catch (VworkFailure failure) {
        vwork.recordRateLimit(connection, failure);
        failed(delivery, false, failure.code(), failure.upstreamStatus(), failure.retryAfterSeconds());
        return;
      }
      if (!sheets.startUpload(delivery, bytes.length, digest(bytes))) return;
      uploading = true;
      uncertain = true;
      sheets.attached(delivery, attachments.uploadPdf(access, delivery.invoice(), name, bytes));
    } catch (JobSheetPdf.TooLarge failure) {
      failed(delivery, false, "JOB_SHEET_TOO_LARGE", null, null);
    } catch (IOException failure) {
      failed(delivery, false, "JOB_SHEET_PDF_FAILED", null, null);
    } catch (ProviderFailure failure) {
      int status = failure.upstreamStatus();
      boolean unknown = uncertain && (!uploading || status == 0 || status >= 500 || (status >= 200 && status < 300));
      failed(delivery, unknown, failure.code(), status, failure.retryAfterSeconds());
    } catch (ApiFailure failure) {
      failed(delivery, uncertain && !uploading, failure.code(), null, null);
    } catch (RuntimeException failure) {
      failed(delivery, uncertain, "JOB_SHEET_DELIVERY_FAILED", uncertain ? 0 : null, null);
    }
  }

  static String digest(byte[] bytes) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
    catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable"); }
  }

  private void failed(JobSheetRepository.Delivery delivery, boolean uncertain, String code, Integer status, Integer retryAfter) {
    Instant next = null;
    boolean transientFailure = status != null
        && (status == 0 || status == 429 || status >= 500 || uncertain && status >= 200 && status < 300);
    if (transientFailure && delivery.attempt() < MAX_ATTEMPTS) {
      long delay = Math.max(60L << delivery.attempt(), retryAfter == null ? 0 : retryAfter.longValue());
      next = clock.instant().plusSeconds(delay + ThreadLocalRandom.current().nextInt(1, 30));
    }
    sheets.failed(delivery, uncertain, code, status, next);
  }
}
