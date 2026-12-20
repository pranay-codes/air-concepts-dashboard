package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkFailure;
import com.airconcepts.dashboard.vwork.VworkJobMatcher;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import com.airconcepts.dashboard.workitems.sync.VworkMirrorRepository;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Reads one job from vWork now and records it. Used by webhooks (the payload only names the job), by the Refresh action, and
 * by retries. The entity always comes from the job's vWork groups, never from the request.
 */
@Service
public class VworkJobRefresh {
  public enum Result { REFRESHED, UNMAPPED, OTHER_ENTITY, OTHER_ENVIRONMENT, DELETED, INVALID_ID }
  private final VworkConnectionService connections;
  private final VworkMirrorRepository groups;
  private final VworkJobIngest ingest;
  private final VworkJobRepository repository;
  private final Clock clock;
  public VworkJobRefresh(VworkConnectionService connections, VworkMirrorRepository groups, VworkJobIngest ingest,
      VworkJobRepository repository, Clock clock) {
    this.connections = connections; this.groups = groups; this.ingest = ingest; this.repository = repository; this.clock = clock;
  }

  /** @param expectedEntity the entity the caller is acting in, or null when the job alone decides (webhooks) */
  public Result refresh(UUID expectedEntity, String vworkJobId, VworkJobSink.Source source) {
    if (vworkJobId == null || !vworkJobId.matches("[A-Za-z0-9_-]{1,120}")) return Result.INVALID_ID;
    var access = connections.syncAccess();
    var readAt = clock.instant();
    try {
      var job = access.provider().job(access.credential(), vworkJobId);
      if (access.provider().ignores(job)) return Result.OTHER_ENVIRONMENT;
      var ownership = VworkJobMatcher.ownerOf(job.groupIds(), groups.groupOwners());
      if (ownership.owner() != VworkJobMatcher.Owner.OWNED) return Result.UNMAPPED;
      if (expectedEntity != null && !expectedEntity.equals(ownership.entity())) return Result.OTHER_ENTITY;
      ingest.observe(ownership.entity(), job, readAt, source);
      return Result.REFRESHED;
    } catch (VworkFailure failure) {
      connections.recordRateLimit(access, failure);
      if (failure.upstreamStatus() == 404) {
        Optional<UUID> entity = expectedEntity != null ? Optional.of(expectedEntity) : entityOf(vworkJobId);
        entity.ifPresent(id -> ingest.deleted(id, vworkJobId, readAt));
        return Result.DELETED;
      }
      throw failure;
    }
  }

  private Optional<UUID> entityOf(String vworkJobId) {
    return repository.entityOfJob(vworkJobId);
  }
}
