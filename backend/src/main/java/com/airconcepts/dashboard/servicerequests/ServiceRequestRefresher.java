package com.airconcepts.dashboard.servicerequests;

import com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestCloseReason;
import com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestFlag;
import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.time.WorkingDays;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recalculates open requests from local records. It makes no provider call and is safe to repeat. Callers run it after
 * changing a linked record, after a sync, and before reading, so a stored status is never older than what is shown.
 */
@Service
public class ServiceRequestRefresher {
  static final String PAID_NOTE = "Closed automatically because the invoice is paid.";
  private final ServiceRequestRepository repo;
  private final Clock clock;

  public ServiceRequestRefresher(ServiceRequestRepository repo, Clock clock) {
    this.repo = repo;
    this.clock = clock;
  }

  @Transactional
  public void refresh(List<UUID> requests) {
    if (requests.isEmpty()) return;
    var entities = repo.entitiesOf(requests);
    if (entities.isEmpty()) return;
    prepare(entities);
    apply(repo.lockOpen(requests));
  }

  @Transactional
  public void refreshEntities(List<UUID> entities) {
    if (entities.isEmpty()) return;
    prepare(entities);
    apply(repo.lockOpenIn(entities));
  }

  private void prepare(List<UUID> entities) {
    repo.inherit(entities);
    repo.markExpiredQuotes(entities, BusinessTime.today(clock));
  }

  private void apply(List<ServiceRequestRepository.State> states) {
    if (states.isEmpty()) return;
    var ids = states.stream().map(ServiceRequestRepository.State::id).toList();
    var visits = repo.visits(ids);
    var quotes = repo.quoteBranches(ids);
    var jobs = repo.jobBranches(ids);
    var active = repo.activeStaff();
    var teams = new HashMap<UUID, ServiceRequestRepository.Team>();
    var now = clock.instant();
    LocalDate today = BusinessTime.today(clock);
    var workingDays = new WorkingDays(Set.of());
    for (var state : states) {
      var team = teams.computeIfAbsent(state.entityId(), repo::team);
      var result = ServiceRequestDerivation.derive(new ServiceRequestDerivation.Input(
          visits.getOrDefault(state.id(), List.of()), quotes.getOrDefault(state.id(), List.of()),
          jobs.getOrDefault(state.id(), List.of()),
          new ServiceRequestDerivation.People(state.ownerId(), team.serviceManagerId(), team.financialAdminId(), active), today));
      if (result.paidAndFinished() && !state.autoCloseDisabled()) {
        repo.close(state.id(), ServiceRequestCloseReason.PAID, PAID_NOTE, now);
        repo.event(state.entityId(), state.id(), null, "CLOSED", Map.of("status", state.status()), Map.of("reason", "PAID"));
        continue;
      }
      String status = result.status().name();
      String action = result.action().name();
      var attention = result.flags().stream().map(Enum::name).collect(Collectors.toSet());
      // A chosen assignee replaces the workflow holder only for the step it was chosen on.
      UUID holder = result.actionOwnerId();
      if (state.assigneeOverrideId() != null) {
        boolean holds = (status + ":" + action).equals(state.assigneeOverrideStep()) && active.contains(state.assigneeOverrideId());
        if (holds) {
          holder = state.assigneeOverrideId();
          if (state.ownerId() != null && active.contains(state.ownerId())) attention.remove(ServiceRequestFlag.UNASSIGNED.name());
        } else {
          repo.clearAssignee(state.id());
        }
      }
      boolean moved = !status.equals(state.status());
      var entered = moved ? now : state.statusEnteredAt();
      var overdueAfter = workingDays.addWorkingDays(BusinessTime.dateOf(entered), team.overdueWorkingDays());
      if (!moved && action.equals(state.nextAction()) && Objects.equals(holder, state.actionOwnerId())
          && attention.equals(state.attention()) && result.otherQuotes() == state.otherQuotes()
          && result.otherJobs() == state.otherJobs() && overdueAfter.equals(state.overdueAfter())) continue;
      repo.applyDerived(state.id(), status, action, holder, attention, result.otherQuotes(),
          result.otherJobs(), entered, overdueAfter);
      if (moved) {
        repo.event(state.entityId(), state.id(), null, "STATUS_CHANGED", Map.of("status", state.status()), Map.of("status", status));
      }
    }
  }
}
