package com.airconcepts.dashboard.scheduling;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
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
  private final JsonMapper json = JsonMapper.builder().build();
  public ScheduleService(ScheduleRepository repo, EntityService entities, Clock clock) { this.repo=repo; this.entities=entities; this.clock=clock; }

  @Transactional(readOnly=true)
  public ScheduleCalendar calendar(CurrentUser user,LocalDate from,LocalDate to) {
    SchedulePolicy.active(user);
    if (from==null || to==null || !to.isAfter(from) || to.isAfter(from.plusDays(42))) invalid("Choose a range of up to 42 calendar days.");
    var allowed=entities.list(user).stream().map(e->e.id()).collect(java.util.stream.Collectors.toSet());
    var rows=repo.calendar(SchedulePolicy.dayStart(from),SchedulePolicy.dayStart(to)).stream().filter(e->allowed.contains(e.entityId())).toList();
    return new ScheduleCalendar(rows.subList(0,Math.min(rows.size(),2000)),repo.employees(),rows.size()>2000);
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
  @Transactional
  public ScheduleSave save(CurrentUser user,UUID id,ScheduleDraft incoming) {
    SchedulePolicy.active(user);
    repo.lock();
    var d=validate(incoming);
    access(user,d.entityId());
    repo.lockContext(d.entityId());
    var prior=repo.find(id).orElse(null);
    String fingerprint=hash(json.writeValueAsString(new ScheduleDraft(d.entityId(),d.kind(),d.jobId(),d.customerName(),d.contactDetails(),d.siteAddress(),d.description(),d.notes(),d.startsAt(),d.endsAt(),d.employeeIds(),d.responsibleId(),-1,null,d.xeroContactId())));
    if (d.version()==-1 && prior!=null) {
      if (prior.entityId().equals(d.entityId()) && repo.sameCreate(id,actor(user),fingerprint)) return new ScheduleSave(true,prior,List.of(),null);
      changed();
    }
    if (prior==null && d.version()!=-1) unavailable();
    if (prior!=null) {
      if (!prior.entityId().equals(d.entityId()) || !prior.kind().equals(d.kind()) || !Objects.equals(prior.jobId(),d.jobId())) invalid("Entity, activity type and job cannot be changed on an existing entry.");
      if (prior.version()!=d.version()) changed();
      if (!Set.of("SCHEDULED","AWAITING_QUOTE").contains(prior.status())) invalid("Terminal entries cannot be reopened or edited.");
      SchedulePolicy.edit(user,prior.startsAt(),prior.employeeIds(),d.startsAt(),d.employeeIds(),clock.instant());
    } else SchedulePolicy.create(user,d.startsAt(),clock.instant());
    var retainedHistorical=prior!=null && SchedulePolicy.manager(user) && prior.startsAt().isBefore(clock.instant()) && d.startsAt().isBefore(clock.instant())?prior.employeeIds():List.<UUID>of();
    if (!repo.employeesValid(d.employeeIds(),retainedHistorical)) invalid("Choose active employees. Existing inactive employees may be retained only on historical entries.");
    if(d.xeroContactId()!=null)repo.contactTenant(d.entityId(),d.xeroContactId());
    if (d.kind().equals("OPERATIONAL")) {
      if (d.employeeIds().size()!=1) invalid("An operational job has exactly one worker.");
      if (prior==null?repo.job(d.entityId(),d.jobId()).isEmpty():!repo.existingJob(d.entityId(),d.jobId())) invalid("Choose an existing active vWork job for this entity.");
      if (!repo.sameJobWorker(d.jobId(),id,d.employeeIds().getFirst())) invalid("Every work period for this job must use the same worker.");
    }
    var conflicts=repo.conflicts(id,d.startsAt(),d.endsAt(),d.employeeIds());
    String acknowledgement=conflicts.isEmpty()?null:hash(json.writeValueAsString(conflicts));
    if (!conflicts.isEmpty() && !Objects.equals(acknowledgement,d.acknowledgement())) return new ScheduleSave(false,null,conflicts,acknowledgement);
    if (prior==null) repo.insert(id,d,actor(user),fingerprint); else repo.update(id,d,prior.version());
    var after=repo.find(id).orElseThrow();
    repo.event(id,actor(user),prior==null?"CREATED":"UPDATED",prior,after,acknowledgement);
    if (after.kind().equals("OPERATIONAL")) repo.event(id,actor(user),"SYNC_FAILED",prior,after,null);
    return new ScheduleSave(true,after,conflicts,acknowledgement);
  }
  @Transactional
  public ScheduleEntry complete(CurrentUser user,UUID id,int version) {
    repo.lock(); var before=accessible(user,id); workflow(user,before);
    repo.lockContext(before.entityId());
    if (Set.of("AWAITING_QUOTE","QUOTED").contains(before.status())) return before;
    if (!before.status().equals("SCHEDULED")) invalid("Only a scheduled appointment can be completed.");
    if (before.version()!=version) changed();
    var after=repo.workflow(id,"AWAITING_QUOTE",null,version);
    repo.createTask(id,before.responsibleId()); repo.event(id,actor(user),"COMPLETED",before,after,null); return after;
  }
  @Transactional
  public ScheduleEntry linkQuote(CurrentUser user,UUID id,int version,UUID quote) {
    repo.lock(); var before=accessible(user,id); workflow(user,before);
    repo.lockContext(before.entityId());
    if (quote==null || !repo.validQuote(before.entityId(),quote)) invalid("Choose an existing quote from the same entity and current Xero connection.");
    if (before.status().equals("QUOTED") && quote.equals(before.quoteItemId())) return before;
    if (!before.status().equals("AWAITING_QUOTE")) invalid("Complete the appointment before linking a quote. Quote corrections require review.");
    if (before.version()!=version) changed();
    var after=repo.workflow(id,"QUOTED",quote,version);
    repo.closeTask(id,"COMPLETED"); repo.event(id,actor(user),"QUOTE_LINKED",before,after,null); return after;
  }
  @Transactional
  public ScheduleEntry cancel(CurrentUser user,UUID id,int version) {
    repo.lock(); var before=accessible(user,id);
    repo.lockContext(before.entityId());
    SchedulePolicy.edit(user,before.startsAt(),before.employeeIds(),before.startsAt(),before.employeeIds(),clock.instant());
    if (before.status().equals("CANCELLED")) return before;
    if (before.status().equals("QUOTED")) invalid("A quoted appointment cannot be cancelled. Its linked quote is retained.");
    if (before.version()!=version) changed();
    var after=repo.workflow(id,"CANCELLED",null,version);
    repo.closeTask(id,"CANCELLED"); repo.event(id,actor(user),"CANCELLED",before,after,null); return after;
  }
  private void workflow(CurrentUser user,ScheduleEntry entry) {
    if (!entry.kind().equals("QUOTING")) invalid("Only quoting appointments have a quote preparation workflow.");
    SchedulePolicy.workflow(user,entry.responsibleId());
  }
  private ScheduleEntry accessible(CurrentUser user,UUID id) {
    SchedulePolicy.active(user); var row=repo.find(id).orElseThrow(()->new ApiFailure(HttpStatus.NOT_FOUND,"RECORD_UNAVAILABLE","Schedule entry unavailable.")); access(user,row.entityId()); return row;
  }
  private void access(CurrentUser user,UUID entity) { SchedulePolicy.active(user); entities.get(user,entity); if (!repo.connected(entity)) invalid("Choose a connected, active entity."); }
  private ScheduleDraft validate(ScheduleDraft d) {
    if (d==null || d.entityId()==null || !Set.of("QUOTING","OPERATIONAL").contains(Objects.requireNonNullElse(d.kind(),"")) || d.startsAt()==null || d.endsAt()==null || !d.endsAt().isAfter(d.startsAt())
        || d.employeeIds()==null || d.employeeIds().isEmpty() || d.employeeIds().size()>100 || d.employeeIds().stream().anyMatch(Objects::isNull)
        || new HashSet<>(d.employeeIds()).size()!=d.employeeIds().size() || d.version() < -1) invalid("Check activity, dates and employee allocations.");
    boolean quoting=d.kind().equals("QUOTING");
    if ((quoting && (d.jobId()!=null || d.responsibleId()==null || !d.employeeIds().contains(d.responsibleId()))) || (!quoting && (d.jobId()==null || d.responsibleId()!=null))) invalid("Check the job or responsible employee.");
    String customer=quoting?text(d.customerName(),500,true):"From vWork job";
    String contact=text(d.contactDetails(),2000,quoting);
    String site=text(d.siteAddress(),2000,quoting);
    if(!quoting&&contact.isEmpty())contact="Not recorded in local job";
    if(!quoting&&site.isEmpty())site="Not recorded in local job";
    String description=quoting?text(d.description(),4000,true):"From vWork job";
    return new ScheduleDraft(d.entityId(),d.kind(),d.jobId(),customer,contact,site,description,text(d.notes(),4000,false),d.startsAt(),d.endsAt(),d.employeeIds().stream().sorted().toList(),d.responsibleId(),d.version(),d.acknowledgement(),d.xeroContactId());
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
