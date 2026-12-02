package com.airconcepts.dashboard.vworkjobs;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Durable inbox for webhook events, so a delivery is acknowledged only after it is safely stored. */
@Repository
public class VworkWebhookInbox {
  public record Due(UUID id, String jobId, int attempts) {}
  private final JdbcTemplate jdbc;
  public VworkWebhookInbox(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** @return true when the event is new; false when the same delivery was already stored */
  public boolean store(String dedupeKey, VworkWebhookEvent event, byte[] body, boolean supported) {
    String status = supported && event != null && event.jobId() != null ? "RECEIVED" : "IGNORED";
    String reason = event == null ? "UNSUPPORTED_FORMAT" : event.jobId() == null ? "NO_JOB" : null;
    return jdbc.update("""
        insert into public.vwork_webhook_events(dedupe_key,event_type,resource,resource_id,job_id,event_time,payload,status,last_error,
          next_attempt_at,processed_at)
        values (?,?,?,?,?,?,?,?,?,case when ?='RECEIVED' then now() else null end,case when ?='RECEIVED' then null else now() end)
        on conflict (dedupe_key) do nothing
        """, dedupeKey, event == null ? null : event.eventType(), event == null ? null : event.resource(),
        event == null ? null : event.resourceId(), event == null ? null : event.jobId(),
        event == null || event.eventTime() == null ? null : Timestamp.from(event.eventTime()), new String(body, StandardCharsets.UTF_8),
        status, reason, status, status) == 1;
  }

  /** Takes a batch with a short lease; another instance's batch is skipped, never repeated. */
  public List<Due> claim(int limit, Instant lease) {
    return jdbc.query("""
        update public.vwork_webhook_events e set attempts=e.attempts+1,next_attempt_at=?
        where e.id in (select x.id from public.vwork_webhook_events x where x.status in ('RECEIVED','FAILED') and x.attempts<10
          and (x.next_attempt_at is null or x.next_attempt_at<=now()) order by x.received_at limit ? for update skip locked)
        returning e.id,e.job_id,e.attempts
        """, (rs, n) -> new Due(rs.getObject("id", UUID.class), rs.getString("job_id"), rs.getInt("attempts")), Timestamp.from(lease), limit);
  }
  public void processed(List<UUID> ids) {
    for (UUID id : ids) jdbc.update("update public.vwork_webhook_events set status='PROCESSED',processed_at=now(),last_error=null,next_attempt_at=null where id=?", id);
  }
  public void failed(List<UUID> ids, String code, Instant next) {
    for (UUID id : ids) jdbc.update("update public.vwork_webhook_events set status='FAILED',last_error=?,next_attempt_at=? where id=?", code, Timestamp.from(next), id);
  }
  public void ignored(List<UUID> ids, String code) {
    for (UUID id : ids) jdbc.update("update public.vwork_webhook_events set status='IGNORED',processed_at=now(),last_error=?,next_attempt_at=null where id=?", code, id);
  }
  public int purge(Instant olderThan) {
    return jdbc.update("delete from public.vwork_webhook_events where status in ('PROCESSED','IGNORED') and processed_at<?", Timestamp.from(olderThan));
  }
}
