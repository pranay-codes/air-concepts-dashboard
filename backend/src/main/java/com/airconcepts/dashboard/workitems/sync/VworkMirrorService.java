package com.airconcepts.dashboard.workitems.sync;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.vwork.VworkJobMatcher;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.StageMachine;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Links a vWork job that was found by the sync, not created by the dashboard, to its quote work item (GL-VJ-02). The
 * link ends the Service Jobs workflow at Job created; the job's later vWork status is kept on the vWork job, not here.
 */
@Service
public class VworkMirrorService {
  private final VworkMirrorRepository repository;
  private final Clock clock;
  public VworkMirrorService(VworkMirrorRepository repository, Clock clock) { this.repository = repository; this.clock = clock; }

  @Transactional
  public void apply(UUID entity, UUID itemId, String revision, VworkClient.Job job) {
    Objects.requireNonNull(job);
    if (job.id() == null || job.id().isBlank() || job.id().length() > 120 || job.status() == null) throw invalid();
    var item = repository.lock(entity, itemId, revision).orElseThrow(VworkMirrorService::changed);
    var before = item.state();
    // An item that already has its job has nothing further to record here.
    if (item.jobId() != null) {
      if (item.jobId().equals(job.id())) return;
      throw changed();
    }
    if (item.reference() == null || !VworkJobMatcher.referenceMatches(item.reference(), job)
        || !ownedBy(entity, job) || repository.jobLinkedElsewhere(itemId, job.id())) throw invalid();
    if (repository.hasUnresolvedOperation(entity, itemId))
      throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_SYNC_OPERATION_IN_PROGRESS", "Resolve the existing operation before syncing this job.");
    StageMachine.Result linked;
    try { linked = StageMachine.apply(before, new StageMachine.LinkJob(), item.settings()); }
    catch (IllegalArgumentException invalid) { throw changed(); }
    var now = clock.instant();
    try {
      if (repository.link(entity, itemId, job, linked.state(), item.version(), now) != 1) throw changed();
    } catch (DuplicateKeyException duplicate) { throw invalid(); }
    var toJob = new VworkMirrorRepository.JobSnapshot(job.status().name(), job.workerName(), job.plannedStart(), job.completedAt());
    repository.audit(entity, itemId, linked.event(), before, linked.state(), null, toJob);
  }
  /**
   * GL-COMPLETE-02: once any group is mapped, only group ownership attributes a job to an entity, because templates are
   * shared across groups. The template check remains only until a Director maps groups.
   */
  private boolean ownedBy(UUID entity, VworkClient.Job job) {
    var owners = repository.groupOwners();
    if (owners.isEmpty()) return repository.templateBelongsTo(entity, job.templateId());
    var ownership = VworkJobMatcher.ownerOf(job.groupIds(), owners);
    return ownership.owner() == VworkJobMatcher.Owner.OWNED && entity.equals(ownership.entity());
  }
  private static ApiFailure changed() { return new ApiFailure(HttpStatus.CONFLICT, "VWORK_SYNC_CHANGED", "The job or connection changed. Retry sync."); }
  private static ApiFailure invalid() { return new ApiFailure(HttpStatus.CONFLICT, "VWORK_LINK_UNVERIFIED", "The vWork job cannot be safely linked to this entity."); }
}
