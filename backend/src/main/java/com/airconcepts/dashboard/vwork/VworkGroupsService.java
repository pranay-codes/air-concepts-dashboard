package com.airconcepts.dashboard.vwork;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** GL-COMPLETE-01: each vWork group belongs to at most one entity. */
@Service
public class VworkGroupsService {
  /** A vWork group and the entity it is mapped to, or null. */
  public record Available(String groupId, String name, UUID entityId) {}
  private final VworkGroupsRepository groups;
  private final GreenLineSettingsRepository settings;
  private final VworkConnectionService connections;
  public VworkGroupsService(VworkGroupsRepository groups, GreenLineSettingsRepository settings, VworkConnectionService connections) {
    this.groups = groups; this.settings = settings; this.connections = connections;
  }

  public List<VworkGroupsRepository.Group> get(CurrentUser user, UUID entity) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    if (entity == null || !settings.entityExists(entity)) throw unavailable();
    return groups.read(entity);
  }

  /** Reads groups from vWork for the Director's picker. Provider details never reach the response. */
  public List<Available> available(CurrentUser user) {
    user.requireRole(Role.DIRECTOR);
    var access = connections.systemAccess();
    List<VworkClient.Group> provider;
    try { provider = access.provider().groups(access.credential()); }
    catch (VworkFailure failure) {
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_GROUPS_UNAVAILABLE", "vWork groups could not be read. Try again later.");
    }
    var owners = groups.owners();
    return provider.stream().map(group -> new Available(group.id(), group.name(), owners.get(group.id()))).toList();
  }

  @Transactional
  public List<VworkGroupsRepository.Group> save(CurrentUser user, UUID entity, List<VworkGroupsRepository.Group> desired) {
    user.requireRole(Role.DIRECTOR);
    validate(desired);
    UUID actor;
    try { actor = UUID.fromString(user.subject()); }
    catch (IllegalArgumentException | NullPointerException invalid) { throw new AccessDeniedException("Director access is required."); }
    if (settings.lockActor(actor).filter(Role::fullAccess).isEmpty()) throw new AccessDeniedException("Director access is required.");
    groups.lockAssignments();
    if (entity == null || !settings.lockEntity(entity)) throw unavailable();
    groups.replace(entity, actor, desired);
    return groups.read(entity);
  }

  private static void validate(List<VworkGroupsRepository.Group> desired) {
    if (desired == null || desired.size() > 20) throw invalid();
    var ids = new HashSet<String>();
    for (var item : desired) {
      if (item == null || item.groupId() == null || !item.groupId().matches("[0-9]{1,32}") || !ids.add(item.groupId())
          || (item.name() != null && (item.name().length() > 160 || item.name().chars().anyMatch(Character::isISOControl))))
        throw invalid();
    }
  }
  private static ApiFailure invalid() { return new ApiFailure(HttpStatus.BAD_REQUEST, "VWORK_GROUPS_INVALID", "Choose up to 20 different vWork groups."); }
  private static ApiFailure unavailable() { return new ApiFailure(HttpStatus.NOT_FOUND, "ENTITY_UNAVAILABLE", "This entity is unavailable."); }
}
