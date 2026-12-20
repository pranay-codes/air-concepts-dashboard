package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.staff.StaffRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/v1/permissions")
public class PermissionController {
  public record EffectiveModule(String id, String label, String group, ModulePermission level) {}
  public record User(UUID id, String displayName, Role role, boolean active, List<EffectiveModule> modules) {}
  public record Matrix(List<ModulePermissionService.Module> modules, List<User> users) {}
  public record Update(List<ModulePermissionService.Change> changes) {}
  private final CurrentUserResolver users;
  private final ModulePermissionService permissions;
  private final StaffRepository staff;

  public PermissionController(CurrentUserResolver users, ModulePermissionService permissions, StaffRepository staff) {
    this.users = users; this.permissions = permissions; this.staff = staff;
  }

  private List<EffectiveModule> modules(CurrentUser user) {
    return Stream.concat(Stream.of(ModulePermissionService.MY_WORK), ModulePermissionService.MODULES.stream()).map(module -> new EffectiveModule(
        module.id(), module.label(), module.group(), permissions.effective(user, module.id()))).toList();
  }

  @GetMapping("/modules")
  @Operation(operationId = "getEffectiveModules")
  public ResponseEntity<List<EffectiveModule>> effective(@AuthenticationPrincipal Jwt jwt) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(modules(user));
  }

  @GetMapping
  @Operation(operationId = "getPermissionMatrix")
  public ResponseEntity<Matrix> matrix(@AuthenticationPrincipal Jwt jwt) {
    users.from(jwt).requireRole(Role.DIRECTOR);
    var rows = staff.findAll().stream().filter(person -> person.role() != Role.ADMIN).map(person -> new User(person.id(), person.displayName(), person.role(),
        person.active(), modules(new CurrentUser(person.id().toString(), person.active() ? person.role() : null)))).toList();
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Matrix(ModulePermissionService.MODULES, rows));
  }

  @PutMapping
  @Operation(operationId = "updatePermissionMatrix")
  public ResponseEntity<Matrix> update(@AuthenticationPrincipal Jwt jwt, @RequestBody Update update) {
    permissions.change(users.from(jwt), update == null ? null : update.changes());
    return matrix(jwt);
  }
}
