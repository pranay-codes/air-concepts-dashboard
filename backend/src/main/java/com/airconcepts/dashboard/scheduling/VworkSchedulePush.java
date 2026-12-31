package com.airconcepts.dashboard.scheduling;

import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkFailure;
import com.airconcepts.dashboard.vwork.VworkGroupsRepository;
import com.airconcepts.dashboard.vwork.VworkJobMatcher;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * DEF-006: after an operational work period is saved or cancelled, sends the planned start and duration of the job's earliest
 * active period to its vWork job. Runs after the schedule transaction has committed, outside any transaction while vWork is
 * called; a failure is recorded on the period and never undoes the dashboard save. Only an unambiguous, mapped first-period worker can be dispatched.
 */
@Service
public class VworkSchedulePush {
  private static final Logger log = LoggerFactory.getLogger(VworkSchedulePush.class);
  private final ScheduleRepository repo;
  private final VworkConnectionService connections;
  private final VworkGroupsRepository groups;
  private final TransactionTemplate tx;
  public VworkSchedulePush(ScheduleRepository repo, VworkConnectionService connections, VworkGroupsRepository groups, TransactionTemplate tx) {
    this.repo = repo; this.connections = connections; this.groups = groups; this.tx = tx;
  }

  /** Pushes the job of the given entry, if it is an operational work period. The actor is recorded on a failure event. */
  public void push(UUID entryId, UUID actor) {
    UUID job = repo.jobOf(entryId).orElse(null);
    if (job == null) return;
    var target = repo.pushTarget(job).orElse(null);
    if (target == null) return;
    String error = send(target);
    tx.executeWithoutResult(status -> {
      var before = repo.find(target.entryId()).orElse(null);
      repo.syncResult(job, target, error == null ? "SYNCED" : "FAILED", error);
      var after = repo.find(target.entryId()).orElse(null);
      if (error != null && before != null && after != null) repo.event(target.entryId(), actor, "SYNC_FAILED", before, after, null);
    });
  }

  private String send(ScheduleRepository.PushTarget target) {
    if (target.jobClosed()) return "VWORK_JOB_CLOSED";
    VworkConnectionService.Access access = null;
    try {
      access = connections.syncAccess();
      var remote = access.provider().job(access.credential(), target.vworkJobId());
      var owners = groups.owners();
      if (!target.entityId().equals(VworkJobMatcher.ownerOf(remote.groupIds(), owners).entity()))
        return "VWORK_JOB_OWNERSHIP_CHANGED";
      if (access.provider().ignores(remote)) return "VWORK_JOB_OTHER_ENVIRONMENT";
      long seconds = Duration.between(target.startsAt(), target.endsAt()).toSeconds();
      if (target.employeeCount()!=1 || target.workerId()==null) {
        // Keep the existing time sync without replacing a dispatcher-selected worker.
        access.provider().updatePlannedTime(access.credential(), target.vworkJobId(), target.startsAt(), seconds);
        return target.employeeCount()>1 ? "VWORK_MULTIPLE_WORKERS" : "VWORK_WORKER_REQUIRED";
      }
      for (String group : remote.groupIds()) {
        if (target.entityId().equals(owners.get(group)) && access.provider().workerInGroup(access.credential(), group, target.workerId())) {
          access.provider().assignPeriod(access.credential(),target.vworkJobId(),target.startsAt(),seconds,target.workerId());
          return null;
        }
      }
      access.provider().updatePlannedTime(access.credential(), target.vworkJobId(), target.startsAt(), seconds);
      return "VWORK_WORKER_GROUP";
    } catch (VworkFailure failure) {
      if ("VWORK_WORKER_UNCONFIRMED".equals(failure.code())) return failure.code();
      connections.recordRateLimit(access, failure);
      return failure.upstreamStatus() >= 400 && failure.upstreamStatus() < 500 ? "VWORK_SCHEDULE_REJECTED" : "VWORK_UNAVAILABLE";
    } catch (RuntimeException failure) {
      log.warn("vWork planned time not sent for a work period");
      return "VWORK_UNAVAILABLE";
    }
  }
}
