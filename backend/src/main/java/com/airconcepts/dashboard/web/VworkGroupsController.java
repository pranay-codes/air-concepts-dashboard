package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.vwork.VworkGroupsRepository.Group;
import com.airconcepts.dashboard.vwork.VworkGroupsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** GL-COMPLETE-01: vWork group to entity mapping. */
@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping(produces = MediaType.APPLICATION_JSON_VALUE)
public class VworkGroupsController {
  @Schema(name = "EntityVworkGroup", requiredProperties = {"groupId"})
  public record GroupResponse(String groupId, String name) {
    static GroupResponse from(Group item) { return new GroupResponse(item.groupId(), item.name()); }
  }
  @Schema(name = "EntityVworkGroupInput", requiredProperties = {"groupId"})
  public record GroupInput(@NotNull @Pattern(regexp = "[0-9]{1,32}") String groupId, @Size(max = 160) String name) {}
  @Schema(name = "EntityVworkGroupsRequest", requiredProperties = "groups")
  public record GroupsRequest(@NotNull @Size(max = 20) List<@NotNull @Valid GroupInput> groups) {}
  @Schema(name = "VworkGroup", requiredProperties = {"groupId", "name"})
  public record AvailableResponse(String groupId, String name, UUID entityId) {}

  private final VworkGroupsService groups;
  private final CurrentUserResolver users;
  public VworkGroupsController(VworkGroupsService groups, CurrentUserResolver users) { this.groups = groups; this.users = users; }

  @GetMapping("/api/v1/vwork/groups")
  @Operation(operationId = "listVworkGroups", summary = "Read vWork groups and their entity mapping (Director only)")
  public ResponseEntity<List<AvailableResponse>> available(@AuthenticationPrincipal Jwt jwt) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR);
    var items = groups.available(user).stream().map(item -> new AvailableResponse(item.groupId(), item.name(), item.entityId())).toList();
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(items);
  }

  @GetMapping("/api/v1/entities/{entityId}/vwork-groups")
  @Operation(operationId = "listEntityVworkGroups", summary = "Read the vWork groups mapped to an entity")
  public ResponseEntity<List<GroupResponse>> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    return response(groups.get(user, entityId));
  }

  @PutMapping("/api/v1/entities/{entityId}/vwork-groups")
  @Operation(operationId = "updateEntityVworkGroups", summary = "Replace the vWork groups mapped to an entity (Director only)")
  public ResponseEntity<List<GroupResponse>> update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId,
      @Valid @RequestBody GroupsRequest request) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR);
    var desired = request.groups().stream().map(item -> new Group(item.groupId(), item.name() == null ? null : item.name().strip())).toList();
    return response(groups.save(user, entityId, desired));
  }

  private static ResponseEntity<List<GroupResponse>> response(List<Group> items) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(items.stream().map(GroupResponse::from).toList());
  }
}
