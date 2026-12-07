package com.airconcepts.dashboard.vworkjobs;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The reserve-before-call ledger for draft invoice creation. No payloads or credentials are stored. */
@Repository
public class VworkJobOperationRepository {
  public record Op(UUID id, String status, int attempt, Instant requestedAt, UUID confirmedInvoiceId) {
    public Op(UUID id, String status, int attempt, Instant requestedAt) { this(id, status, attempt, requestedAt, null); }
  }
  private final JdbcTemplate jdbc;
  public VworkJobOperationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public Optional<Op> latest(UUID job) {
    return jdbc.query("select id,status,attempt,requested_at,create_confirmed_invoice_id from public.vwork_job_operations where job_id=? and kind='XERO_CREATE_INVOICE' order by attempt desc limit 1",
        (rs, n) -> new Op(rs.getObject("id", UUID.class), rs.getString("status"), rs.getInt("attempt"), rs.getTimestamp("requested_at").toInstant(), rs.getObject("create_confirmed_invoice_id", UUID.class)), job)
        .stream().findFirst();
  }
  public void reserve(UUID id, UUID entity, UUID job, int attempt, String lookup, String fingerprint, UUID actor) {
    jdbc.update("""
        insert into public.vwork_job_operations(id,entity_id,job_id,kind,status,attempt,lookup_reference,request_fingerprint,requested_by)
        values (?,?,?,'XERO_CREATE_INVOICE','PENDING',?,?,?,?)
        """, id, entity, job, attempt, lookup, fingerprint, actor);
  }
  public int markCreateConfirmed(UUID op, UUID invoice) {
    return jdbc.update("update public.vwork_job_operations set create_confirmed_invoice_id=? where id=? and status='PENDING'", invoice, op);
  }

  public int complete(UUID op, String outcome, UUID invoice) {
    return jdbc.update("""
        update public.vwork_job_operations set status='SUCCEEDED',outcome=?,external_id=?,completed_at=now(),error_code=null,upstream_status=null
        where id=? and status in ('PENDING','UNKNOWN')
        """, outcome, invoice, op);
  }
  public int fail(UUID op, String code) {
    return fail(op, code, null);
  }
  public int fail(UUID op, String code, Integer upstreamStatus) {
    return jdbc.update("update public.vwork_job_operations set status='FAILED',error_code=?,upstream_status=?,completed_at=now() where id=? and status in ('PENDING','UNKNOWN')",
        code, upstreamStatus, op);
  }
  public int unknown(UUID op) {
    return unknown(op, null, null);
  }
  public int unknown(UUID op, String code, Integer upstreamStatus) {
    return jdbc.update("update public.vwork_job_operations set status='UNKNOWN',error_code=?,upstream_status=?,completed_at=null where id=? and status='PENDING'",
        code, upstreamStatus, op);
  }
  static Timestamp ts(Instant at) { return at == null ? null : Timestamp.from(at); }
}
