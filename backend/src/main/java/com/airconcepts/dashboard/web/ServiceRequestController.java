package com.airconcepts.dashboard.web;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.Role;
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

  public ServiceRequestController(CurrentUserResolver users, ServiceRequestService requests,
      ServiceRequestSettingsService settings, ServiceRequestContactService contacts, ServiceRequestWorkloadService workload) {
    this.users = users; this.requests = requests; this.settings = settings; this.contacts = contacts; this.workload = workload;
  }

  private CurrentUser current(Jwt jwt) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    return user;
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
    return ok(requests.myWork(current(jwt), entityId));
  }

  @GetMapping("/choices")
  @Operation(operationId = "getServiceRequestChoices", summary = "Search records of one entity that are not on a request")
  public ResponseEntity<ServiceRequestChoices> choices(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID entityId,
      @RequestParam ServiceRequestRecordType type, @RequestParam(defaultValue = "") String search) {
    return ok(requests.choices(current(jwt), entityId, type, search));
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
    return ok(requests.recordLink(current(jwt), entityId, type, recordId));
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
    return ok(requests.get(current(jwt), id));
  }

  @PutMapping("/{id}")
  @Operation(operationId = "saveServiceRequest", summary = "Create with version -1 or update with the current version")
  public ResponseEntity<ServiceRequestDetail> save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestDraft body) {
    return ok(requests.save(current(jwt), id, body));
  }

  @GetMapping("/{id}/timeline")
  @Operation(operationId = "getServiceRequestTimeline", summary = "Merged history of the request and its records")
  public ResponseEntity<ServiceRequestTimeline> timeline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return ok(requests.timeline(current(jwt), id));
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
    return ok(requests.close(current(jwt), id, body));
  }

  @PostMapping("/{id}/reopen")
  @Operation(operationId = "reopenServiceRequest", summary = "Reopen a closed request")
  public ResponseEntity<ServiceRequestDetail> reopen(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestReopen body) {
    return ok(requests.reopen(current(jwt), id, body));
  }

  @PostMapping("/{id}/assignee")
  @Operation(operationId = "assignServiceRequest", summary = "Change who the request is with")
  public ResponseEntity<ServiceRequestDetail> assign(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestAssign body) {
    return ok(requests.assign(current(jwt), id, body));
  }

  @PostMapping("/{id}/links")
  @Operation(operationId = "linkServiceRequestRecord", summary = "Link a same-entity appointment, quote or job")
  public ResponseEntity<ServiceRequestDetail> link(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestLinkAction body) {
    return ok(requests.link(current(jwt), id, body));
  }

  @PostMapping("/{id}/unlink")
  @Operation(operationId = "unlinkServiceRequestRecord", summary = "Remove a record from the request")
  public ResponseEntity<ServiceRequestDetail> unlink(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestLinkAction body) {
    return ok(requests.unlink(current(jwt), id, body));
  }

  @PostMapping("/{id}/xero-contact")
  @Operation(operationId = "createServiceRequestXeroContact", summary = "Create the customer in Xero, on demand and only when enabled")
  public ResponseEntity<ServiceRequestContactResult> contact(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
      @Valid @RequestBody ServiceRequestContactCreate body) {
    return ok(contacts.create(current(jwt), id, body));
  }
}
