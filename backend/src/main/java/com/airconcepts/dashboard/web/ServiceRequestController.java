package com.airconcepts.dashboard.web;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.servicerequests.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** Service requests (SR-FR-01..30). Every call requires an active role; services check entity and action permissions. */
@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping(value = "/api/v1/service-requests", produces = MediaType.APPLICATION_JSON_VALUE)
public class ServiceRequestController {
  private final CurrentUserResolver users;
  private final ServiceRequestService requests;
  private final ServiceRequestSettingsService settings;
  private final ServiceRequestContactService contacts;
  private final ServiceRequestWorkloadService workload;
  private final ModulePermissionService permissions;
  private final ServiceRequestQuoteService draftQuotes;
  private final com.airconcepts.dashboard.servicerequests.QuotePreparationService preparations;

  public ServiceRequestController(CurrentUserResolver users, ServiceRequestService requests,
      ServiceRequestSettingsService settings, ServiceRequestContactService contacts, ServiceRequestWorkloadService workload,
      ModulePermissionService permissions, ServiceRequestQuoteService draftQuotes,
      com.airconcepts.dashboard.servicerequests.QuotePreparationService preparations) {
    this.draftQuotes = draftQuotes;
    this.preparations = preparations;
    this.users = users; this.requests = requests; this.settings = settings; this.contacts = contacts; this.workload = workload;
    this.permissions = permissions;
  }

  private CurrentUser current(Jwt jwt) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    return user;
  }

  private void requireRecordAccess(CurrentUser user, ServiceRequestRecordType type) {
    permissions.require(user, switch (type) {
      case APPOINTMENT -> "scheduling";
      case QUOTE -> "quotes";
      case JOB -> "vwork_jobs";
    }, false);
  }

  private boolean canRead(CurrentUser user, String module) {
    return permissions.effective(user, module).allowsRead();
  }

  private boolean canReadRecord(CurrentUser user, String type) {
    return switch (type) {
      case "REQUEST" -> true;
      case "APPOINTMENT" -> canRead(user, "scheduling");
      case "QUOTE" -> canRead(user, "quotes");
      case "JOB" -> canRead(user, "vwork_jobs");
      default -> false;
    };
  }

  private ServiceRequestDetail filtered(CurrentUser user, ServiceRequestDetail detail) {
    boolean scheduling = canRead(user, "scheduling");
    boolean quotes = canRead(user, "quotes");
    boolean jobs = canRead(user, "vwork_jobs");
    boolean invoices = canRead(user, "invoices");
    var appointments = scheduling ? detail.appointments().stream().map(a -> new ServiceRequestAppointment(
        a.id(), a.kind(), a.status(), a.startsAt(), a.endsAt(), a.responsible(), a.employeeNames(), a.outcome(),
        a.findings(), a.chargeable(), quotes ? a.quoteItemId() : null, jobs ? a.jobId() : null, a.syncStatus(),
        a.syncError(), a.jobType(), a.bookingId(), a.bookingStatus(), invoices ? a.invoice() : null)).toList() : List.<ServiceRequestAppointment>of();
    var visibleJobs = jobs ? detail.jobs().stream().map(j -> new ServiceRequestJob(j.id(), j.vworkJobId(), j.reference(),
        j.vworkStatus(), invoices ? j.invoicingStatus() : null, j.scheduled(), j.workerName(),
        invoices ? j.invoiceNumber() : null, invoices ? j.invoiceStatus() : null, invoices ? j.invoiceUrl() : null,
        invoices ? j.invoiceId() : null)).toList() : List.<ServiceRequestJob>of();
    return new ServiceRequestDetail(detail.summary(), detail.contactDetails(), detail.notes(), detail.source(),
        detail.equipmentNote(), detail.preferredDate(), detail.contact(), detail.closeReason(), detail.closingNote(),
        detail.closedAt(), appointments, quotes ? detail.quotes() : List.of(), visibleJobs, detail.customerHistory(),
        detail.capabilities(), detail.contactFields(), quotes ? draftQuotes.state(user, detail.summary().id()) : null,
        preparations.forRequest(user, detail.summary().id()).stream().map(p -> p.forQuoteAccess(quotes)).toList());
  }

  private static <T> ResponseEntity<T> ok(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }

  @GetMapping
  @Operation(operationId = "listServiceRequests", summary = "List service requests from local data, 50 per page")
  public ResponseEntity<ServiceRequestPage> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) UUID entityId,
      @RequestParam(defaultValue = "OPEN") ServiceRequestFilter filter, @RequestParam(required = false) ServiceRequestStatus status,
      @RequestParam(defaultValue = "") String search, @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "WAITING") ServiceRequestSort sort,
      @RequestParam(defaultValue = "DESC") ServiceRequestSortDirection direction) {
    return ok(requests.list(current(jwt), entityId, filter, status, search, page, sort, direction));
  }

  @GetMapping("/needs-me")
  @Operation(operationId = "getServiceRequestMyWork", summary = "Requests waiting on the current user")
  public ResponseEntity<ServiceRequestMyWork> myWork(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) UUID entityId) {
    var user = current(jwt);
    var work = requests.myWork(user, entityId);
    return ok(new ServiceRequestMyWork(work.items(), work.links().stream().filter(link -> canReadRecord(user, link.type().name())).toList(), work.truncated()));
  }

  @GetMapping("/choices")
  @Operation(operationId = "getServiceRequestChoices", summary = "Search records of one entity that are not on a request")
  public ResponseEntity<ServiceRequestChoices> choices(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID entityId,
      @RequestParam ServiceRequestRecordType type, @RequestParam(defaultValue = "") String search) {
    var user = current(jwt);
    requireRecordAccess(user, type);
    return ok(requests.choices(user, entityId, type, search));
  }

  @GetMapping("/duplicates")
  @Operation(operationId = "findServiceRequestDuplicates", summary = "Open requests with the same contact or site")
  public ResponseEntity<List<ServiceRequestDuplicate>> duplicates(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID entityId,
      @RequestParam(defaultValue = "") String siteAddress, @RequestParam(required = false) UUID contactId,
      @RequestParam(required = false) UUID excludeId) {
    return ok(requests.duplicates(current(jwt), entityId, siteAddress, contactId, excludeId));
  }

  @GetMapping("/record-link")
  @Operation(operationId = "getServiceRequestRecordLink", summary = "Find the request that holds a quote, job or appointment")
  public ResponseEntity<ServiceRequestRecordLink> recordLink(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID entityId,
      @RequestParam ServiceRequestRecordType type, @RequestParam String recordId) {
    var user = current(jwt);
    requireRecordAccess(user, type);
    return ok(requests.recordLink(user, entityId, type, recordId));
  }

  @GetMapping("/settings")
  @Operation(operationId = "getServiceRequestSettings", summary = "Read request settings and assignable staff for an entity")
  public ResponseEntity<ServiceRequestSettings> settings(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID entityId) {
    return ok(settings.get(current(jwt), entityId));
  }

  @PutMapping("/settings")
  @Operation(operationId = "updateServiceRequestSettings", summary = "Set the overdue threshold and Xero short code (Director)")
  public ResponseEntity<ServiceRequestSettings> saveSettings(@AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody ServiceRequestSettingsUpdate body) {
    return ok(settings.save(current(jwt), body));
  }

  @GetMapping("/workload")
  @Operation(operationId = "getServiceRequestWorkload", summary = "Who holds which task (Director)")
  public ResponseEntity<ServiceRequestWorkload> workload(@AuthenticationPrincipal Jwt jwt,
      @RequestParam(required = false) UUID entityId) {
    var user = current(jwt);
    user.requireRole(Role.DIRECTOR);
    return ok(workload.get(user, entityId));
  }

  @GetMapping("/{id}")
  @Operation(operationId = "getServiceRequest", summary = "Read a request with its linked records")
  public ResponseEntity<ServiceRequestDetail> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    var user = current(jwt);
    return ok(filtered(user, requests.get(user, id)));
  }

  @PutMapping("/{id}")
  @Operation(operationId = "saveServiceRequest", summary = "Create with version -1 or update with the current version")
  public ResponseEntity<ServiceRequestDetail> save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestDraft body) {
    var user = current(jwt);
    return ok(filtered(user, requests.save(user, id, body)));
  }

  @GetMapping("/{id}/timeline")
  @Operation(operationId = "getServiceRequestTimeline", summary = "Merged history of the request and its records")
  public ResponseEntity<ServiceRequestTimeline> timeline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    var user = current(jwt);
    var timeline = requests.timeline(user, id);
    return ok(new ServiceRequestTimeline(timeline.items().stream().filter(item -> canReadRecord(user, item.recordType())).toList(), timeline.truncated()));
  }

  @GetMapping("/{id}/deletion")
  @Operation(operationId = "checkServiceRequestDeletion", summary = "Whether a request can be deleted, and why not")
  public ResponseEntity<ServiceRequestDeletion> deletion(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return ok(requests.deletion(current(jwt), id));
  }

  @DeleteMapping("/{id}")
  @Operation(operationId = "deleteServiceRequest", summary = "Hide a request that has no linked work, keeping its history")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam int version) {
    requests.delete(current(jwt), id, version);
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }

  @PostMapping("/{id}/close")
  @Operation(operationId = "closeServiceRequest", summary = "Close with a reason and note")
  public ResponseEntity<ServiceRequestDetail> close(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestClose body) {
    var user = current(jwt);
    return ok(filtered(user, requests.close(user, id, body)));
  }

  @PostMapping("/{id}/reopen")
  @Operation(operationId = "reopenServiceRequest", summary = "Reopen a closed request")
  public ResponseEntity<ServiceRequestDetail> reopen(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestReopen body) {
    var user = current(jwt);
    return ok(filtered(user, requests.reopen(user, id, body)));
  }

  @PostMapping("/{id}/assignee")
  @Operation(operationId = "assignServiceRequest", summary = "Change who the request is with")
  public ResponseEntity<ServiceRequestDetail> assign(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestAssign body) {
    var user = current(jwt);
    return ok(filtered(user, requests.assign(user, id, body)));
  }

  @PostMapping("/{id}/links")
  @Operation(operationId = "linkServiceRequestRecord", summary = "Link a same-entity appointment, quote or job")
  public ResponseEntity<ServiceRequestDetail> link(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestLinkAction body) {
    var user = current(jwt);
    requireRecordAccess(user, body.type());
    return ok(filtered(user, requests.link(user, id, body)));
  }

  @PostMapping("/{id}/unlink")
  @Operation(operationId = "unlinkServiceRequestRecord", summary = "Remove a record from the request")
  public ResponseEntity<ServiceRequestDetail> unlink(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestLinkAction body) {
    var user = current(jwt);
    requireRecordAccess(user, body.type());
    return ok(filtered(user, requests.unlink(user, id, body)));
  }

  @PutMapping("/{id}/quote-preparations/{entryId}")
  @Operation(operationId = "saveServiceRequestQuotePreparation", summary = "Save a visit's quote details; never writes to Xero")
  public ResponseEntity<com.airconcepts.dashboard.scheduling.ScheduleViews.QuotePreparation> savePreparation(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID entryId,
      @Valid @RequestBody com.airconcepts.dashboard.scheduling.ScheduleViews.QuotePreparationSave body) {
    return ok(preparations.saveForRequest(current(jwt), id, entryId, body));
  }

  @PostMapping("/{id}/draft-quote")
  @Operation(operationId = "createServiceRequestDraftQuote", summary = "Create a draft Xero quote from the request")
  public ResponseEntity<ServiceRequestDetail> draftQuote(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestDraftQuoteCreate body) {
    var user = current(jwt);
    draftQuotes.create(user, id, body);
    return ok(filtered(user, requests.get(user, id)));
  }

  @PostMapping("/{id}/xero-contact")
  @Operation(operationId = "createServiceRequestXeroContact", summary = "Create the customer in Xero on demand, searching Xero first")
  public ResponseEntity<ServiceRequestContactResult> contact(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestContactCreate body) {
    return ok(contacts.create(current(jwt), id, body));
  }

  @PostMapping("/{id}/xero-contact/resolve")
  @Operation(operationId = "resolveServiceRequestXeroContact",
      summary = "After creating a request, link the matching Xero contact or create it; a Xero problem is reported, not raised")
  public ResponseEntity<ServiceRequestContactResult> resolveContact(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody(required = false) ServiceRequestContactResolve body) {
    return ok(contacts.resolveOnCreate(current(jwt), id, body == null ? null : body.billingAddress()));
  }
}
