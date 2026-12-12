package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.scheduling.*;
import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@SecurityRequirement(name="bearerAuth")
@RequestMapping(value="/api/v1/scheduling",produces=MediaType.APPLICATION_JSON_VALUE)
public class SchedulingController {
  private final CurrentUserResolver users; private final ScheduleService service;
  public SchedulingController(CurrentUserResolver users,ScheduleService service) { this.users=users; this.service=service; }
  private com.airconcepts.dashboard.security.CurrentUser current(Jwt jwt) { var user=users.from(jwt); SchedulePolicy.active(user); return user; }
  private static <T> ResponseEntity<T> ok(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
  @GetMapping @Operation(operationId="getScheduleCalendar",summary="Read the local unified calendar; Auckland date boundaries, maximum 42 days")
  public ResponseEntity<ScheduleCalendar> calendar(@AuthenticationPrincipal Jwt jwt,@RequestParam LocalDate from,@RequestParam LocalDate to) { return ok(service.calendar(current(jwt),from,to)); }
  @GetMapping("/choices") @Operation(operationId="getScheduleChoices",summary="Search local active jobs or same-entity quotes, 50 per page")
  public ResponseEntity<ScheduleChoices> choices(@AuthenticationPrincipal Jwt jwt,@RequestParam(required=false) UUID entityId,@RequestParam String type,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="1") int page) { return ok(service.choices(current(jwt),entityId,type,search,page)); }
  @GetMapping("/preparation-tasks") @Operation(operationId="getQuotePreparationTasks",summary="Read the current user's outstanding quote preparation tasks for My Work")
  public ResponseEntity<List<PreparationTask>> tasks(@AuthenticationPrincipal Jwt jwt) { return ok(service.tasks(current(jwt))); }
  @GetMapping("/assigned") @Operation(operationId="getAssignedScheduleEntries",summary="Read the open appointments and work periods assigned to the current user for My Work")
  public ResponseEntity<List<ScheduleEntry>> assigned(@AuthenticationPrincipal Jwt jwt) { return ok(service.assigned(current(jwt))); }
  @GetMapping("/{id}") @Operation(operationId="getScheduleEntry",summary="Read a local schedule entry")
  public ResponseEntity<ScheduleEntry> entry(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) { return ok(service.get(current(jwt),id)); }
  @PutMapping("/{id}") @Operation(operationId="saveScheduleEntry",summary="Create with version -1 or update with current version; conflict acknowledgement is revalidated transactionally")
  public ResponseEntity<ScheduleSave> save(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ScheduleDraft body) { return ok(service.save(current(jwt),id,body)); }
  @PostMapping("/{id}/complete") @Operation(operationId="completeQuotingAppointment",summary="Complete visit and atomically create one quote preparation task")
  public ResponseEntity<ScheduleEntry> complete(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ScheduleAction body) { return ok(service.complete(current(jwt),id,body.version(),body.outcome(),body.findings(),Boolean.TRUE.equals(body.chargeable()))); }
  @PostMapping("/{id}/quote") @Operation(operationId="linkAppointmentQuote",summary="Link a current same-entity quote and complete the preparation task")
  public ResponseEntity<ScheduleEntry> quote(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ScheduleAction body) { return ok(service.linkQuote(current(jwt),id,body.version(),body.quoteItemId())); }
  @PostMapping("/{id}/cancel") @Operation(operationId="cancelScheduleEntry",summary="Cancel the commitment and task; retain the operational job and history")
  public ResponseEntity<ScheduleEntry> cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ScheduleAction body) { return ok(service.cancel(current(jwt),id,body.version())); }
}
