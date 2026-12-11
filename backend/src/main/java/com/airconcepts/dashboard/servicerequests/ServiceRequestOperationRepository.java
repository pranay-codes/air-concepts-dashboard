package com.airconcepts.dashboard.servicerequests;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reservation for a Xero contact creation (SR-INT-05). Unique indexes allow one unresolved attempt per request and per
 * customer name in an organisation. No payloads or credentials are stored.
 */
@Repository
public class ServiceRequestOperationRepository {
  public record Operation(UUID id, String status, int attempt, Instant requestedAt) {}

  private final JdbcTemplate jdbc;

  public ServiceRequestOperationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** The pending or unknown attempt, if any. */
  public Optional<Operation> active(UUID request) {
    return jdbc.query("""
        select id,status,attempt,requested_at from public.service_request_operations
        where request_id=? and kind='XERO_CREATE_CONTACT' and status in ('PENDING','UNKNOWN')
        """, (r, n) -> new Operation(r.getObject("id", UUID.class), r.getString("status"), r.getInt("attempt"),
        r.getTimestamp("requested_at").toInstant()), request).stream().findFirst();
  }

  public int attempts(UUID request) {
    return jdbc.queryForObject("select coalesce(max(attempt),0) from public.service_request_operations where request_id=?",
        Integer.class, request);
  }

  public void reserve(UUID id, UUID entity, UUID request, UUID tenant, String fingerprint, int attempt, UUID actor, Instant now) {
    jdbc.update("""
        insert into public.service_request_operations(id,entity_id,request_id,kind,status,attempt,tenant_id,request_fingerprint,
          requested_by,requested_at)
        values (?,?,?,'XERO_CREATE_CONTACT','PENDING',?,?,?,?,?)
        """, id, entity, request, attempt, tenant, fingerprint, actor, Timestamp.from(now));
  }

  public void succeed(UUID id, UUID contact, Instant now) {
    jdbc.update("""
        update public.service_request_operations set status='SUCCEEDED',external_id=?,completed_at=?,error_code=null,upstream_status=null
        where id=? and status in ('PENDING','UNKNOWN')
        """, contact, Timestamp.from(now), id);
  }

  public void fail(UUID id, String code, Integer upstream, Instant now) {
    jdbc.update("""
        update public.service_request_operations set status='FAILED',error_code=?,upstream_status=?,completed_at=?
        where id=? and status in ('PENDING','UNKNOWN')
        """, code, upstream, Timestamp.from(now), id);
  }

  public void unknown(UUID id, String code, Integer upstream) {
    jdbc.update("""
        update public.service_request_operations set status='UNKNOWN',error_code=?,upstream_status=? where id=? and status='PENDING'
        """, code, upstream, id);
  }
}
