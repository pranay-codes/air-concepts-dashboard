package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.vwork.DispatchSettings;
import com.airconcepts.dashboard.vwork.VworkClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@SecurityRequirement(name="bearerAuth")
@RequestMapping(value="/api/v1/entities/{entityId}",produces=MediaType.APPLICATION_JSON_VALUE)
public class DispatchSettingsController {
  private final DispatchSettings settings;
  private final CurrentUserResolver users;
  public DispatchSettingsController(DispatchSettings settings, CurrentUserResolver users) {
    this.settings=settings;
    this.users=users;
  }

  @GetMapping("/vwork-catalogue")
  @Operation(operationId="dispatchTemplates",summary="List available templates excluding those owned by another entity")
  public ResponseEntity<List<VworkClient.Template>> templates(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID entityId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(settings.catalogue(users.from(jwt),entityId));
  }

  @GetMapping("/vwork-workers")
  @Operation(operationId="dispatchWorkers",summary="List employee to vWork worker mappings for a Director")
  public ResponseEntity<List<DispatchSettings.Mapping>> workers(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID entityId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(settings.workers(users.from(jwt),entityId));
  }

  @GetMapping("/vwork-workers/available")
  @Operation(operationId="availableVworkWorkers",summary="List the vWork workers in the entity's groups for a Director to choose from")
  public ResponseEntity<List<VworkClient.Worker>> available(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID entityId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(settings.availableWorkers(users.from(jwt),entityId));
  }

  public record WorkerAssignment(UUID employeeId,String workerId) {}
  @PutMapping("/vwork-workers")
  @Operation(operationId="saveDispatchWorker",summary="Map one employee to a vWork ID or clear with null")
  public ResponseEntity<List<DispatchSettings.Mapping>> save(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID entityId,
      @RequestBody WorkerAssignment request) {
    var user=users.from(jwt);
    if (request.workerId()!=null) settings.requireAvailable(user,entityId,request.workerId());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
        settings.save(user,entityId,request.employeeId(),request.workerId()));
  }
}
