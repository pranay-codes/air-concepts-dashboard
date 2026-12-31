package com.airconcepts.dashboard.scheduling;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** FR-01: the reservation for a booking's one vWork job. Call each method in a short transaction, never around a provider call. */
@Repository
public class ScheduledJobRepository {
  /** The booking and the current service request details its job is created from. template is null until a Director chooses one; sentBefore: an earlier attempt reached vWork. */
  public record Claim(UUID id, UUID entityId, UUID requestId, String jobType, String reference, String requestReference,
      String contactName, String phone, String siteAddress, String issue, UUID contactId, UUID contactTenantId, String notes,
      String template, boolean sentBefore) {
    @Override public String toString() { return "ScheduledJobClaim[redacted]"; }
  }
  private final JdbcTemplate jdbc;
  public ScheduledJobRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  /**
   * Reserves one attempt. Empty when the job exists, another attempt is running, every day is cancelled, or an unconfirmed
   * attempt is too recent for vWork to be asked reliably whether it created the job.
   */
  public Optional<Claim> claim(UUID booking, Instant now, Duration unconfirmed, Duration abandoned) {
    jdbc.execute("select pg_advisory_xact_lock(150017)");
    int reserved = jdbc.update("""
        update public.schedule_job_operations o set status='PENDING',error_code=null,attempts=attempts+1,last_attempt_at=?,updated_at=now()
        where o.id=? and (o.status in ('QUEUED','FAILED') or (o.status='UNKNOWN' and o.last_attempt_at<=?)
            or (o.status='PENDING' and o.last_attempt_at<=?))
          and exists(select 1 from public.schedule_entries s where s.job_operation_id=o.id and s.status<>'CANCELLED')
        """, Timestamp.from(now), booking, Timestamp.from(now.minus(unconfirmed)), Timestamp.from(now.minus(abandoned)));
    if (reserved != 1) return Optional.empty();
    return jdbc.query("""
        select o.*,o.contact_id is not null sent_before,r.reference request_reference,r.contact_name,r.site_address request_site,r.issue_description,r.xero_contact_id,
          r.contact_tenant_id request_tenant,coalesce(nullif(btrim(r.contact_phone),''),nullif(btrim(r.contact_mobile),'')) phone,
          (select s.notes from public.schedule_entries s where s.job_operation_id=o.id and s.status<>'CANCELLED'
            order by s.starts_at,s.id limit 1) notes,
          (select t.template_ref from public.vwork_job_type_templates t join public.vwork_entity_templates assigned
              on assigned.entity_id=t.entity_id and assigned.template_ref=t.template_ref
            where t.entity_id=o.entity_id and t.job_type=o.job_type) template_ref
        from public.schedule_job_operations o join public.service_requests r on r.id=o.request_id and r.entity_id=o.entity_id
        where o.id=?
        """, (r, n) -> new Claim(r.getObject("id", UUID.class), r.getObject("entity_id", UUID.class), r.getObject("request_id", UUID.class),
        r.getString("job_type"), r.getString("reference"), r.getString("request_reference"), r.getString("contact_name"),
        r.getString("phone"), r.getString("request_site"), r.getString("issue_description"), r.getObject("xero_contact_id", UUID.class),
        r.getObject("request_tenant", UUID.class), r.getString("notes"), r.getString("template_ref"),
        r.getBoolean("sent_before")), booking).stream().findFirst();
  }

  /** The vWork groups mapped to the entity; exactly one is needed to create a job. */
  public List<String> groups(UUID entity) {
    return jdbc.queryForList("select group_id from public.vwork_entity_groups where entity_id=? order by group_id", String.class, entity);
  }
  public String entityName(UUID entity) {
    return jdbc.queryForObject("select display_name from public.entities where id=?", String.class, entity);
  }
  /** Keeps the details being sent, which the draft invoice later repeats. */
  public void sending(Claim claim) {
    jdbc.update("""
        update public.schedule_job_operations set contact_id=?,contact_tenant_id=?,description=?,site_address=?,updated_at=now()
        where id=? and status='PENDING'
        """, claim.contactId(), claim.contactTenantId(), claim.issue().strip(), claim.siteAddress().strip(), claim.id());
  }
  /** unknown: vWork may have created the job, so the next attempt looks it up before creating anything. */
  public void failed(UUID booking, String code, boolean unknown) {
    jdbc.update("update public.schedule_job_operations set status=?,error_code=?,updated_at=now() where id=? and status='PENDING'",
        unknown ? "UNKNOWN" : "FAILED", code, booking);
    jdbc.update("""
        update public.schedule_entries set sync_status='FAILED',sync_error=?,updated_at=now()
        where job_operation_id=? and job_id is null and status<>'CANCELLED'
        """, code, booking);
  }
  /** Links the recorded vWork job to the booking, its days and its service request. False when it is not this entity's job. */
  public boolean succeeded(Claim claim, String vworkJobId) {
    jdbc.execute("select pg_advisory_xact_lock(150017)");
    var jobs = jdbc.queryForList("""
        select id from public.vwork_jobs where entity_id=? and vwork_job_id=? and (service_request_id is null or service_request_id=?) for update
        """, UUID.class, claim.entityId(), vworkJobId, claim.requestId());
    if (jobs.size() != 1) return false;
    UUID job = jobs.getFirst();
    if (jdbc.update("update public.schedule_job_operations set status='SUCCEEDED',job_id=?,error_code=null,updated_at=now() where id=? and status='PENDING'",
        job, claim.id()) != 1) return false;
    jdbc.update("update public.vwork_jobs set service_request_id=?,updated_at=now() where id=?", claim.requestId(), job);
    jdbc.update("""
        update public.schedule_entries set job_id=?,sync_status='PENDING',sync_error=null,updated_at=now()
        where entity_id=? and job_operation_id=?
        """, job, claim.entityId(), claim.id());
    jdbc.update("""
        insert into public.service_request_events(entity_id,request_id,actor_id,source,event_type,before_value,after_value)
        values (?,?,null,'SYSTEM','LINKED','{}'::jsonb,jsonb_build_object('type','JOB','recordId',cast(? as text)))
        """, claim.entityId(), claim.requestId(), job);
    return true;
  }
}
