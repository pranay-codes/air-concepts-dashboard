package com.airconcepts.dashboard.vworkjobs;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Persistence for the notes written back to vWork. One row per job, kind and invoice. */
@Repository
public class VworkJobNoteRepository {
  public record Note(UUID id, UUID entityId, UUID jobId, String vworkJobId, VworkJobNoteService.Kind kind, String body, String status, int attempts) {}
  private final JdbcTemplate jdbc;
  public VworkJobNoteRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** Records the wish to write the note; the unique key makes a repeat return the existing row. */
  public UUID enqueue(UUID entity, UUID job, VworkJobNoteService.Kind kind, UUID invoice, String body, UUID requestedBy) {
    if (invoice == null) {
      // GL-VJ-06: a manual mark with no invoice to name. The partial unique index keeps it to one note per job and kind.
      jdbc.update("""
          insert into public.vwork_job_notes(entity_id,job_id,kind,xero_invoice_id,body,requested_by,next_attempt_at)
          values (?,?,?,null,?,?,now()) on conflict (job_id,kind) where xero_invoice_id is null do nothing
          """, entity, job, kind.name(), body, requestedBy);
      return jdbc.queryForObject("select id from public.vwork_job_notes where job_id=? and kind=? and xero_invoice_id is null",
          UUID.class, job, kind.name());
    }
    jdbc.update("""
        insert into public.vwork_job_notes(entity_id,job_id,kind,xero_invoice_id,body,requested_by,next_attempt_at)
        values (?,?,?,?,?,?,now()) on conflict (job_id,kind,xero_invoice_id) do nothing
        """, entity, job, kind.name(), invoice, body, requestedBy);
    return jdbc.queryForObject("select id from public.vwork_job_notes where job_id=? and kind=? and xero_invoice_id=?",
        UUID.class, job, kind.name(), invoice);
  }

  public boolean isPosted(UUID noteId) {
    return Integer.valueOf(1).equals(jdbc.queryForObject("select count(*) from public.vwork_job_notes where id=? and status='POSTED'", Integer.class, noteId));
  }

  /** Makes an owed note due now for a person's retry. Returns false when it is not owed. */
  public boolean resetForRetry(UUID entity, UUID noteId) {
    return jdbc.update("""
        update public.vwork_job_notes set next_attempt_at=now(),updated_at=now()
        where id=? and entity_id=? and status in ('FAILED','UNKNOWN','PENDING')
        """, noteId, entity) == 1;
  }
  public boolean isPostedInEntity(UUID entity, UUID noteId) {
    return Integer.valueOf(1).equals(jdbc.queryForObject("select count(*) from public.vwork_job_notes where id=? and entity_id=? and status='POSTED'",
        Integer.class, noteId, entity));
  }

  /** The lease: only one caller moves a note from owed to in-flight. */
  public Optional<Note> claim(UUID noteId, boolean manual, int automaticAttempts, Instant lease) {
    return jdbc.query("""
        with claimed as (
          update public.vwork_job_notes n set attempts=n.attempts+1,next_attempt_at=?,updated_at=now()
          where n.id=? and n.status in ('PENDING','FAILED','UNKNOWN') and (n.next_attempt_at is null or n.next_attempt_at<=now())
            and (?::boolean or n.attempts<?)
          returning n.id,n.entity_id,n.job_id,n.kind,n.body,n.status,n.attempts)
        select c.id,c.entity_id,c.job_id,j.vwork_job_id,c.kind,c.body,c.status,c.attempts
        from claimed c join public.vwork_jobs j on j.id=c.job_id
        """, (rs, n) -> new Note(rs.getObject("id", UUID.class), rs.getObject("entity_id", UUID.class), rs.getObject("job_id", UUID.class),
        rs.getString("vwork_job_id"), VworkJobNoteService.Kind.valueOf(rs.getString("kind")), rs.getString("body"), rs.getString("status"),
        rs.getInt("attempts")), Timestamp.from(lease), noteId, manual, automaticAttempts).stream().findFirst();
  }

  public void markPosted(Note note) {
    jdbc.update("update public.vwork_job_notes set status='POSTED',posted_at=now(),last_error=null,next_attempt_at=null,updated_at=now() where id=?", note.id());
    jdbc.update("""
        insert into public.vwork_job_events(entity_id,job_id,source,event_type,result,after)
        values (?,?,'SYSTEM','NOTE_POSTED',?,jsonb_build_object('value',cast(? as text)))
        """, note.entityId(), note.jobId(), note.kind().name(), note.kind().name());
  }

  public void markFailed(UUID noteId, boolean unknown, String code, Instant next) {
    jdbc.update("update public.vwork_job_notes set status=?,last_error=?,next_attempt_at=?,updated_at=now() where id=?",
        unknown ? "UNKNOWN" : "FAILED", code, Timestamp.from(next), noteId);
  }

  /** Notes still owed that automatic retry may attempt now. */
  public List<UUID> due(int automaticAttempts, int limit) {
    return jdbc.queryForList("""
        select id from public.vwork_job_notes where status in ('PENDING','FAILED','UNKNOWN') and attempts<?
          and (next_attempt_at is null or next_attempt_at<=now()) order by next_attempt_at nulls first,created_at limit ?
        """, UUID.class, automaticAttempts, limit);
  }
}
