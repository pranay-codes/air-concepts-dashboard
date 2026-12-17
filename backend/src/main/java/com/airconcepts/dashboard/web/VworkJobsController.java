package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.vworkjobs.*;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** The vWork Jobs page API (GL-VJ-03 to GL-VJ-07). Every call is scoped to one entity the caller may use. */
@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping(value = "/api/v1/entities/{entityId}/vwork-jobs", produces = MediaType.APPLICATION_JSON_VALUE)
public class VworkJobsController {
  private static final String ID = "[A-Za-z0-9_-]{1,120}";
  @Schema(name = "VworkJobVersionRequest")
  public record VersionRequest(@NotNull @Min(0) Integer version) {
    @JsonAnySetter public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unsupported field"); }
  }
  @Schema(name = "VworkJobReasonRequest")
  public record ReasonRequest(@NotNull @Min(0) Integer version,
      @jakarta.validation.constraints.NotBlank @Size(max = 500) @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 500) String reason) {
    @JsonAnySetter public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unsupported field"); }
  }
  @Schema(name = "VworkJobLinkRequest")
  public record LinkRequest(@NotNull @Min(0) Integer version, @NotNull UUID invoiceId) {
    @JsonAnySetter public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unsupported field"); }
  }
  @Schema(name = "VworkJobQuoteLinkRequest")
  public record QuoteLinkRequest(@NotNull @Min(0) Integer version, @NotNull UUID workItemId) {
    @JsonAnySetter public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unsupported field"); }
  }
  @Schema(name = "VworkJobAssignRequest")
  public record AssignRequest(@NotNull @Min(0) Integer version, UUID ownerId) {
    @JsonAnySetter public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unsupported field"); }
  }
  @Schema(name = "VworkJobMarkRequest")
  public record MarkRequest(@NotNull @Size(min = 1, max = 100) List<@NotNull @Size(min = 1, max = 120) String> jobIds) {
    @JsonAnySetter public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unsupported field"); }
  }
  @Schema(name = "VworkJobReviewRequest")
  public record ReviewRequest(VworkJobInvoiceService.Billing billing) {}
  @Schema(name = "VworkJobCreateInvoiceRequest")
  public record CreateInvoiceRequest(@NotNull @Min(0) Integer version, @NotNull @Size(min = 64, max = 64) String fingerprint,
      VworkJobInvoiceService.Billing billing) {}
  private final CurrentUserResolver users;
  private final EntityService entities;
  private final VworkJobQueries queries;
  private final VworkJobActions actions;
  private final VworkJobInvoiceService invoices;
  private final MarkInvoicedService marking;
  private final JobSheetRepository sheets;
  private final ModulePermissionService permissions;
  public VworkJobsController(CurrentUserResolver users, EntityService entities, VworkJobQueries queries, VworkJobActions actions,
      VworkJobInvoiceService invoices, MarkInvoicedService marking, JobSheetRepository sheets, ModulePermissionService permissions) {
    this.users = users; this.entities = entities; this.queries = queries; this.actions = actions; this.invoices = invoices; this.marking = marking; this.sheets = sheets; this.permissions = permissions;
  }

  private CurrentUser active(Jwt jwt, UUID entity) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    entities.get(user, entity);
    return user;
  }
  private CurrentUser finance(Jwt jwt, UUID entity) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN);
    entities.get(user, entity);
    return user;
  }
  private static String id(String value) {
    if (value == null || !value.matches(ID)) throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_VWORK_JOB", "The vWork job is not valid.");
    return value;
  }
  private ResponseEntity<VworkJobViews.Detail> detail(CurrentUser user, UUID entity, String job) {
    var source = queries.detail(user, entity, job);
    boolean quotes = permissions.effective(user, "quotes").allowsRead();
    boolean invoices = permissions.effective(user, "invoices").allowsRead();
    if (quotes && invoices) return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(source);
    var filtered = new VworkJobViews.Detail(source.job().forModules(quotes, invoices),
        quotes && invoices ? source.events() : List.of(), invoices ? source.notes() : List.of(),
        invoices ? source.jobSheet() : null);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(filtered);
  }

  @Schema(name = "VworkJobSheetRequest")
  public record JobSheetRequest(@NotNull UUID invoiceId, @NotNull JobSheetRepository.Action action) {
    @JsonAnySetter public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unsupported field"); }
  }

  @PostMapping("/{jobId}/job-sheet")
  @Operation(operationId = "requestVworkJobSheet", summary = "Create or recreate a linked invoice job sheet")
  public ResponseEntity<VworkJobViews.Detail> requestJobSheet(@AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID entityId, @PathVariable String jobId, @Valid @RequestBody JobSheetRequest request) {
    var user = finance(jwt, entityId);
    String job = id(jobId);
    if (!sheets.request(entityId, job, request.invoiceId(), request.action()))
      throw new ApiFailure(HttpStatus.CONFLICT, "JOB_SHEET_REQUEST_UNAVAILABLE",
          "The job sheet has changed. Refresh the job before trying again.");
    return detail(user, entityId, job);
  }

  @PostMapping("/{jobId}/job-sheet/retry")
  @Operation(operationId = "retryVworkJobSheet", summary = "Queue job sheet attachment delivery again")
  public ResponseEntity<VworkJobViews.Detail> retryJobSheet(@AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID entityId, @PathVariable String jobId) {
    var user = finance(jwt, entityId);
    String job = id(jobId);
    if (!sheets.retry(entityId, job))
      throw new ApiFailure(HttpStatus.CONFLICT, "JOB_SHEET_RETRY_UNAVAILABLE",
          "Job sheet retry is unavailable. Refresh the job or wait for Xero’s rate limit to clear.");
    return detail(user, entityId, job);
  }

  @GetMapping
  @Operation(operationId = "listVworkJobs", summary = "List the entity's vWork jobs with their invoicing status")
  public ResponseEntity<VworkJobViews.Page> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId,
      @RequestParam(defaultValue = "ALL") VworkJobQueries.Tab tab, @RequestParam(required = false) InvoicingStatus invoicingStatus,
      @RequestParam(required = false) String vworkStatus, @RequestParam(required = false) UUID ownerId,
      @RequestParam(defaultValue = "") String search, @RequestParam(defaultValue = "COMPLETED_AT") VworkJobQueries.Sort sort,
      @RequestParam(defaultValue = "DESC") VworkJobQueries.Direction direction, @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "25") int pageSize) {
    var user = active(jwt, entityId);
    VworkJobQueries.Query query;
    try { query = new VworkJobQueries.Query(tab, invoicingStatus, vworkStatus, ownerId, search, sort, direction, page, pageSize); }
    catch (IllegalArgumentException invalid) { throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_VWORK_JOB_QUERY", "Check the search and page limits."); }
    boolean quotes = permissions.effective(user, "quotes").allowsRead();
    boolean canReadInvoices = permissions.effective(user, "invoices").allowsRead();
    if (!canReadInvoices && (query.tab() != VworkJobQueries.Tab.ALL || query.invoicing() != null || query.ownerId() != null))
      throw new org.springframework.security.access.AccessDeniedException("Invoice access is required for this filter.");
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.list(user, entityId, query, quotes, canReadInvoices));
  }

  @GetMapping("/{jobId}")
  @Operation(operationId = "getVworkJob", summary = "Read a vWork job with its history and notes")
  public ResponseEntity<VworkJobViews.Detail> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId, @PathVariable String jobId) {
    return detail(active(jwt, entityId), entityId, id(jobId));
  }

  @PostMapping("/mark-invoiced")
  @Operation(operationId = "markVworkJobsInvoiced", summary = "Mark selected completed jobs as invoiced, one result per job")
  public ResponseEntity<VworkJobViews.MarkSummary> markInvoiced(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId,
      @Valid @RequestBody MarkRequest request) {
    var user = finance(jwt, entityId);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(marking.markInvoiced(user, entityId, request.jobIds()));
  }

  @PostMapping("/{jobId}/invoice-review")
  @Operation(operationId = "reviewVworkJobInvoice", summary = "Review the draft invoice that would be created for a completed job")
  public ResponseEntity<VworkJobInvoiceService.Review> review(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId,
      @PathVariable String jobId, @RequestBody(required = false) ReviewRequest request) {
    var user = finance(jwt, entityId);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(invoices.review(user, entityId, id(jobId), request == null ? null : request.billing()));
  }

  @PostMapping("/{jobId}/invoice")
  @Operation(operationId = "createVworkJobInvoice", summary = "Create a draft Xero invoice for a completed job, or link the one that exists")
  public ResponseEntity<VworkJobInvoiceService.Result> createInvoice(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId,
      @PathVariable String jobId, @Valid @RequestBody CreateInvoiceRequest request) {
    var user = finance(jwt, entityId);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(invoices.create(user, entityId, id(jobId), request.version(), request.fingerprint(), request.billing()));
  }

  @GetMapping("/{jobId}/xero-contacts")
  @Operation(operationId = "searchVworkJobXeroContacts", summary = "Search the entity's Xero contacts for a job's billing details")
  public ResponseEntity<List<VworkJobInvoiceService.ContactOption>> contacts(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId,
      @PathVariable String jobId, @RequestParam String search) {
    var user = finance(jwt, entityId);
    id(jobId);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invoices.contacts(user, entityId, search));
  }

  @PostMapping("/{jobId}/invoice-link")
  @Operation(operationId = "linkVworkJobInvoice", summary = "Link an existing Xero sales invoice to a completed job")
  public ResponseEntity<VworkJobViews.Detail> link(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId, @PathVariable String jobId,
      @Valid @RequestBody LinkRequest request) {
    var user = finance(jwt, entityId);
    actions.linkInvoice(user, entityId, id(jobId), request.version(), request.invoiceId());
    return detail(user, entityId, jobId);
  }

  @PostMapping("/{jobId}/quote-link")
  @Operation(operationId = "linkVworkJobQuote", summary = "Link an existing quote to a vWork job")
  public ResponseEntity<VworkJobViews.Detail> linkQuote(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId,
      @PathVariable String jobId, @Valid @RequestBody QuoteLinkRequest request) {
    var user = finance(jwt, entityId);
    actions.linkQuote(user, entityId, id(jobId), request.version(), request.workItemId());
    return detail(user, entityId, jobId);
  }

  @PostMapping("/{jobId}/invoice-unlink")
  @Operation(operationId = "unlinkVworkJobInvoice", summary = "Remove a job's invoice link, keeping the history")
  public ResponseEntity<VworkJobViews.Detail> unlink(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId, @PathVariable String jobId,
      @Valid @RequestBody ReasonRequest request) {
    var user = finance(jwt, entityId);
    actions.unlinkInvoice(user, entityId, id(jobId), request.version(), request.reason());
    return detail(user, entityId, jobId);
  }

  @PostMapping("/{jobId}/no-invoice-needed")
  @Operation(operationId = "closeVworkJobNoInvoice", summary = "Record that a completed job needs no invoice")
  public ResponseEntity<VworkJobViews.Detail> noInvoice(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId, @PathVariable String jobId,
      @Valid @RequestBody ReasonRequest request) {
    var user = finance(jwt, entityId);
    actions.markNoInvoiceNeeded(user, entityId, id(jobId), request.version(), request.reason());
    return detail(user, entityId, jobId);
  }

  @PostMapping("/{jobId}/reopen-invoicing")
  @Operation(operationId = "reopenVworkJobInvoicing", summary = "Return a job closed as needing no invoice to the invoicing queue")
  public ResponseEntity<VworkJobViews.Detail> reopen(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId, @PathVariable String jobId,
      @Valid @RequestBody VersionRequest request) {
    var user = finance(jwt, entityId);
    actions.reopenInvoicing(user, entityId, id(jobId), request.version());
    return detail(user, entityId, jobId);
  }

  @PatchMapping("/{jobId}/assignment")
  @Operation(operationId = "assignVworkJob", summary = "Assign a job's outstanding action to an active Director or Financial Admin")
  public ResponseEntity<VworkJobViews.Detail> assign(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId, @PathVariable String jobId,
      @Valid @RequestBody AssignRequest request) {
    var user = finance(jwt, entityId);
    actions.assign(user, entityId, id(jobId), request.version(), request.ownerId());
    return detail(user, entityId, jobId);
  }

  @PostMapping("/{jobId}/refresh")
  @Operation(operationId = "refreshVworkJob", summary = "Read the job from vWork and its invoice from Xero again")
  public ResponseEntity<VworkJobViews.Detail> refresh(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId, @PathVariable String jobId) {
    var user = finance(jwt, entityId);
    actions.refreshNow(user, entityId, id(jobId));
    return detail(user, entityId, jobId);
  }

  @PostMapping("/{jobId}/notes/{noteId}/retry")
  @Operation(operationId = "retryVworkJobNote", summary = "Retry a vWork note that was not delivered")
  public ResponseEntity<VworkJobViews.Detail> retryNote(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId, @PathVariable String jobId,
      @PathVariable UUID noteId) {
    var user = finance(jwt, entityId);
    actions.retryNote(user, entityId, id(jobId), noteId);
    return detail(user, entityId, jobId);
  }
}
