package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.vworkjobs.ExternalLinks;
import com.airconcepts.dashboard.web.ApiFailure;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Service request records, links and lifecycle. Every method checks the role and that the entity is available to the
 * caller; a linked record must belong to the request's entity. Reads recalculate status first, so they are not read-only.
 */
@Service
public class ServiceRequestService {
  static final int PAGE_SIZE = 50;
  private static final int CHOICE_LIMIT = 20, TIMELINE_LIMIT = 200, MY_WORK_LIMIT = 100;
  private static final String NO_CONTACT = "Enter an email, phone or mobile number.";
  private static final Pattern EMAIL = Pattern.compile("[^\\s<>,;@]+@[^\\s<>,;@]+\\.[^\\s<>,;@]+");

  private final ServiceRequestRepository repo;
  private final ServiceRequestRefresher refresher;
  private final EntityService entities;
  private final ExternalLinks links;
  private final Clock clock;
  private final JsonMapper json = JsonMapper.builder().build();

  private final ModulePermissionService permissions;

  public ServiceRequestService(ModulePermissionService permissions, ServiceRequestRepository repo, ServiceRequestRefresher refresher, EntityService entities,
      ExternalLinks links, Clock clock) {
    this.permissions = permissions;
    this.repo = repo;
    this.refresher = refresher;
    this.entities = entities;
    this.links = links;
    this.clock = clock;
  }

  // ---- reads

  @Transactional
  public ServiceRequestPage list(CurrentUser user, UUID entity, ServiceRequestFilter filter, ServiceRequestStatus status,
      String search, int page, ServiceRequestSort sort, ServiceRequestSortDirection direction) {
    ServiceRequestPolicy.view(user);
    if (page < 1 || page > 10_000) throw invalid("Choose a valid page.");
    String term = text(search);
    if (term.length() > 100) throw invalid("Search with 100 characters or fewer.");
    var scope = scope(user, entity);
    if (scope.isEmpty()) return new ServiceRequestPage(List.of(), page, false, new ServiceRequestCounts(0, 0, 0, 0));
    refresher.refreshEntities(scope);
    var today = today();
    var rows = repo.list(scope, filter, status, term, actor(user), today, sort, direction, PAGE_SIZE + 1,
        (page - 1) * PAGE_SIZE);
    var counts = repo.counts(scope, actor(user), today);
    return new ServiceRequestPage(rows.stream().limit(PAGE_SIZE).map(row -> summary(row, today)).toList(), page,
        rows.size() > PAGE_SIZE, new ServiceRequestCounts(counts.open(), counts.needsMe(), counts.unassigned(), counts.overdue()));
  }

  @Transactional
  public ServiceRequestDetail get(CurrentUser user, UUID id) {
    require(user, id);
    refresher.refresh(List.of(id));
    return detail(user, require(user, id));
  }

  @Transactional
  public ServiceRequestMyWork myWork(CurrentUser user, UUID entity) {
    ServiceRequestPolicy.view(user);
    var scope = scope(user, entity);
    if (scope.isEmpty()) return new ServiceRequestMyWork(List.of(), List.of(), false);
    refresher.refreshEntities(scope);
    var coordinated = repo.serviceManagerEntities(actor(user)).stream().filter(scope::contains).toList();
    var rows = repo.myWork(scope, coordinated, actor(user), MY_WORK_LIMIT + 1);
    var today = today();
    return new ServiceRequestMyWork(rows.stream().limit(MY_WORK_LIMIT).map(row -> summary(row, today)).toList(),
        repo.openRecordLinks(scope), rows.size() > MY_WORK_LIMIT);
  }

  @Transactional(readOnly = true)
  public ServiceRequestTimeline timeline(CurrentUser user, UUID id) {
    require(user, id);
    var items = repo.timeline(id, TIMELINE_LIMIT + 1);
    return new ServiceRequestTimeline(items.stream().limit(TIMELINE_LIMIT).toList(), items.size() > TIMELINE_LIMIT);
  }

  private void linkPermission(CurrentUser user, UUID entity, ServiceRequestRecordType type) {
    if (type == ServiceRequestRecordType.APPOINTMENT) ServiceRequestPolicy.view(user);
    else ServiceRequestPolicy.edit(user, serviceManager(user, entity));
  }

  @Transactional(readOnly = true)
  public ServiceRequestChoices choices(CurrentUser user, UUID entity, ServiceRequestRecordType type, String search) {
    entities.get(user, entity);
    linkPermission(user, entity, type);
    String term = text(search);
    if (term.length() > 100) throw invalid("Search with 100 characters or fewer.");
    var found = repo.choices(entity, type, term, CHOICE_LIMIT + 1);
    return new ServiceRequestChoices(found.stream().limit(CHOICE_LIMIT).toList(), found.size() > CHOICE_LIMIT);
  }

  @Transactional(readOnly = true)
  public List<ServiceRequestDuplicate> duplicates(CurrentUser user, UUID entity, String siteAddress, UUID contactId, UUID exclude) {
    ServiceRequestPolicy.view(user);
    entities.get(user, entity);
    String site = text(siteAddress);
    if (site.isEmpty() && contactId == null) return List.of();
    return repo.duplicates(entity, site, contactId, exclude);
  }

  @Transactional(readOnly = true)
  public ServiceRequestRecordLink recordLink(CurrentUser user, UUID entity, ServiceRequestRecordType type, String recordId) {
    ServiceRequestPolicy.view(user);
    entities.get(user, entity);
    var found = repo.recordLink(entity, type, text(recordId)).orElseThrow(ServiceRequestService::recordUnavailable);
    boolean canLink = found.requestId() == null && (ServiceRequestPolicy.manager(user) || serviceManager(user, entity));
    return new ServiceRequestRecordLink(found.recordId(), found.externalId(), found.type(), found.requestId(), found.reference(),
        found.customerName(), canLink);
  }

  // ---- writes

  @Transactional
  public ServiceRequestDetail save(CurrentUser user, UUID id, ServiceRequestDraft draft) {
    ServiceRequestPolicy.view(user);
    var clean = normalise(draft);
    return clean.version() == -1 ? create(user, id, clean) : update(user, id, clean);
  }

  private ServiceRequestDetail create(CurrentUser user, UUID id, ServiceRequestDraft draft) {
    ServiceRequestPolicy.create(user, permissions);
    entities.get(user, draft.entityId());
    String hash = hash(json.writeValueAsString(draft));
    repo.lockCreate(id);
    var earlier = repo.find(id);
    if (earlier.isEmpty() && repo.lifecycle(id).isPresent()) throw changed();
    if (earlier.isPresent()) {
      if (!repo.sameCreate(id, actor(user), hash)) throw changed();
      return detail(user, earlier.get());
    }
    UUID owner = draft.ownerId() != null ? activeStaff(draft.ownerId()) : defaultOwner(draft.entityId());
    UUID tenant = draft.xeroContactId() == null ? null : contactTenant(draft.entityId(), draft.xeroContactId());
    String reference = repo.nextReference(draft.entityId());
    repo.insert(id, draft, reference, owner, tenant, actor(user), hash);
    repo.event(draft.entityId(), id, actor(user), "CREATED", Map.of(), Map.of("reference", reference));
    refresher.refresh(List.of(id));
    return detail(user, require(user, id));
  }

  private ServiceRequestDetail update(CurrentUser user, UUID id, ServiceRequestDraft draft) {
    var row = require(user, id);
    ServiceRequestPolicy.edit(user, serviceManager(user, row.entityId()));
    if (!row.entityId().equals(draft.entityId())) throw invalid("A request cannot move to another entity.");
    open(row);
    UUID oldOwner = row.owner() == null ? null : row.owner().id();
    UUID owner = draft.ownerId() == null || draft.ownerId().equals(oldOwner) ? draft.ownerId() : activeStaff(draft.ownerId());
    UUID tenant = draft.xeroContactId() == null ? null
        : draft.xeroContactId().equals(row.xeroContactId()) ? row.contactTenantId()
        : contactTenant(row.entityId(), draft.xeroContactId());
    if (repo.update(id, draft, owner, tenant, draft.version()) != 1) throw changed();
    repo.event(row.entityId(), id, actor(user), "UPDATED", Map.of(), Map.of());
    if (!Objects.equals(oldOwner, owner)) {
      repo.event(row.entityId(), id, actor(user), "OWNER_CHANGED", Map.of("ownerId", String.valueOf(oldOwner)),
          Map.of("ownerId", String.valueOf(owner)));
    }
    refresher.refresh(List.of(id));
    return detail(user, require(user, id));
  }

  @Transactional
  public ServiceRequestDetail close(CurrentUser user, UUID id, ServiceRequestClose body) {
    var row = require(user, id);
    ServiceRequestPolicy.manage(user);
    String note = text(body.note());
    if (note.isEmpty()) throw invalid("Add a closing note.");
    if (row.closed()) {
      if (body.reason().name().equals(row.closeReason()) && note.equals(row.closingNote())) return detail(user, row);
      throw changed();
    }
    if (row.version() != body.version()) throw changed();
    if (repo.hasUnfinishedJob(id)) ServiceRequestPolicy.closeUnfinished(user, body.confirmUnfinishedWork());
    if (repo.closeIfVersion(id, body.reason(), note, clock.instant(), body.version()) != 1) throw changed();
    repo.event(row.entityId(), id, actor(user), "CLOSED", Map.of("status", row.status()), Map.of("reason", body.reason().name()));
    return detail(user, require(user, id));
  }

  @Transactional
  public ServiceRequestDetail reopen(CurrentUser user, UUID id, ServiceRequestReopen body) {
    var row = require(user, id);
    ServiceRequestPolicy.manage(user);
    if (!row.closed()) return detail(user, row);
    if (row.version() != body.version()) throw changed();
    repo.reopen(id, clock.instant());
    repo.event(row.entityId(), id, actor(user), "REOPENED", Map.of("reason", String.valueOf(row.closeReason())), Map.of());
    refresher.refresh(List.of(id));
    return detail(user, require(user, id));
  }

  /** DEF-010: whether the request can be deleted, and if not, why. Changes nothing. */
  @Transactional(readOnly = true)
  public ServiceRequestDeletion deletion(CurrentUser user, UUID id) {
    var row = require(user, id);
    ServiceRequestPolicy.manage(user);
    var blockers = blockers(repo.usage(row.entityId(), id));
    return new ServiceRequestDeletion(row.reference(), row.version(), blockers.isEmpty(), blockers);
  }

  /**
   * DEF-010: hides the request. No linked record or provider data is touched. The scheduling lock is the one linking and
   * booking take, so no record can be attached between the check and the delete. Repeating a delete changes nothing.
   */
  @Transactional
  public void delete(CurrentUser user, UUID id, int version) {
    ServiceRequestPolicy.manage(user);
    repo.lockScheduling();
    var current = repo.lifecycle(id).orElseThrow(ServiceRequestService::requestUnavailable);
    entities.get(user, current.entityId());
    if (current.deleted()) return;
    if (current.version() != version) throw changed();
    var blockers = blockers(repo.usage(current.entityId(), id));
    if (!blockers.isEmpty())
      throw conflict("SERVICE_REQUEST_NOT_DELETABLE", "This request cannot be deleted. " + String.join(" ", blockers));
    if (repo.softDelete(id, actor(user), clock.instant(), version) != 1) throw changed();
    repo.event(current.entityId(), id, actor(user), "DELETED", Map.of("reference", current.reference()), Map.of());
  }

  private static List<String> blockers(ServiceRequestRepository.Usage usage) {
    var reasons = new ArrayList<String>();
    if (usage.appointments() > 0)
      reasons.add(count(usage.appointments(), "appointment or work period is", "appointments or work periods are") + " linked.");
    if (usage.quotes() > 0) reasons.add(count(usage.quotes(), "Xero quote is", "Xero quotes are") + " linked.");
    if (usage.jobs() > 0) reasons.add(count(usage.jobs(), "vWork job is", "vWork jobs are") + " linked.");
    if (usage.invoices() > 0) reasons.add(count(usage.invoices(), "Xero invoice is", "Xero invoices are") + " linked.");
    if (usage.draftQuotePending()) reasons.add("A draft quote for it is still being created or confirmed in Xero.");
    if (usage.contactPending()) reasons.add("Creating its customer in Xero has not been confirmed.");
    return List.copyOf(reasons);
  }

  private static String count(int number, String one, String many) { return number + " " + (number == 1 ? one : many); }

  /** Anyone who can see the request may hand it to another active person; the choice lasts until the next step. */
  @Transactional
  public ServiceRequestDetail assign(CurrentUser user, UUID id, ServiceRequestAssign body) {
    require(user, id);
    refresher.refresh(List.of(id));
    var row = require(user, id);
    open(row);
    if (row.version() != body.version()) throw changed();
    UUID current = row.actionOwner() == null ? null : row.actionOwner().id();
    if (body.assigneeId().equals(current)) return detail(user, row);
    if (!repo.activeStaff().contains(body.assigneeId())) throw invalid("Choose an active staff member as assignee.");
    if (repo.setAssignee(id, body.assigneeId(), row.status() + ":" + row.nextAction(), body.version()) != 1) throw changed();
    repo.event(row.entityId(), id, actor(user), "ASSIGNEE_CHANGED", Map.of("assigneeId", String.valueOf(current)),
        Map.of("assigneeId", body.assigneeId().toString()));
    return detail(user, require(user, id));
  }

  @Transactional
  public ServiceRequestDetail link(CurrentUser user, UUID id, ServiceRequestLinkAction body) {
    var row = require(user, id);
    linkPermission(user, row.entityId(), body.type());
    open(row);
    repo.lockScheduling();
    var target = target(row, body.type(), body.recordId());
    if (id.equals(target.requestId())) return detail(user, row);
    if (body.type() == ServiceRequestRecordType.QUOTE && !repo.activeQuote(row.entityId(), target.id()))
      throw conflict("SERVICE_REQUEST_RECORD_UNUSABLE", "Restore this quote before linking it.");
    if (row.version() != body.version()) throw changed();
    var chain = new ArrayList<ServiceRequestRepository.Linkable>();
    collect(row, target, chain);
    if (chain.stream().anyMatch(r -> r.type() == ServiceRequestRecordType.QUOTE) && repo.quoteWritePending(id))
      throw conflict("DRAFT_QUOTE_IN_PROGRESS", "The draft quote is being created. Wait for the result before linking another quote.");
    for (var record : chain) repo.setLink(record.type(), row.entityId(), record.id(), id);
    for (var record : chain) {
      if (record.type() == ServiceRequestRecordType.QUOTE && record.requestId() == null)
        repo.matchOnlyAwaitingVisit(row.entityId(), id, record.id(), actor(user));
    }
    if (repo.bump(id, body.version()) != 1) throw changed();
    repo.event(row.entityId(), id, actor(user), "LINKED", Map.of(),
        Map.of("type", body.type().name(), "recordId", body.recordId().toString()));
    refresher.refresh(List.of(id));
    return detail(user, require(user, id));
  }

  private void requireMovableVisit(UUID entity, UUID visit) {
    if (repo.visitInvoiceLocksRequest(entity, visit))
      throw conflict("SERVICE_REQUEST_VISIT_INVOICE_LOCKED", "This visit cannot be moved while its invoice is pending, unconfirmed or already created.");
  }

  /** The record and everything that must travel with it: a visit's quote or job, a quote's job, a job's quote. */
  private void collect(ServiceRequestRepository.Row row, ServiceRequestRepository.Linkable record,
      List<ServiceRequestRepository.Linkable> chain) {
    if (record.requestId() != null && !record.requestId().equals(row.id()))
      throw conflict("SERVICE_REQUEST_ALREADY_LINKED", "That record, or one connected to it, is already on another request.");
    if (!record.usable())
      throw conflict("SERVICE_REQUEST_RECORD_UNUSABLE", "That record is cancelled, deleted or from a different Xero organisation.");
    if (chain.stream().anyMatch(r -> r.type() == record.type() && r.id().equals(record.id()))) return;
    chain.add(record);
    switch (record.type()) {
      case APPOINTMENT -> {
        if (record.requestId() == null) requireMovableVisit(row.entityId(), record.id());
        if (record.quoteItemId() != null) collect(row, target(row, ServiceRequestRecordType.QUOTE, record.quoteItemId()), chain);
        if (record.jobId() != null) collect(row, target(row, ServiceRequestRecordType.JOB, record.jobId()), chain);
      }
      case QUOTE -> {
        if (record.vworkJobId() != null)
          repo.jobForQuote(row.entityId(), record.vworkJobId()).ifPresent(job -> collect(row, job, chain));
      }
      case JOB -> repo.quoteForJob(row.entityId(), record.vworkJobId()).ifPresent(quote -> collect(row, quote, chain));
    }
  }

  @Transactional
  public ServiceRequestDetail unlink(CurrentUser user, UUID id, ServiceRequestLinkAction body) {
    var row = require(user, id);
    ServiceRequestPolicy.manage(user);
    open(row);
    repo.lockScheduling();
    var target = target(row, body.type(), body.recordId());
    if (target.requestId() == null) return detail(user, row);
    if (!id.equals(target.requestId())) throw recordUnavailable();
    if (row.version() != body.version()) throw changed();
    UUID entity = row.entityId();
    switch (target.type()) {
      case APPOINTMENT -> {
        if (target.jobId() != null && id.equals(target(row, ServiceRequestRecordType.JOB, target.jobId()).requestId()))
          throw conflict("SERVICE_REQUEST_LINKED_THROUGH", "This work period follows its job. Remove the job instead.");
        requireMovableVisit(entity, target.id());
        if (repo.awaitingJob(entity, target.id()))
          throw conflict("SERVICE_REQUEST_BOOKING_OPEN", "This booking has no vWork job yet, so it needs its request. Cancel the booking instead.");
        repo.setLink(ServiceRequestRecordType.APPOINTMENT, entity, target.id(), null);
      }
      case QUOTE -> {
        repo.detachQuoteFromVisits(entity, id, target.id());
        repo.setLink(ServiceRequestRecordType.QUOTE, entity, target.id(), null);
        if (target.vworkJobId() != null) {
          repo.jobForQuote(entity, target.vworkJobId()).filter(job -> id.equals(job.requestId())).ifPresent(job -> removeJob(row, job.id()));
        }
      }
      case JOB -> {
        if (repo.quoteForJob(entity, target.vworkJobId()).filter(quote -> id.equals(quote.requestId())).isPresent())
          throw conflict("SERVICE_REQUEST_LINKED_THROUGH", "This job follows its quote. Remove the quote instead.");
        removeJob(row, target.id());
      }
    }
    if (repo.bump(id, body.version()) != 1) throw changed();
    repo.event(entity, id, actor(user), "UNLINKED", Map.of("type", body.type().name(), "recordId", body.recordId().toString()), Map.of());
    refresher.refresh(List.of(id));
    return detail(user, require(user, id));
  }

  private void removeJob(ServiceRequestRepository.Row row, UUID job) {
    repo.setLink(ServiceRequestRecordType.JOB, row.entityId(), job, null);
    repo.unlinkWorkPeriods(row.entityId(), job, row.id());
  }

  // ---- views

  private ServiceRequestDetail detail(CurrentUser user, ServiceRequestRepository.Row row) {
    var today = today();
    boolean manager = ServiceRequestPolicy.manager(user);
    boolean edit = !row.closed() && (manager || serviceManager(user, row.entityId()));
    var shortCode = repo.shortCode(row.entityId());
    var invoiceIds = repo.currentInvoiceIds(row.entityId(), row.id());
    var jobs = repo.jobs(row.entityId(), row.id()).stream()
        .map(j -> j.withInvoice(links.xeroInvoice(shortCode, invoiceIds.get(j.id()), user.role()), invoiceIds.get(j.id()))).toList();
    var quotes = repo.quotes(row.entityId(), row.id()).stream().map(q -> new ServiceRequestQuote(q.id(), q.quoteNumber(),
        q.xeroStatus(), q.stage(), q.expiry(),
        "QUOTED".equals(q.stage()) && "SENT".equals(q.xeroStatus()) && q.expiry() != null && q.expiry().isBefore(today),
        q.followUp(), q.owner(), manager ? q.total() : null, manager ? q.currency() : null,
        links.xeroQuote(shortCode, q.xeroQuoteId(), user.role()), q.removed(), q.archived(), q.vworkJobIssue(),
        q.description())).toList();
    var appointments = repo.appointments(row.entityId(), row.id()).stream().map(a -> a.invoice() == null || a.invoice().invoiceId() == null ? a
        : a.withInvoice(new ServiceRequestVisitInvoice(a.invoice().state(), a.invoice().errorCode(), a.invoice().invoiceId(),
            a.invoice().invoiceNumber(), a.invoice().invoiceStatus(), links.xeroInvoice(shortCode, a.invoice().invoiceId(), user.role())))).toList();
    var contact = row.xeroContactId() == null ? null
        : new ServiceRequestContact(row.xeroContactId(), row.contactName(), links.xeroContact(row.shortCode(), row.xeroContactId()));
    var history = row.xeroContactId() == null ? List.<ServiceRequestHistoryItem>of()
        : repo.history(row.entityId(), row.contactTenantId(), row.xeroContactId(), row.id());
    return new ServiceRequestDetail(summary(row, today), row.contactDetails(), row.notes(),
        ServiceRequestSource.valueOf(row.source()), row.equipmentNote(), row.preferredDate(), contact,
        row.closeReason() == null ? null : ServiceRequestCloseReason.valueOf(row.closeReason()), row.closingNote(), row.closedAt(),
        appointments, quotes, jobs, history,
        new ServiceRequestCapabilities(edit, edit, manager && !row.closed(), manager && !row.closed(), manager && row.closed(),
            manager && !row.closed() && row.xeroContactId() == null, manager), row.contactFields());
  }

  static ServiceRequestSummary summary(ServiceRequestRepository.Row row, LocalDate today) {
    var flags = EnumSet.noneOf(ServiceRequestFlag.class);
    row.attention().forEach(code -> flags.add(ServiceRequestFlag.valueOf(code)));
    if (!row.closed() && row.overdueAfter() != null && row.overdueAfter().isBefore(today)) flags.add(ServiceRequestFlag.OVERDUE);
    int days = (int) Math.max(0, ChronoUnit.DAYS.between(BusinessTime.dateOf(row.statusEnteredAt()), today));
    return new ServiceRequestSummary(row.id(), row.entityId(), row.entityName(), row.reference(), row.customerName(),
        row.siteAddress(), row.issueDescription(), ServiceRequestStatus.valueOf(row.status()),
        ServiceRequestAction.valueOf(row.nextAction()), row.owner(), row.actionOwner(), List.copyOf(flags), row.otherQuotes(),
        row.otherJobs(), row.statusEnteredAt(), days, row.createdAt(), row.version());
  }

  // ---- helpers

  /** The request, only if its entity is available to the caller. */
  ServiceRequestRepository.Row require(CurrentUser user, UUID id) {
    ServiceRequestPolicy.view(user);
    var row = repo.find(id).orElseThrow(ServiceRequestService::requestUnavailable);
    entities.get(user, row.entityId());
    return row;
  }

  private List<UUID> scope(CurrentUser user, UUID entity) {
    return entity != null ? List.of(entities.get(user, entity).id()) : entities.list(user).stream().map(Entity::id).toList();
  }

  /** Another entity's record is reported exactly like a missing one. */
  private ServiceRequestRepository.Linkable target(ServiceRequestRepository.Row row, ServiceRequestRecordType type, UUID record) {
    return repo.record(type, record).filter(r -> r.entityId().equals(row.entityId()))
        .orElseThrow(ServiceRequestService::recordUnavailable);
  }

  private boolean serviceManager(CurrentUser user, UUID entity) { return repo.isServiceManager(entity, actor(user)); }

  private UUID activeStaff(UUID person) {
    if (!repo.activeStaff().contains(person)) throw invalid("Choose an active staff member as owner.");
    return person;
  }

  private UUID defaultOwner(UUID entity) {
    UUID manager = repo.team(entity).serviceManagerId();
    return manager != null && repo.activeStaff().contains(manager) ? manager : null;
  }

  private UUID contactTenant(UUID entity, UUID contact) {
    return repo.contactTenant(entity, contact)
        .orElseThrow(() -> invalid("Choose a Xero contact from this entity's current Xero organisation."));
  }

  private static ServiceRequestDraft normalise(ServiceRequestDraft d) {
    return new ServiceRequestDraft(d.entityId(), required(d.customerName(), "Enter the customer name."),
        contactDetails(d), siteAddress(d.siteAddress()),
        required(d.issueDescription(), "Describe the reported issue."), text(d.notes()),
        d.source() == null ? ServiceRequestSource.PHONE : d.source(), text(d.equipmentNote()), d.preferredDate(), d.ownerId(),
        d.xeroContactId(), d.version(), d.contactFields());
  }

  private static String siteAddress(String value) {
    String site = required(value, "Enter the site address.");
    if (!com.airconcepts.dashboard.vwork.SiteAddress.valid(site)) throw invalid(com.airconcepts.dashboard.vwork.SiteAddress.INVALID);
    return site;
  }

  private static String contactDetails(ServiceRequestDraft d) {
    var fields = d.contactFields();
    if (fields.empty()) return required(d.contactDetails(), NO_CONTACT);
    if (fields.email().isEmpty() && fields.phone().isEmpty() && fields.mobile().isEmpty()) throw invalid(NO_CONTACT);
    if (!fields.email().isEmpty() && !EMAIL.matcher(fields.email()).matches()) throw invalid("Enter a valid email address.");
    return fields.summary();
  }

  private static String required(String value, String message) {
    String clean = text(value);
    if (clean.isEmpty()) throw invalid(message);
    return clean;
  }

  private static String text(String value) { return value == null ? "" : value.strip(); }

  private LocalDate today() { return BusinessTime.today(clock); }

  static UUID actor(CurrentUser user) { return UUID.fromString(user.subject()); }

  private static String hash(String value) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void open(ServiceRequestRepository.Row row) {
    if (row.closed()) throw conflict("SERVICE_REQUEST_CLOSED", "This request is closed. Reopen it before making changes.");
  }

  private static ApiFailure invalid(String detail) { return new ApiFailure(HttpStatus.BAD_REQUEST, "SERVICE_REQUEST_INVALID", detail); }

  private static ApiFailure conflict(String code, String detail) { return new ApiFailure(HttpStatus.CONFLICT, code, detail); }

  private static ApiFailure changed() {
    return conflict("SERVICE_REQUEST_CHANGED", "This request changed. Reload it before continuing.");
  }

  private static ApiFailure requestUnavailable() {
    return new ApiFailure(HttpStatus.NOT_FOUND, "RECORD_UNAVAILABLE", "Service request unavailable.");
  }

  private static ApiFailure recordUnavailable() {
    return new ApiFailure(HttpStatus.NOT_FOUND, "RECORD_UNAVAILABLE", "That record is unavailable.");
  }
}
