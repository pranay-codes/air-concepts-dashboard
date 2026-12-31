package com.airconcepts.dashboard.scheduling;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** The transaction is the scheduling consistency boundary. No job, invoice or provider writes. */
@Service
public class ScheduleService {
  private final ScheduleRepository repo;
  private final EntityService entities;
  private final Clock clock;
  private final ScheduleRequestHooks requests;
  private final JsonMapper json = JsonMapper.builder().build();
  private static final Set<String> JOB_TYPES=Set.of("BREAKDOWN","MAINTENANCE","SUPPLY_INSTALLATION");
  private static final Set<String> OUTCOMES=Set.of("QUOTE_NEEDED","RESOLVED_ON_SITE","NO_QUOTE_NEEDED","FURTHER_VISIT","CUSTOMER_DECLINED");
  public ScheduleService(ScheduleRepository repo, EntityService entities, Clock clock) { this(repo,entities,clock,ScheduleRequestHooks.NONE); }
  @Autowired
  public ScheduleService(ScheduleRepository repo, EntityService entities, Clock clock, ScheduleRequestHooks requests) { this.repo=repo; this.entities=entities; this.clock=clock; this.requests=requests; }

  @Transactional(readOnly=true)
  public ScheduleCalendar calendar(CurrentUser user,LocalDate from,LocalDate to) {
    SchedulePolicy.active(user);
    if (from==null || to==null || !to.isAfter(from) || to.isAfter(from.plusDays(42))) invalid("Choose a range of up to 42 calendar days.");
    var allowed=entities.list(user).stream().map(e->e.id()).collect(java.util.stream.Collectors.toSet());
    var rows=repo.calendar(SchedulePolicy.dayStart(from),SchedulePolicy.dayStart(to)).stream().filter(e->allowed.contains(e.entityId())).toList();
    var managed=SchedulePolicy.manager(user)?List.<UUID>of():repo.serviceManagerEntities(actor(user)).stream().filter(allowed::contains).toList();
    return new ScheduleCalendar(rows.subList(0,Math.min(rows.size(),2000)),repo.employees(),rows.size()>2000,managed);
  }
  @Transactional(readOnly=true)
  public ScheduleEntry get(CurrentUser user,UUID id) { return accessible(user,id); }
  @Transactional(readOnly=true)
  public ScheduleChoices choices(CurrentUser user,UUID entity,String type,String search,int page) {
    SchedulePolicy.active(user);
    if(entity!=null)access(user,entity);
    if (!Set.of("JOBS","UNSCHEDULED","QUOTES").contains(type) || (entity==null&&type.equals("QUOTES")) || search==null || search.length()>100 || page<1 || page>10000) invalid("Invalid search.");
    return repo.choices(entity,type,search.strip(),page);
  }
  @Transactional(readOnly=true)
  public List<PreparationTask> tasks(CurrentUser user) {
    SchedulePolicy.active(user);
    var allowed=entities.list(user).stream().map(e->e.id()).collect(java.util.stream.Collectors.toSet());
    return repo.tasks(actor(user)).stream().filter(t->allowed.contains(t.entityId())).toList();
  }
  /** My Work: every open appointment or work period assigned to the current user, in entities they may use. */
  @Transactional(readOnly=true)
  public List<ScheduleEntry> assigned(CurrentUser user) {
    SchedulePolicy.active(user);
    var allowed=entities.list(user).stream().map(e->e.id()).collect(java.util.stream.Collectors.toSet());
    return repo.assigned(actor(user)).stream().filter(t->allowed.contains(t.entityId())).toList();
  }
  @Transactional
  public ScheduleSave save(CurrentUser user,UUID id,ScheduleDraft incoming) {
    SchedulePolicy.active(user);
    repo.lock();
    var d=validate(incoming);
    access(user,d.entityId());
    repo.lockContext(d.entityId());
    var prior=repo.find(id).orElse(null);
    String fingerprint=hash(json.writeValueAsString(new ScheduleDraft(d.entityId(),d.kind(),d.jobId(),d.customerName(),d.contactDetails(),d.siteAddress(),d.description(),d.notes(),d.startsAt(),d.endsAt(),d.employeeIds(),d.responsibleId(),-1,null,d.xeroContactId(),d.serviceRequestId(),d.jobType(),d.bookingId())));
    if (d.version()==-1 && prior!=null) {
      if (prior.entityId().equals(d.entityId()) && repo.sameCreate(id,actor(user),fingerprint)) return new ScheduleSave(true,prior,List.of(),null);
      changed();
    }
    if (prior==null && d.version()!=-1) unavailable();
    if (prior!=null) {
      // A form opened before the booking's vWork job was created still saves against that job.
      boolean booked=prior.bookingId()!=null && d.jobId()==null;
      if (!prior.entityId().equals(d.entityId()) || !prior.kind().equals(d.kind()) || (!booked && !Objects.equals(prior.jobId(),d.jobId()))) invalid("Entity, activity type and job cannot be changed on an existing entry.");
      if (d.serviceRequestId()!=null && !d.serviceRequestId().equals(prior.serviceRequestId())) invalid("Link or remove the service request from the request itself.");
      if (prior.version()!=d.version()) changed();
      if (d.bookingId()!=null && !d.bookingId().equals(prior.bookingId())) invalid("A work period cannot be moved to another booking.");
      if (!Set.of("SCHEDULED","AWAITING_QUOTE").contains(prior.status())) invalid("Terminal entries cannot be reopened or edited.");
      SchedulePolicy.edit(user,prior.startsAt(),prior.employeeIds(),d.startsAt(),d.employeeIds(),clock.instant(),serviceManager(user,d.entityId()));
    } else {
      SchedulePolicy.create(user,d.startsAt(),clock.instant(),serviceManager(user,d.entityId()));
      // A new quoting appointment hangs off its service request, or else off a Xero contact (SR-FR-12).
      if (d.kind().equals("QUOTING") && d.serviceRequestId()==null && d.xeroContactId()==null) invalid("Link a service request or a contact.");
      if (d.serviceRequestId()!=null) requests.requireLinkable(user,d.entityId(),d.serviceRequestId());
    }
    var retainedHistorical=prior!=null && SchedulePolicy.manager(user) && prior.startsAt().isBefore(clock.instant()) && d.startsAt().isBefore(clock.instant())?prior.employeeIds():List.<UUID>of();
    if (!repo.employeesValid(d.employeeIds(),retainedHistorical)) invalid("Choose active, schedulable employees (Admin users cannot be assigned). Existing inactive employees may be retained only on historical entries.");
    if(d.xeroContactId()!=null)repo.contactTenant(d.entityId(),d.xeroContactId());
    if (prior!=null && prior.kind().equals("OPERATIONAL")) d=editedPeriod(prior,d);
    else if (d.kind().equals("OPERATIONAL")) d=newPeriod(id,d);
    else d=requestVisit(prior,d);
    if (d.jobId()!=null) {
      if (prior==null?repo.job(d.entityId(),d.jobId()).isEmpty():!repo.existingJob(d.entityId(),d.jobId())) invalid("Choose an existing active vWork job for this entity.");
    }
    var conflicts=repo.conflicts(id,d.startsAt(),d.endsAt(),d.employeeIds());
    String acknowledgement=conflicts.isEmpty()?null:hash(json.writeValueAsString(conflicts));
    if (!conflicts.isEmpty() && !Objects.equals(acknowledgement,d.acknowledgement())) return new ScheduleSave(false,null,conflicts,acknowledgement);
    if (prior!=null && prior.bookingId()!=null && !Objects.equals(prior.jobType(),d.jobType()))
      repo.changeBookingType(d.entityId(),prior.bookingId(),d.jobType());
    if (prior==null && id.equals(d.bookingId())) repo.createBooking(id,d.entityId(),d.serviceRequestId(),d.jobType(),actor(user));
    if (prior==null) repo.insert(id,d,actor(user),fingerprint); else repo.update(id,d,prior.version());
    var after=repo.find(id).orElseThrow();
    repo.event(id,actor(user),prior==null?"CREATED":"UPDATED",prior,after,acknowledgement);
    changedRequest(after);
    return new ScheduleSave(true,after,conflicts,acknowledgement);
  }
  @Transactional
  public ScheduleEntry complete(CurrentUser user,UUID id,int version) { return complete(user,id,version,null,null,false); }
  /** SR-FR-13..16. Without an outcome, which only a visit outside a service request allows, a quote is expected. */
  @Transactional
  public ScheduleEntry complete(CurrentUser user,UUID id,int version,String outcome,String findings,boolean chargeable) {
    return complete(user,id,version,outcome,findings,chargeable,null);
  }
  /** DEF-005: with "Quote needed", the vWork job type (an entity template) to create the job from once the quote is accepted. */
  @Transactional
  public ScheduleEntry complete(CurrentUser user,UUID id,int version,String outcome,String findings,boolean chargeable,String vworkTemplateRef) {
    return complete(user,id,version,outcome,findings,chargeable,vworkTemplateRef,null);
  }
  /** QP-02: with "Quote needed" on a request visit, the quote lines captured on site. */
  @Transactional
  public ScheduleEntry complete(CurrentUser user,UUID id,int version,String outcome,String findings,boolean chargeable,String vworkTemplateRef,List<QuoteLineDraft> quoteLines) {
    repo.lock(); var before=accessible(user,id); workflow(user,before);
    repo.lockContext(before.entityId());
    if (Set.of("AWAITING_QUOTE","QUOTED","COMPLETED").contains(before.status())) {
      if (outcome!=null && before.outcome()!=null && !outcome.equals(before.outcome())) changed();
      return before;
    }
    if (!before.status().equals("SCHEDULED")) invalid("Only a scheduled appointment can be completed.");
    if (before.version()!=version) changed();
    if (outcome==null && before.serviceRequestId()!=null) invalid("Choose the visit outcome.");
    if (outcome!=null && !OUTCOMES.contains(outcome)) invalid("Choose a listed visit outcome.");
    String found=text(findings,4000,false);
    if (outcome!=null && Set.of("QUOTE_NEEDED","RESOLVED_ON_SITE").contains(outcome) && found.isEmpty()) invalid("Record what you found on the visit.");
    String template=vworkTemplateRef==null||vworkTemplateRef.isBlank()?null:vworkTemplateRef.strip();
    if (template!=null && !"QUOTE_NEEDED".equals(outcome)) invalid("Choose a vWork job type only when a quote is needed.");
    if (template!=null && !template.matches("[0-9]{1,32}")) invalid("Choose an available vWork job type.");
    var lines=quoteLines(quoteLines);
    if (!lines.isEmpty() && (!"QUOTE_NEEDED".equals(outcome) || before.serviceRequestId()==null)) invalid("Quote details belong to a service request visit that needs a quote.");
    if (template!=null) repo.assessment(id,outcome,found,chargeable,template);
    else if (outcome!=null || chargeable || !found.isEmpty()) repo.assessment(id,outcome,found,chargeable);
    boolean quote=outcome==null || outcome.equals("QUOTE_NEEDED");
    var after=repo.workflow(id,quote?"AWAITING_QUOTE":"COMPLETED",null,version);
    if ("RESOLVED_ON_SITE".equals(outcome) && chargeable) repo.queueVisitInvoice(id,before.entityId());
    if (quote) repo.createTask(id,before.responsibleId());
    if (quote && before.serviceRequestId()!=null) {
      if (!lines.isEmpty()) repo.createQuotePreparation(id,before.entityId(),before.serviceRequestId(),lines,actor(user));
      repo.queueDraftQuote(id,before.entityId(),before.serviceRequestId());
      repo.assignFinanceTask(id,before.entityId());
    }
    repo.event(id,actor(user),"COMPLETED",before,after,null); changedRequest(after); return after;
  }
  /** QP-02: trimmed lines with Unix line breaks, so the stored text is the text sent to Xero. */
  public static List<QuoteLineDraft> quoteLines(List<QuoteLineDraft> lines) {
    if (lines==null) return List.of();
    if (lines.size()>50) invalid("A quote has at most 50 lines.");
    return lines.stream().map(l->new QuoteLineDraft(text(l.description().replace("\r\n","\n"),4000,true),l.quantity(),l.unitAmount())).toList();
  }
  /** QP-03: the visit, only if the caller may work on its quote. */
  public ScheduleEntry quoteVisit(CurrentUser user,UUID id) {
    var entry=accessible(user,id); workflow(user,entry); return entry;
  }
  /**
   * DEF-005: all available vWork templates, with the entity default marked when configured. Deliberately
   * not transactional: the provider is read outside any transaction.
   */
  public List<ScheduleVworkTemplate> vworkTemplates(CurrentUser user,UUID entity,java.util.function.Supplier<List<com.airconcepts.dashboard.vwork.VworkClient.Template>> provider) {
    access(user,entity);
    var assigned=repo.templates(entity);
    var defaults=assigned.stream().filter(com.airconcepts.dashboard.vwork.VworkTemplatesRepository.Template::isDefault)
        .map(com.airconcepts.dashboard.vwork.VworkTemplatesRepository.Template::templateRef).collect(java.util.stream.Collectors.toSet());
    return provider.get().stream().map(t->new ScheduleVworkTemplate(t.id(),t.name(),defaults.contains(t.id()))).toList();
  }
  @Transactional
  public ScheduleEntry linkQuote(CurrentUser user,UUID id,int version,UUID quote) {
    repo.lock(); var before=accessible(user,id); workflow(user,before);
    repo.lockContext(before.entityId());
    if (repo.draftQuoteInFlight(id)) throw new ApiFailure(HttpStatus.CONFLICT,"DRAFT_QUOTE_IN_PROGRESS","The draft quote is being created. Wait for the result before linking another quote.");
    repo.cancelQueuedDraftQuote(id);
    if (quote==null || !repo.validQuote(before.entityId(),quote)) invalid("Choose an existing quote from the same entity and current Xero connection.");
    if (!repo.confirmedDraftMatches(id,quote)) throw new ApiFailure(HttpStatus.CONFLICT,"DRAFT_QUOTE_MISMATCH","Link the confirmed draft created for this appointment.");
    if (before.status().equals("QUOTED") && quote.equals(before.quoteItemId())) return before;
    if (!before.status().equals("AWAITING_QUOTE")) invalid("Complete the appointment before linking a quote. Quote corrections require review.");
    if (before.version()!=version) changed();
    var after=repo.workflow(id,"QUOTED",quote,version);
    repo.markConfirmedDraftLinked(id,quote);
    repo.closeTask(id,"COMPLETED"); repo.event(id,actor(user),"QUOTE_LINKED",before,after,null);
    if (before.serviceRequestId()!=null) requests.quoteLinked(user,before.entityId(),before.serviceRequestId(),quote);
    return after;
  }
  @Transactional
  public ScheduleEntry cancel(CurrentUser user,UUID id,int version) {
    repo.lock(); var before=accessible(user,id);
    repo.lockContext(before.entityId());
    if (repo.draftQuoteInFlight(id)) throw new ApiFailure(HttpStatus.CONFLICT,"DRAFT_QUOTE_IN_PROGRESS","The draft quote is being created. Wait for the result before cancelling this appointment.");
    if (repo.hasConfirmedDraft(id)) throw new ApiFailure(HttpStatus.CONFLICT,"DRAFT_QUOTE_REVIEW_REQUIRED","A Xero draft was created. Link and review it before changing this appointment.");
    repo.resolveConfirmedDraftCancellation(id);
    repo.cancelQueuedDraftQuote(id);
    SchedulePolicy.edit(user,before.startsAt(),before.employeeIds(),before.startsAt(),before.employeeIds(),clock.instant(),serviceManager(user,before.entityId()));
    if (before.status().equals("CANCELLED")) return before;
    if (before.status().equals("COMPLETED")) invalid(before.kind().equals("OPERATIONAL")?"This work period's vWork job is completed, so it cannot be cancelled.":"A completed visit cannot be cancelled. Its findings are retained.");
    if (before.status().equals("QUOTED")) invalid("A quoted appointment cannot be cancelled. Its linked quote is retained.");
    if (before.version()!=version) changed();
    var after=repo.workflow(id,"CANCELLED",null,version);
    repo.closeTask(id,"CANCELLED"); repo.event(id,actor(user),"CANCELLED",before,after,null); changedRequest(after); return after;
  }
  /**
   * FR-01: a new work period belongs to an existing vWork job, or is a breakdown or maintenance booking from a service
   * request. A booking's details come from the request, so there is one place to correct them.
   */
  private ScheduleDraft newPeriod(UUID id,ScheduleDraft d) {
    if (d.jobId()!=null) {
      var booking=repo.bookingForJob(d.entityId(),d.jobId()).orElse(null);
      if (booking==null && bookable(d.jobType())) invalid("Book breakdown and maintenance work from its service request.");
      if (booking==null) return booked(d,null,d.jobId(),d.jobType(),d.serviceRequestId(),null);
      return booked(d,booking.id(),d.jobId(),booking.jobType(),d.serviceRequestId(),repo.bookingRequest(d.entityId(),booking.requestId()).orElse(null));
    }
    UUID bookingId=d.bookingId()==null?id:d.bookingId();
    UUID job=null;
    if (!bookingId.equals(id)) {
      var booking=repo.booking(d.entityId(),bookingId).orElse(null);
      if (booking==null || !booking.requestId().equals(d.serviceRequestId()) || !booking.jobType().equals(d.jobType())) invalid("Choose a booking on this service request with the same job type.");
      job=booking.jobId();
      if (job!=null && repo.job(d.entityId(),job).isEmpty()) invalid("That vWork job is finished. Book the further work as a new job.");
    }
    return booked(d,bookingId,job,d.jobType(),d.serviceRequestId(),bookingDetails(d.entityId(),d.serviceRequestId()));
  }
  /** A visit on a service request takes its details from the request, like a booking, so they are corrected in one place. */
  private ScheduleDraft requestVisit(ScheduleEntry prior,ScheduleDraft d) {
    if (prior!=null) return prior.serviceRequestId()==null?d:details(d,prior.customerName(),prior.contactDetails(),prior.siteAddress(),prior.description());
    if (d.serviceRequestId()==null) return d;
    return repo.bookingRequest(d.entityId(),d.serviceRequestId()).map(r->details(d,r.customerName(),r.contactDetails(),r.siteAddress(),r.issue())).orElse(d);
  }
  private ScheduleDraft details(ScheduleDraft d,String customer,String contact,String site,String description) {
    return validate(new ScheduleDraft(d.entityId(),d.kind(),d.jobId(),customer,contact,site,description,d.notes(),d.startsAt(),d.endsAt(),d.employeeIds(),d.responsibleId(),d.version(),d.acknowledgement(),d.xeroContactId(),d.serviceRequestId(),d.jobType(),d.bookingId()));
  }
  private ScheduleDraft editedPeriod(ScheduleEntry prior,ScheduleDraft d) {
    String type=d.jobType()==null?prior.jobType():d.jobType();
    if (prior.bookingId()==null) {
      if (!Objects.equals(type,prior.jobType())) invalid("The job type cannot be changed on an existing work period.");
      return d;
    }
    if (!type.equals(prior.jobType())) {
      var booking=repo.booking(d.entityId(),prior.bookingId()).orElse(null);
      if (!bookable(type) || booking==null || !Set.of("QUEUED","FAILED").contains(booking.status())) invalid("The job type cannot be changed once its vWork job exists.");
    }
    var details=prior.jobId()==null
        ?bookingDetails(d.entityId(),prior.serviceRequestId())
        :new ScheduleRepository.BookingRequest(prior.customerName(),prior.contactDetails(),prior.siteAddress(),prior.description(),null,true);
    return booked(d,prior.bookingId(),prior.jobId(),type,prior.serviceRequestId(),details);
  }
  private ScheduleRepository.BookingRequest bookingDetails(UUID entity,UUID request) {
    var r=repo.bookingRequest(entity,request).orElseThrow(()->new ApiFailure(HttpStatus.NOT_FOUND,"RECORD_UNAVAILABLE","Service request unavailable."));
    var missing=new ArrayList<String>();
    if (!com.airconcepts.dashboard.vwork.SiteAddress.valid(r.siteAddress())) missing.add("a physical site address");
    if (r.phone()==null || r.phone().isBlank()) missing.add("a phone number");
    if (!r.contactCurrent()) missing.add("a Xero contact");
    if (!missing.isEmpty()) throw new ApiFailure(HttpStatus.BAD_REQUEST,"SCHEDULE_REQUEST_INCOMPLETE","Add "+list(missing)+" to the service request before booking this work.");
    return r;
  }
  private static String list(List<String> items) {
    return items.size()==1?items.getFirst():String.join(", ",items.subList(0,items.size()-1))+" and "+items.getLast();
  }
  private static ScheduleDraft booked(ScheduleDraft d,UUID booking,UUID job,String type,UUID request,ScheduleRepository.BookingRequest r) {
    return new ScheduleDraft(d.entityId(),d.kind(),job,r==null?d.customerName():r.customerName(),r==null?d.contactDetails():r.contactDetails(),r==null?d.siteAddress():r.siteAddress(),
        r==null?d.description():r.issue(),d.notes(),d.startsAt(),d.endsAt(),d.employeeIds(),d.responsibleId(),d.version(),d.acknowledgement(),d.xeroContactId(),request,type,booking);
  }
  private static boolean bookable(String type) { return "BREAKDOWN".equals(type) || "MAINTENANCE".equals(type); }
  /** FR-01: manual retries require the same permission as editing the saved period. */
  @Transactional(readOnly=true)
  public Optional<UUID> bookingToCreate(CurrentUser user,UUID id) {
    var entry=accessible(user,id);
    if (entry.bookingId()==null || entry.jobId()!=null || !"SCHEDULED".equals(entry.status())) return Optional.empty();
    SchedulePolicy.edit(user,entry.startsAt(),entry.employeeIds(),entry.startsAt(),entry.employeeIds(),clock.instant(),serviceManager(user,entry.entityId()));
    return Optional.of(entry.bookingId());
  }
  private void workflow(CurrentUser user,ScheduleEntry entry) {
    if (!entry.kind().equals("QUOTING")) invalid("Only quoting appointments have a quote preparation workflow.");
    SchedulePolicy.workflow(user,entry.responsibleId(),entry.startsAt(),clock.instant(),serviceManager(user,entry.entityId()));
  }
  /** Only a Standard User needs the designation; Directors and Financial Admins already have every right it gives. */
  private boolean serviceManager(CurrentUser user,UUID entity) { return !SchedulePolicy.manager(user) && repo.isServiceManager(entity,actor(user)); }
  private void changedRequest(ScheduleEntry entry) { if (entry.serviceRequestId()!=null) requests.changed(entry.serviceRequestId()); }
  private ScheduleEntry accessible(CurrentUser user,UUID id) {
    SchedulePolicy.active(user); var row=repo.find(id).orElseThrow(()->new ApiFailure(HttpStatus.NOT_FOUND,"RECORD_UNAVAILABLE","Schedule entry unavailable.")); access(user,row.entityId()); return row;
  }
  private void access(CurrentUser user,UUID entity) { SchedulePolicy.active(user); entities.get(user,entity); if (!repo.connected(entity)) invalid("Choose a connected, active entity."); }
  private ScheduleDraft validate(ScheduleDraft d) {
    if (d==null || d.entityId()==null || !Set.of("QUOTING","OPERATIONAL").contains(Objects.requireNonNullElse(d.kind(),"")) || d.startsAt()==null || d.endsAt()==null || !d.endsAt().isAfter(d.startsAt())
        || d.employeeIds()==null || d.employeeIds().isEmpty() || d.employeeIds().size()>100 || d.employeeIds().stream().anyMatch(Objects::isNull)
        || new HashSet<>(d.employeeIds()).size()!=d.employeeIds().size() || d.version() < -1) invalid("Check activity, dates and employee allocations.");
    boolean quoting=d.kind().equals("QUOTING");
    if ((quoting && (d.jobId()!=null || d.responsibleId()==null || !d.employeeIds().contains(d.responsibleId()))) || (!quoting && d.responsibleId()!=null)) invalid("Check the job or responsible employee.");
    if (d.jobType()!=null && (quoting || !JOB_TYPES.contains(d.jobType()))) invalid("Choose a listed job type.");
    if (quoting && d.bookingId()!=null) invalid("A quoting appointment has no booking.");
    // Only breakdown and maintenance work may be scheduled before its vWork job exists.
    boolean booking=!quoting && d.jobId()==null;
    if (booking && !bookable(d.jobType())) invalid("Choose the vWork job for this work period. Only breakdown and maintenance work can be booked without one.");
    if (booking && d.serviceRequestId()==null) invalid("Choose the service request for this booking.");
    String customer=quoting?text(d.customerName(),500,true):booking?"From service request":"From vWork job";
    String contact=text(d.contactDetails(),2000,quoting);
    String site=text(d.siteAddress(),2000,quoting);
    if(!quoting&&contact.isEmpty())contact="Not recorded in local job";
    if(!quoting&&site.isEmpty())site="Not recorded in local job";
    String description=quoting?text(d.description(),4000,true):booking?"From service request":"From vWork job";
    if (booking) { contact="From service request"; site="From service request"; }
    if (!quoting && !booking && d.serviceRequestId()!=null) invalid("A work period follows its job's service request.");
    return new ScheduleDraft(d.entityId(),d.kind(),d.jobId(),customer,contact,site,description,text(d.notes(),4000,false),d.startsAt(),d.endsAt(),d.employeeIds().stream().sorted().toList(),d.responsibleId(),d.version(),d.acknowledgement(),booking?null:d.xeroContactId(),d.serviceRequestId(),d.jobType(),d.bookingId());
  }
  private static String text(String value,int max,boolean required) {
    value=value==null?"":value.strip(); if ((required && value.isEmpty()) || value.length()>max || value.chars().anyMatch(c->Character.isISOControl(c)&&c!='\n'&&c!='\r'&&c!='\t')) invalid("Check required text fields and their lengths."); return value;
  }
  private static UUID actor(CurrentUser user) { return UUID.fromString(user.subject()); }
  private static String hash(String value) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); } }
  private static void invalid(String detail) { throw new ApiFailure(HttpStatus.BAD_REQUEST,"SCHEDULE_INVALID",detail); }
  private static void changed() { throw new ApiFailure(HttpStatus.CONFLICT,"SCHEDULE_CHANGED","This schedule changed. Reload it before continuing."); }
  private static void unavailable() { throw new ApiFailure(HttpStatus.NOT_FOUND,"RECORD_UNAVAILABLE","Schedule entry unavailable."); }
}
