package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.vwork.VworkJobTypeTemplatesService;
import com.airconcepts.dashboard.vwork.VworkJobTypeTemplatesService.Choice;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping(value = "/api/v1/entities/{entityId}/vwork-job-type-templates", produces = MediaType.APPLICATION_JSON_VALUE)
public class VworkJobTypeTemplatesController {
  /** A missing value means no template is chosen for that job type. */
  @Schema(name = "VworkJobTypeTemplates")
  public record Templates(@Pattern(regexp = "[0-9]{1,32}") String breakdownTemplateRef,
      @Pattern(regexp = "[0-9]{1,32}") String maintenanceTemplateRef) {}
  private final VworkJobTypeTemplatesService templates;
  private final CurrentUserResolver users;
  private final com.airconcepts.dashboard.vwork.DispatchSettings dispatch;
  public VworkJobTypeTemplatesController(VworkJobTypeTemplatesService templates, CurrentUserResolver users, com.airconcepts.dashboard.vwork.DispatchSettings dispatch) {
    this.dispatch = dispatch;
    this.templates = templates; this.users = users;
  }

  @GetMapping
  @Operation(operationId = "getVworkJobTypeTemplates", summary = "Read the vWork templates used for breakdown and maintenance bookings")
  public ResponseEntity<Templates> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId) {
    return response(templates.get(users.from(jwt), entityId));
  }

  @PutMapping
  @Operation(operationId = "updateVworkJobTypeTemplates", summary = "Choose the vWork templates for breakdown and maintenance bookings (Director only)")
  public ResponseEntity<Templates> update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId, @Valid @RequestBody Templates request) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR);
    var choice = new Choice(request.breakdownTemplateRef(), request.maintenanceTemplateRef());
    var catalogue = !templates.needsCatalogue(user,entityId,choice) ? java.util.Set.<String>of()
        : dispatch.catalogue(user,entityId).stream().map(t -> t.id()).collect(java.util.stream.Collectors.toSet());
    return response(templates.save(user,entityId,choice,catalogue));
  }

  private static ResponseEntity<Templates> response(Choice choice) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Templates(choice.breakdown(), choice.maintenance()));
  }
}
