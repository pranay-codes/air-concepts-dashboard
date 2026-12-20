package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.vwork.VworkFailure;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Works through the webhook inbox (GL-VJ-09). Events for one job are coalesced into a single fresh read, so duplicates and
 * out-of-order events change nothing. A failed read is retried with backoff; after the limit the periodic reconciliation
 * still picks the job up, because vWork does not retry failed deliveries.
 */
@Service
public class VworkWebhookProcessor {
  private static final Logger log = LoggerFactory.getLogger(VworkWebhookProcessor.class);
  private final VworkWebhookInbox inbox;
  private final VworkJobRefresh refresh;
  private final Clock clock;
  public VworkWebhookProcessor(VworkWebhookInbox inbox, VworkJobRefresh refresh, Clock clock) {
    this.inbox = inbox; this.refresh = refresh; this.clock = clock;
  }

  /** @return the number of jobs refreshed */
  public int processDue(int limit) {
    var due = inbox.claim(limit, clock.instant().plus(Duration.ofMinutes(5)));
    var byJob = new LinkedHashMap<String, List<VworkWebhookInbox.Due>>();
    for (var event : due) byJob.computeIfAbsent(event.jobId(), job -> new ArrayList<>()).add(event);
    int refreshed = 0;
    for (Map.Entry<String, List<VworkWebhookInbox.Due>> entry : byJob.entrySet()) {
      var ids = entry.getValue().stream().map(VworkWebhookInbox.Due::id).toList();
      int attempts = entry.getValue().stream().mapToInt(VworkWebhookInbox.Due::attempts).max().orElse(1);
      try {
        var result = refresh.refresh(null, entry.getKey(), VworkJobSink.Source.WEBHOOK);
        if (result == VworkJobRefresh.Result.UNMAPPED || result == VworkJobRefresh.Result.OTHER_ENTITY
            || result == VworkJobRefresh.Result.OTHER_ENVIRONMENT || result == VworkJobRefresh.Result.INVALID_ID)
          inbox.ignored(ids, result.name());
        else { inbox.processed(ids); refreshed++; }
      } catch (VworkFailure | ApiFailure failure) {
        retry(ids, attempts, failure instanceof VworkFailure v ? v.code() : ((ApiFailure) failure).code());
      } catch (RuntimeException failure) {
        log.warn("vWork webhook processing deferred");
        retry(ids, attempts, "WEBHOOK_PROCESSING_FAILED");
      }
    }
    return refreshed;
  }

  private void retry(List<UUID> ids, int attempts, String code) {
    long minutes = Math.min(60, 1L << Math.min(attempts, 6));
    String safe = code != null && code.matches("[A-Z0-9_]{1,80}") ? code : "WEBHOOK_PROCESSING_FAILED";
    inbox.failed(ids, safe, clock.instant().plus(Duration.ofMinutes(minutes)).plusSeconds(ThreadLocalRandom.current().nextInt(0, 30)));
  }
}
