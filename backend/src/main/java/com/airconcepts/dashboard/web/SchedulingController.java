package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.scheduling.*;
import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.ModulePermissionService;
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
  private final CurrentUserResolver users; private final ScheduleService service; private final VworkSchedulePush push;
  private final com.airconcepts.dashboard.vwork.VworkConnectionService vwork;
  private final ModulePermissionService permissions;
  private final com.airconcepts.dashboard.servicerequests.QuotePreparationService preparations;
  private final ScheduledJobCreator jobs;
  public SchedulingController(CurrentUserResolver users,ScheduleService service,VworkSchedulePush push,com.airconcepts.dashboard.vwork.VworkConnectionService vwork,ModulePermissionService permissions,com.airconcepts.dashboard.servicerequests.QuotePreparationService preparations,ScheduledJobCreator jobs) {
    this.jobs=jobs; this.preparations=preparations; this.users=users; this.service=service; this.push=push; this.vwork=vwork; this.permissions=permissions;
  }
  /** DEF-004: a Standard User is never given the Xero quote ID. */
  private ScheduleEntry view(com.airconcepts.dashboard.security.CurrentUser user,ScheduleEntry entry) { return entry==null?null:entry.forRole(user.role()).forModules(permissions.effective(user,"quotes").allowsRead(),permissions.effective(user,"requests").allowsRead(),permissions.effective(user,"vwork_jobs").allowsRead()); }
  /** DEF-006: after the save has committed, send the job's first work period to vWork, then return the entry's current state. */
  private ScheduleEntry pushed(com.airconcepts.dashboard.security.CurrentUser user,ScheduleEntry entry) {
    if (entry==null || !"OPERATIONAL".equals(entry.kind())) return view(user,entry);
    push.push(entry.id(),UUID.fromString(user.subject()));
    return view(user,service.get(user,entry.id()));
  }
  /** FR-01: after a booking has committed, create its vWork job if it has none, then send the first day's time. */
  private ScheduleEntry booked(com.airconcepts.dashboard.security.CurrentUser user,ScheduleEntry entry) {
    // The save already authorised this new or edited period. Manual retries check edit access separately.
    if (entry!=null && entry.bookingId()!=null && entry.jobId()==null && "SCHEDULED".equals(entry.status()))
      jobs.create(entry.bookingId());
    return pushed(user,entry);
  }
  private com.airconcepts.dashboard.security.CurrentUser current(Jwt jwt) { var user=users.from(jwt); SchedulePolicy.active(user); return user; }
  private static <T> ResponseEntity<T> ok(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
  @GetMapping @Operation(operationId="getScheduleCalendar",summary="Read the local unified calendar; Auckland date boundaries, maximum 42 days")
  public ResponseEntity<ScheduleCalendar> calendar(@AuthenticationPrincipal Jwt jwt,@RequestParam LocalDate from,@RequestParam LocalDate to) { var user=current(jwt); var c=service.calendar(user,from,to); boolean quotes=permissions.effective(user,"quotes").allowsRead(),requests=permissions.effective(user,"requests").allowsRead(),jobs=permissions.effective(user,"vwork_jobs").allowsRead(); return ok(new ScheduleCalendar(c.entries().stream().map(e->e.forRole(user.role()).forModules(quotes,requests,jobs)).toList(),c.employees(),c.truncated(),c.serviceManagerEntityIds())); }
  @GetMapping("/choices") @Operation(operationId="getScheduleChoices",summary="Search local active jobs or same-entity quotes, 50 per page")
  public ResponseEntity<ScheduleChoices> choices(@AuthenticationPrincipal Jwt jwt,@RequestParam(required=false) UUID entityId,@RequestParam String type,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="1") int page) { var user=current(jwt); permissions.require(user,"QUOTES".equals(type)?"quotes":"vwork_jobs",false); return ok(service.choices(user,entityId,type,search,page)); }
  @GetMapping("/preparation-tasks") @Operation(operationId="getQuotePreparationTasks",summary="Read the current user's outstanding quote preparation tasks for My Work")
  public ResponseEntity<List<PreparationTask>> tasks(@AuthenticationPrincipal Jwt jwt) { var user=current(jwt); permissions.require(user,"quotes",false); permissions.require(user,"requests",false); return ok(service.tasks(user)); }
  @GetMapping("/assigned") @Operation(operationId="getAssignedScheduleEntries",summary="Read the open appointments and work periods assigned to the current user for My Work")
  public ResponseEntity<List<ScheduleEntry>> assigned(@AuthenticationPrincipal Jwt jwt) { var user=current(jwt); return ok(service.assigned(user).stream().map(e->view(user,e)).toList()); }
  @GetMapping("/{id}") @Operation(operationId="getScheduleEntry",summary="Read a local schedule entry")
  public ResponseEntity<ScheduleEntry> entry(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) { var user=current(jwt); return ok(view(user,service.get(user,id))); }
  @PutMapping("/{id}") @Operation(operationId="saveScheduleEntry",summary="Create with version -1 or update with current version; conflict acknowledgement is revalidated transactionally")
  public ResponseEntity<ScheduleSave> save(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ScheduleDraft body) { var user=current(jwt); var saved=service.save(user,id,body); return ok(saved.saved()?new ScheduleSave(true,booked(user,saved.entry()),saved.conflicts(),saved.acknowledgement()):saved); }
  @PostMapping("/{id}/vwork-job") @Operation(operationId="createScheduledVworkJob",summary="Create the vWork job of a saved breakdown or maintenance booking that has none; an unconfirmed earlier attempt is looked up first")
  public ResponseEntity<ScheduleEntry> vworkJob(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {
    var user=current(jwt);
    var booking=service.bookingToCreate(user,id);
    if (booking.isEmpty()) return ok(view(user,service.get(user,id)));
    jobs.create(booking.get());
    return ok(pushed(user,service.get(user,id)));
  }
  @PostMapping("/{id}/complete") @Operation(operationId="completeQuotingAppointment",summary="Complete visit and atomically create one quote preparation task")
  public ResponseEntity<ScheduleEntry> complete(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ScheduleAction body) {
    var user=current(jwt);
    // QP-02: capturing quote details on a request visit needs no Quotes access. A visit without a request still does.
    if (body.outcome() == null || ("QUOTE_NEEDED".equals(body.outcome()) && service.get(user,id).serviceRequestId() == null))
      permissions.require(user,"quotes",true);
    if (body.vworkTemplateRef()!=null && !body.vworkTemplateRef().isBlank()) {
      var entry=service.get(user,id);
      var templates=service.vworkTemplates(user,entry.entityId(),this::providerTemplates);
      if (templates.stream().noneMatch(t->t.id().equals(body.vworkTemplateRef().strip())))
        throw new ApiFailure(HttpStatus.BAD_REQUEST,"SCHEDULE_INVALID","Choose an available vWork job type.");
    }
    return ok(view(user,service.complete(user,id,body.version(),body.outcome(),body.findings(),Boolean.TRUE.equals(body.chargeable()),body.vworkTemplateRef(),body.quoteLines())));
  }
  @GetMapping("/{id}/quote-preparation") @Operation(operationId="getVisitQuotePreparation",summary="Read the quote details saved for a visit")
  public ResponseEntity<QuotePreparation> preparation(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) { var user=current(jwt); return ok(preparations.forVisit(user,id).forQuoteAccess(permissions.effective(user,"quotes").allowsRead())); }
  @PutMapping("/{id}/quote-preparation") @Operation(operationId="saveVisitQuotePreparation",summary="Save the quote details of a completed visit; never writes to Xero")
  public ResponseEntity<QuotePreparation> savePreparation(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody QuotePreparationSave body) { return ok(preparations.saveForVisit(current(jwt),id,body)); }
  @PostMapping("/{id}/quote") @Operation(operationId="linkAppointmentQuote",summary="Link a current same-entity quote and complete the preparation task")
  public ResponseEntity<ScheduleEntry> quote(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ScheduleAction body) { var user=current(jwt); return ok(view(user,service.linkQuote(user,id,body.version(),body.quoteItemId()))); }
  @PostMapping("/{id}/cancel") @Operation(operationId="cancelScheduleEntry",summary="Cancel the commitment and task; retain the operational job and history")
  public ResponseEntity<ScheduleEntry> cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ScheduleAction body) { var user=current(jwt); return ok(pushed(user,service.cancel(user,id,body.version()))); }
  @GetMapping("/vwork-templates") @Operation(operationId="listScheduleVworkTemplates",summary="List the entity's vWork templates offered as the job type when a visit needs a quote")
  public ResponseEntity<List<ScheduleVworkTemplate>> vworkTemplates(@AuthenticationPrincipal Jwt jwt,@RequestParam UUID entityId) {
    var user=current(jwt);
    return ok(service.vworkTemplates(user,entityId,this::providerTemplates));
  }
  private List<com.airconcepts.dashboard.vwork.VworkClient.Template> providerTemplates() {
    var access=vwork.syncAccess();
    try { return access.provider().templates(access.credential()); }
    catch (com.airconcepts.dashboard.vwork.VworkFailure failure) {
      vwork.recordRateLimit(access,failure);
      throw new ApiFailure(HttpStatus.BAD_GATEWAY,"VWORK_TEMPLATES_UNAVAILABLE","vWork templates could not be read. Try again later.");
    }
    catch (RuntimeException failure) {
      throw new ApiFailure(HttpStatus.BAD_GATEWAY,"VWORK_TEMPLATES_UNAVAILABLE","vWork templates could not be read. Try again later.");
    }
  }
}
