package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.workitems.QuoteLifecycleService;
import com.airconcepts.dashboard.workitems.WorkItemReadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/v1/entities/{entityId}/work-items/{itemId}")
public class QuoteLifecycleController {
  private final CurrentUserResolver users;
  private final EntityService entities;
  private final QuoteLifecycleService lifecycle;
  private final ModulePermissionService permissions;

  public QuoteLifecycleController(CurrentUserResolver users, EntityService entities, QuoteLifecycleService lifecycle, ModulePermissionService permissions) {
    this.users = users; this.entities = entities; this.lifecycle = lifecycle; this.permissions = permissions;
  }

  @PostMapping("/archive")
  @Operation(operationId = "archiveQuote", summary = "Archive an expired quote in the dashboard")
  public ResponseEntity<WorkItemReadService.Detail> archive(@AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID entityId, @PathVariable UUID itemId, @Valid @RequestBody WorkItemController.VersionRequest request) {
    return change(jwt, entityId, itemId, request, true);
  }

  @PostMapping("/restore")
  @Operation(operationId = "restoreQuote", summary = "Restore an archived dashboard quote")
  public ResponseEntity<WorkItemReadService.Detail> restore(@AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID entityId, @PathVariable UUID itemId, @Valid @RequestBody WorkItemController.VersionRequest request) {
    return change(jwt, entityId, itemId, request, false);
  }

  private ResponseEntity<WorkItemReadService.Detail> change(Jwt jwt, UUID entity, UUID item,
      WorkItemController.VersionRequest request, boolean archive) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    entities.get(user, entity);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(WorkItemPermissionFilter.filter(permissions, user, lifecycle.setArchived(user, entity, item, request.version(), archive)));
  }
}
