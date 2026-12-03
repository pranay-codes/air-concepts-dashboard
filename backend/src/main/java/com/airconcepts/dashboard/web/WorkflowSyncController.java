package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.sync.WorkflowSyncService;
import com.airconcepts.dashboard.sync.WorkflowSyncViews;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** GL-SYNC-10: the one way to sync an entity's workflows. */
@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping(value = "/api/v1/entities/{entityId}/sync", produces = MediaType.APPLICATION_JSON_VALUE)
public class WorkflowSyncController {
  private final WorkflowSyncService service;
  private final CurrentUserResolver users;
  public WorkflowSyncController(WorkflowSyncService service, CurrentUserResolver users) {
    this.service = service; this.users = users;
  }

  @GetMapping
  @Operation(operationId = "getWorkflowSync", summary = "Read the entity's sync progress and last successful sync")
  public ResponseEntity<WorkflowSyncViews.Status> status(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.status(active(jwt), entityId));
  }

  /** 202: the work continues after the response; read the status until it is no longer running. */
  @PostMapping
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(operationId = "startWorkflowSync", summary = "Start syncing the entity's workflows, or join the running sync")
  public ResponseEntity<WorkflowSyncViews.Status> start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId) {
    return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore())
        .body(service.start(active(jwt), entityId));
  }

  private CurrentUser active(Jwt jwt) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    return user;
  }
}
