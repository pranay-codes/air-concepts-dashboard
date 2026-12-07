package com.airconcepts.dashboard.vworkjobs;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JobSheetRepository {
  public record Delivery(UUID id, UUID entity, UUID job, UUID tenant, UUID invoice, String vworkJobId, int attempt, Integer uploadSize, String uploadSha256, UUID claimToken, UUID attachmentId) {}
  public enum Action { CREATE, RECREATE }
  public enum Status { PENDING, ATTACHED, FAILED, UNKNOWN }
  @io.swagger.v3.oas.annotations.media.Schema(name = "VworkJobSheetStatus", requiredProperties = {"status", "retryScheduled"})
  public record View(Status status, String error, boolean retryScheduled) {}
  private static final String LINK = """
      j.id=s.job_id and j.entity_id=s.entity_id and j.xero_invoice_id=s.invoice_id and j.invoice_tenant_id=s.tenant_id
      """;
  private final JdbcTemplate jdbc;

  public JobSheetRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public void enqueue(UUID entity, UUID job, UUID tenant, UUID invoice) {
    jdbc.update("""
        insert into public.vwork_job_sheets(entity_id,job_id,tenant_id,invoice_id) values (?,?,?,?)
        on conflict (entity_id,job_id,tenant_id,invoice_id) do nothing
        """, entity, job, tenant, invoice);
  }

  public View view(UUID entity, String job) {
    return jdbc.query("select s.status,s.last_error,s.next_attempt_at is not null from public.vwork_job_sheets s join public.vwork_jobs j on " + LINK
        + "where j.entity_id=? and j.vwork_job_id=?", (row, n) ->
        new View(Status.valueOf(row.getString(1)), row.getString(2), row.getBoolean(3)), entity, job).stream().findFirst().orElse(null);
  }

  public boolean retry(UUID entity, String job) {
    return jdbc.update("""
        update public.vwork_job_sheets s set status='PENDING',last_error=null,upstream_status=null,attempts=0,next_attempt_at=now(),claim_token=null
        from public.vwork_jobs j where
        """ + LINK + "and j.entity_id=? and j.vwork_job_id=? and s.status in ('FAILED','UNKNOWN')"
        + " and (s.upstream_status is distinct from 429 or s.next_attempt_at is null or s.next_attempt_at<=now())", entity, job) == 1;
  }

  public boolean request(UUID entity, String job, UUID invoice, Action action) {
    if (action == Action.CREATE) return jdbc.update("""
        insert into public.vwork_job_sheets(entity_id,job_id,tenant_id,invoice_id)
        select j.entity_id,j.id,j.invoice_tenant_id,j.xero_invoice_id from public.vwork_jobs j
        where j.entity_id=? and j.vwork_job_id=? and j.xero_invoice_id=? and j.invoice_tenant_id is not null
        on conflict (entity_id,job_id,tenant_id,invoice_id) do nothing
        """, entity, job, invoice) == 1;
    return jdbc.update("""
        update public.vwork_job_sheets s set status='PENDING',last_error=null,upstream_status=null,attempts=0,
          next_attempt_at=now(),claim_token=null,replacement_attachment_id=s.attachment_id,attachment_id=null,
          upload_size=null,upload_sha256=null
        from public.vwork_jobs j where
        """ + LINK + "and j.entity_id=? and j.vwork_job_id=? and j.xero_invoice_id=? and s.status='ATTACHED'", entity, job, invoice) == 1;
  }

  public Optional<Delivery> claim(Instant lease) {
    return jdbc.query("""
        with due as (
          select s.id,j.vwork_job_id from public.vwork_job_sheets s join public.vwork_jobs j on
        """ + LINK + """
          where s.next_attempt_at<=now() order by s.next_attempt_at,s.id limit 1 for update of s skip locked
        )
        update public.vwork_job_sheets s set attempts=s.attempts+1,status='PENDING',next_attempt_at=?,claim_token=gen_random_uuid()
        from due where s.id=due.id
        returning s.id,s.entity_id,s.job_id,s.tenant_id,s.invoice_id,due.vwork_job_id,s.attempts,s.upload_size,s.upload_sha256,s.claim_token,s.replacement_attachment_id
        """, (row, n) -> new Delivery(row.getObject(1, UUID.class), row.getObject(2, UUID.class), row.getObject(3, UUID.class),
        row.getObject(4, UUID.class), row.getObject(5, UUID.class), row.getString(6), row.getInt(7), row.getObject(8, Integer.class), row.getString(9), row.getObject(10, UUID.class), row.getObject(11, UUID.class)),
        Timestamp.from(lease)).stream().findFirst();
  }

  public boolean startUpload(Delivery delivery, int size, String sha256) {
    return jdbc.update("update public.vwork_job_sheets s set upload_size=?,upload_sha256=? from public.vwork_jobs j where "
        + LINK + "and s.id=? and s.claim_token=? and s.status='PENDING'",
        size, sha256, delivery.id(), delivery.claimToken()) == 1;
  }

  public void attached(Delivery delivery, UUID attachment) {
    jdbc.update("""
        update public.vwork_job_sheets set status='ATTACHED',attachment_id=?,replacement_attachment_id=null,next_attempt_at=null,last_error=null,upstream_status=null,claim_token=null
        where id=? and claim_token=? and status='PENDING'
        """, attachment, delivery.id(), delivery.claimToken());
  }

  public void failed(Delivery delivery, boolean unknown, String error, Integer upstream, Instant next) {
    jdbc.update("""
        update public.vwork_job_sheets set status=?,last_error=?,upstream_status=?,next_attempt_at=?,claim_token=null,
          upload_size=case when ? then upload_size else null end,
          upload_sha256=case when ? then upload_sha256 else null end
        where id=? and claim_token=? and status='PENDING'
        """, unknown ? "UNKNOWN" : "FAILED", error, upstream, next == null ? null : Timestamp.from(next),
        unknown, unknown, delivery.id(), delivery.claimToken());
  }
}
