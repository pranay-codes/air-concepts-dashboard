package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.time.BusinessTime;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** SR-FR-23, 29: who holds which open request, quote follow-up, job and invoice. Directors only; local data only. */
@Service
public class ServiceRequestWorkloadService {
  static final int TASK_LIMIT = 1000;
  private final ServiceRequestWorkloadRepository work;
  private final ServiceRequestRefresher refresher;
  private final EntityService entities;
  private final Clock clock;

  public ServiceRequestWorkloadService(ServiceRequestWorkloadRepository work, ServiceRequestRefresher refresher,
      EntityService entities, Clock clock) {
    this.work = work;
    this.refresher = refresher;
    this.entities = entities;
    this.clock = clock;
  }

  @Transactional
  public ServiceRequestWorkload get(CurrentUser user, UUID entity) {
    user.requireRole(Role.DIRECTOR);
    var scope = entity != null ? List.of(entities.get(user, entity).id())
        : entities.list(user).stream().map(Entity::id).toList();
    if (scope.isEmpty()) return new ServiceRequestWorkload(clock.instant(), List.of(), 0, 0, 0, List.of(), false);
    refresher.refreshEntities(scope);
    var found = work.items(scope, TASK_LIMIT + 1);
    var statuses = work.statusCounts(scope);
    var people = work.people();
    var today = BusinessTime.today(clock);

    var byOwner = new LinkedHashMap<Optional<UUID>, List<Owned>>();
    for (var item : found.stream().limit(TASK_LIMIT).toList()) {
      byOwner.computeIfAbsent(Optional.ofNullable(item.ownerId()), k -> new ArrayList<>()).add(new Owned(item.kind(), task(item, today)));
    }
    var rows = byOwner.entrySet().stream()
        .map(e -> workload(e.getKey().map(people::get).orElse(null), e.getValue()))
        // Unassigned work first, then whoever has the most overdue.
        .sorted(Comparator.<ServiceRequestPersonWorkload, Boolean>comparing(p -> p.person() != null)
            .thenComparing(ServiceRequestPersonWorkload::overdue, Comparator.reverseOrder())
            .thenComparing(p -> p.tasks().size(), Comparator.reverseOrder())
            .thenComparing(p -> p.person() == null ? "" : p.person().name(), String.CASE_INSENSITIVE_ORDER))
        .toList();
    var counts = Arrays.stream(ServiceRequestStatus.values()).filter(statuses::containsKey)
        .map(s -> new ServiceRequestStatusCount(s, statuses.get(s))).toList();
    return new ServiceRequestWorkload(clock.instant(), counts, counts.stream().mapToInt(ServiceRequestStatusCount::count).sum(),
        rows.stream().filter(p -> p.person() == null).mapToInt(p -> p.tasks().size()).sum(),
        rows.stream().mapToInt(ServiceRequestPersonWorkload::overdue).sum(), rows, found.size() > TASK_LIMIT);
  }

  private record Owned(ServiceRequestTaskKind kind, ServiceRequestTask task) {}

  private static ServiceRequestPersonWorkload workload(ServiceRequestPerson person, List<Owned> owned) {
    var tasks = owned.stream().map(Owned::task)
        .sorted(Comparator.comparing(ServiceRequestTask::overdue).reversed()
            .thenComparing(ServiceRequestTask::ageDays, Comparator.reverseOrder()))
        .toList();
    return new ServiceRequestPersonWorkload(person, count(owned, ServiceRequestTaskKind.REQUEST),
        count(owned, ServiceRequestTaskKind.QUOTE_FOLLOW_UP), count(owned, ServiceRequestTaskKind.JOB),
        count(owned, ServiceRequestTaskKind.INVOICE), (int) tasks.stream().filter(ServiceRequestTask::overdue).count(), tasks);
  }

  private static int count(List<Owned> owned, ServiceRequestTaskKind kind) {
    return (int) owned.stream().filter(o -> o.kind() == kind).count();
  }

  private static ServiceRequestTask task(ServiceRequestWorkloadRepository.Item item, LocalDate today) {
    int age = (int) Math.max(0, ChronoUnit.DAYS.between(BusinessTime.dateOf(item.since()), today));
    return new ServiceRequestTask(item.kind(), item.id(), item.entityId(), item.entityName(), item.label(), item.customerName(),
        item.action(), age, item.dueDay() != null && item.dueDay().isBefore(today), item.requestId(), item.requestReference(),
        item.externalId());
  }
}
