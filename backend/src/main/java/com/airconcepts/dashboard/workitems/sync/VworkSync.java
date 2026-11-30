package com.airconcepts.dashboard.workitems.sync;

import com.airconcepts.dashboard.vwork.*;
import com.airconcepts.dashboard.web.ApiFailure;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Sequential, server-side read of vWork jobs. An entity with mapped vWork groups is read incrementally: one paged,
 * group-filtered request per run (GL-COMPLETE-03). Without mapped groups, linked jobs are read one by one as before.
 */
@Service
public class VworkSync {
  public record Result(int observed, int linked, int ignored) {}
  /** Re-read a little before the cursor, because provider updates can land out of order. */
  static final Duration OVERLAP = Duration.ofMinutes(5);
  static final Duration FIRST_RUN_LOOKBACK = Duration.ofDays(30);
  /** 25 pages of 200 jobs. A larger backlog needs review rather than an unbounded run. */
  static final int MAX_PAGES = 25;
  private final VworkMirrorRepository repository;
  private final VworkMirrorService mirror;
  private final Clock clock;
  public VworkSync(VworkMirrorRepository repository, VworkMirrorService mirror) { this(repository, mirror, Clock.systemUTC()); }
  @Autowired
  public VworkSync(VworkMirrorRepository repository, VworkMirrorService mirror, Clock clock) {
    this.repository = repository; this.mirror = mirror; this.clock = clock;
  }

  public Result run(UUID entity, Supplier<VworkConnectionService.Access> resolve) {
    var original = requireAccess(resolve.get(), null);
    var owners = repository.groupOwners();
    var groups = new TreeSet<String>();
    owners.forEach((group, owner) -> { if (entity.equals(owner)) groups.add(group); });
    return groups.isEmpty() ? runByJob(entity, resolve, original) : runByGroups(entity, resolve, original, owners, groups);
  }

  private Result runByGroups(UUID entity, Supplier<VworkConnectionService.Access> resolve, VworkConnectionService.Access original,
      Map<String, UUID> owners, Set<String> groups) {
    Instant started = clock.instant();
    Instant after = repository.cursor(entity).map(cursor -> cursor.minus(OVERLAP)).orElse(started.minus(FIRST_RUN_LOOKBACK));
    var seen = new HashSet<String>();
    List<VworkJobMatcher.OpenItem> unlinked = null;
    Set<String> linkedJobs = null;
    int observed = 0, linked = 0, ignored = 0, page = 1, totalPages;
    do {
      var current = requireAccess(resolve.get(), original);
      var result = current.provider().updatedSince(current.credential(), groups, after, page);
      requireAccess(resolve.get(), original);
      totalPages = result.totalPages();
      if (totalPages > MAX_PAGES) throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_SYNC_TOO_MANY_CHANGES",
          "Too many vWork job changes to read in one run. Ask an administrator to review the vWork sync.");
      for (var job : result.jobs()) {
        if (job == null || job.id() == null || !seen.add(job.id())) continue;
        var ownership = VworkJobMatcher.ownerOf(job.groupIds(), owners);
        if (ownership.owner() != VworkJobMatcher.Owner.OWNED || !entity.equals(ownership.entity())) { ignored++; continue; }
        var existing = repository.openItemForJob(entity, job.id());
        if (existing.isPresent()) {
          mirror.apply(entity, existing.get(), current.revision(), job);
          observed++;
          continue;
        }
        if (linkedJobs == null) linkedJobs = repository.linkedJobs();
        if (linkedJobs.contains(job.id())) { ignored++; continue; }
        if (unlinked == null) unlinked = new ArrayList<>(repository.unlinkedOpenItems(entity));
        var match = VworkJobMatcher.matchItem(job, unlinked);
        if (match.outcome() != VworkJobMatcher.Outcome.MATCH) { ignored++; continue; }
        mirror.apply(entity, match.itemId(), current.revision(), job);
        unlinked.removeIf(item -> item.id().equals(match.itemId()));
        linked++; observed++;
      }
      page++;
    } while (page <= totalPages);
    requireAccess(resolve.get(), original);
    repository.saveCursor(entity, started);
    return new Result(observed, linked, ignored);
  }

  private Result runByJob(UUID entity, Supplier<VworkConnectionService.Access> resolve, VworkConnectionService.Access original) {
    int observed = 0, linked = 0, ignored = 0;
    var candidates = new ArrayList<>(repository.candidates(entity));
    if (original.searchVerified()) candidates.addAll(repository.additionalTrackingCandidates(entity));
    for (var item : candidates) {
      var current = requireAccess(resolve.get(), original);
      if (item.jobId() != null) {
        var job = current.provider().job(current.credential(), item.jobId());
        requireAccess(resolve.get(), original);
        mirror.apply(entity, item.id(), current.revision(), job);
        observed++;
      } else {
        if (!current.searchVerified()) throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_SEARCH_UNVERIFIED",
            "vWork reference search needs verification before automatic linking.");
        var jobs = current.provider().findByReference(current.credential(), item.reference());
        requireAccess(resolve.get(), original);
        var match = VworkJobMatcher.match(entity, item.reference(), jobs, repository.templateOwners(), repository.linkedJobs());
        if (match.outcome() == VworkJobMatcher.Outcome.MATCH) {
          mirror.apply(entity, item.id(), current.revision(), match.job());
          linked++; observed++;
        } else if (match.outcome() == VworkJobMatcher.Outcome.NO_MATCH || match.outcome() == VworkJobMatcher.Outcome.OTHER_ENTITY
            || match.outcome() == VworkJobMatcher.Outcome.UNMAPPED_TEMPLATE) ignored++;
        else throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_LINK_UNVERIFIED", "The vWork job needs review before linking.");
      }
    }
    requireAccess(resolve.get(), original);
    return new Result(observed, linked, ignored);
  }

  private static VworkConnectionService.Access requireAccess(VworkConnectionService.Access current, VworkConnectionService.Access original) {
    if (current == null || current.revision() == null || current.credential() == null || current.provider() == null
        || (original != null && (!Objects.equals(original.revision(), current.revision()) || original.provider() != current.provider())))
      throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_CONNECTION_CHANGED", "The vWork connection changed. Retry sync.");
    return current;
  }
}
