package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.workitems.MyWorkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping(value = "/api/v1/work-items/my-work", produces = MediaType.APPLICATION_JSON_VALUE)
public class MyWorkController {
  private final CurrentUserResolver users;
  private final EntityService entities;
  private final MyWorkService work;
  private final ModulePermissionService permissions;
  public MyWorkController(CurrentUserResolver users, EntityService entities, MyWorkService work, ModulePermissionService permissions) {
    this.users = users; this.entities = entities; this.work = work; this.permissions = permissions;
  }
  @GetMapping
  @Operation(operationId = "getMyWork", summary = "Read the current user's work and attention queues")
  public ResponseEntity<MyWorkService.MyWork> get(@AuthenticationPrincipal Jwt jwt,
      @RequestParam(required = false) UUID entityId) {
    var user = users.from(jwt);
    user.requireRole(com.airconcepts.dashboard.security.Role.DIRECTOR,
        com.airconcepts.dashboard.security.Role.FINANCIAL_ADMIN, com.airconcepts.dashboard.security.Role.STANDARD_USER);
    if (entityId != null) entities.get(user, entityId);
    var source = work.get(user, entityId);
    boolean quotes = permissions.effective(user,"quotes").allowsRead();
    boolean jobs = permissions.effective(user,"vwork_jobs").allowsRead();
    boolean invoices = permissions.effective(user,"invoices").allowsRead();
    boolean requests = permissions.effective(user,"requests").allowsRead();
    var filtered = new MyWorkService.MyWork(
        quotes ? source.needsAction().stream().map(item -> item.forModules(jobs,requests)).toList() : java.util.List.of(),
        quotes ? source.waiting().stream().map(item -> item.forModules(jobs,requests)).toList() : java.util.List.of(),
        quotes ? source.needsAttention().stream().map(item -> item.forModules(jobs,requests)).toList() : java.util.List.of(),
        jobs && invoices ? source.vworkJobs().stream().map(job -> quotes ? job : job.withoutQuote()).toList() : java.util.List.of(),
        source.generatedAt(),source.truncated());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(filtered);
  }
}
