package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.scheduling.*;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController @SecurityRequirement(name="bearerAuth")
@RequestMapping(value="/api/v1/scheduling/contacts",produces=MediaType.APPLICATION_JSON_VALUE)
public class ScheduleContactsController {
  private final CurrentUserResolver users;private final ScheduleContactService contacts;
  public ScheduleContactsController(CurrentUserResolver users,ScheduleContactService contacts){this.users=users;this.contacts=contacts;}
  public record Resolve(@NotNull UUID entityId,@NotNull UUID contactId){}
  @GetMapping @Operation(operationId="searchScheduleContacts",summary="Search up to 20 same-entity Xero contacts; explicit read-only lookup")
  public ResponseEntity<List<ScheduleContactService.Option>> search(@AuthenticationPrincipal Jwt jwt,@RequestParam UUID entityId,@RequestParam String search){
    var user=users.from(jwt);SchedulePolicy.active(user);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(contacts.search(user,entityId,search));
  }
  @PostMapping("/resolve") @Operation(operationId="resolveScheduleContact",summary="Read and cache a selected same-entity contact's typed addresses and details; no provider mutation")
  public ResponseEntity<ScheduleContactService.Details> resolve(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Resolve body){
    var user=users.from(jwt);SchedulePolicy.active(user);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(contacts.resolve(user,body.entityId(),body.contactId()));
  }
}
