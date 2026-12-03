package com.airconcepts.dashboard.xero;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** GL-XB-03/04: how far each organisation's changed-since reads have got, tied to the Xero organisation read. */
@Repository
public class XeroSyncCursors {
  public enum Kind { INVOICES, QUOTES }
  public record Cursor(UUID tenantId, Instant syncedTo, Instant fullAt) {}
  private final JdbcTemplate jdbc;
  public XeroSyncCursors(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public Optional<Cursor> find(UUID entity, Kind kind) {
    return jdbc.query("select tenant_id,synced_to,full_at from public.xero_sync_cursors where entity_id=? and kind=?",
        (r, n) -> new Cursor(r.getObject("tenant_id", UUID.class), instant(r.getTimestamp("synced_to")),
            instant(r.getTimestamp("full_at"))), entity, kind.name()).stream().findFirst();
  }

  /** Recorded before a refresh, successful or not, so a failing organisation waits its interval before the next try. */
  public void attempted(UUID entity, Kind kind, Instant at) {
    jdbc.update("insert into public.xero_sync_cursors(entity_id,kind,attempted_at) values (?,?,?) "
        + "on conflict (entity_id,kind) do update set attempted_at=excluded.attempted_at", entity, kind.name(), Timestamp.from(at));
  }

  /** Only after a complete read. A null fullAt keeps the last full read of the same Xero organisation. */
  public void synced(UUID entity, Kind kind, UUID tenant, Instant syncedTo, Instant fullAt) {
    jdbc.update("insert into public.xero_sync_cursors as c(entity_id,kind,tenant_id,synced_to,full_at) values (?,?,?,?,?) "
        + "on conflict (entity_id,kind) do update set tenant_id=excluded.tenant_id,synced_to=excluded.synced_to,"
        + "full_at=coalesce(excluded.full_at,case when c.tenant_id=excluded.tenant_id then c.full_at end)",
        entity, kind.name(), tenant, Timestamp.from(syncedTo), fullAt == null ? null : Timestamp.from(fullAt));
  }

  private static Instant instant(Timestamp value) { return value == null ? null : value.toInstant(); }
}
