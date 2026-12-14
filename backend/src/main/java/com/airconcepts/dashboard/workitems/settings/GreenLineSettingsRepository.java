package com.airconcepts.dashboard.workitems.settings;

import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.time.WorkingDays;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Called inside a service transaction; staff administration uses the same advisory lock. */
@Repository
public class GreenLineSettingsRepository {
  public record Settings(UUID entityId, boolean enabled, UUID defaultOwnerId, UUID serviceManagerId,
      int lateThresholdWorkingDays, int backfillDays, Boolean automaticSyncEnabled, Integer automaticSyncIntervalMinutes,
      Integer invoiceRecheckMinutes, Boolean autoDraftInvoiceEnabled, Integer quoteRetentionDays) {
    public Settings(UUID entityId, boolean enabled, UUID defaultOwnerId, UUID serviceManagerId,
        int lateThresholdWorkingDays, int backfillDays, Boolean automaticSyncEnabled, Integer automaticSyncIntervalMinutes,
        Integer invoiceRecheckMinutes, Boolean autoDraftInvoiceEnabled) {
      this(entityId, enabled, defaultOwnerId, serviceManagerId, lateThresholdWorkingDays, backfillDays,
          automaticSyncEnabled, automaticSyncIntervalMinutes, invoiceRecheckMinutes, autoDraftInvoiceEnabled, 90);
    }
    public Settings(UUID entityId, boolean enabled, UUID defaultOwnerId, UUID serviceManagerId,
        int lateThresholdWorkingDays, int backfillDays) {
      this(entityId, enabled, defaultOwnerId, serviceManagerId, lateThresholdWorkingDays, backfillDays, false, 10, 30);
    }
    /** GL-VJ-12: automatic draft invoices default to on. */
    public Settings(UUID entityId, boolean enabled, UUID defaultOwnerId, UUID serviceManagerId,
        int lateThresholdWorkingDays, int backfillDays, Boolean automaticSyncEnabled, Integer automaticSyncIntervalMinutes,
        Integer invoiceRecheckMinutes) {
      this(entityId, enabled, defaultOwnerId, serviceManagerId, lateThresholdWorkingDays, backfillDays, automaticSyncEnabled,
          automaticSyncIntervalMinutes, invoiceRecheckMinutes, true);
    }
    public static Settings defaults(UUID entityId) { return new Settings(entityId, false, null, null, 2, 90, false, 10, 30, true); }
  }

  private final JdbcTemplate jdbc;
  public GreenLineSettingsRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public Optional<Role> lockActor(UUID actor) {
    jdbc.execute("select pg_advisory_xact_lock(150016)");
    return findStaffRole(actor);
  }

  public Optional<Role> findStaffRole(UUID id) {
    return jdbc.query("select role from public.staff_users where id=? and active",
        (row, index) -> Role.valueOf(row.getString("role")), id).stream().findFirst();
  }

  public boolean lockEntity(UUID entity) {
    return !jdbc.query("select id from public.entities where id=? and archived_at is null for share",
        (row, index) -> row.getObject("id", UUID.class), entity).isEmpty();
  }

  public boolean entityExists(UUID entity) {
    return Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists(select 1 from public.entities where id=? and archived_at is null)", Boolean.class, entity));
  }

  public Optional<Settings> get(UUID entity) {
    return jdbc.query("""
        select entity_id,enabled,default_owner_id,service_manager_id,late_threshold_working_days,backfill_days,
          automatic_sync_enabled,automatic_sync_interval_minutes,invoice_recheck_minutes,auto_draft_invoice_enabled,quote_retention_days
        from public.green_line_entity_settings where entity_id=?
        """, (row, index) -> new Settings(row.getObject("entity_id", UUID.class), row.getBoolean("enabled"),
        row.getObject("default_owner_id", UUID.class), row.getObject("service_manager_id", UUID.class),
        row.getInt("late_threshold_working_days"), row.getInt("backfill_days"), row.getBoolean("automatic_sync_enabled"),
        row.getInt("automatic_sync_interval_minutes"), row.getInt("invoice_recheck_minutes"),
        row.getBoolean("auto_draft_invoice_enabled"), row.getInt("quote_retention_days")), entity).stream().findFirst();
  }

  public void save(Settings settings, UUID actor) {
    jdbc.update("""
        insert into public.green_line_entity_settings(entity_id,enabled,default_owner_id,service_manager_id,
          late_threshold_working_days,backfill_days,updated_by,automatic_sync_enabled,automatic_sync_interval_minutes,automatic_sync_next_at,invoice_recheck_minutes,
          auto_draft_invoice_enabled,quote_retention_days)
        values (?,?,?,?,?,?,?,?,?,case when cast(? as boolean) then now() + cast(? as integer) * interval '1 minute' end,?,?,?)
        on conflict (entity_id) do update set enabled=excluded.enabled,default_owner_id=excluded.default_owner_id,
          service_manager_id=excluded.service_manager_id,late_threshold_working_days=excluded.late_threshold_working_days,
          backfill_days=excluded.backfill_days,updated_by=excluded.updated_by,updated_at=now(),
          automatic_sync_next_at=case when not excluded.automatic_sync_enabled then null
            when not green_line_entity_settings.automatic_sync_enabled
              or green_line_entity_settings.automatic_sync_interval_minutes <> excluded.automatic_sync_interval_minutes
            then excluded.automatic_sync_next_at else green_line_entity_settings.automatic_sync_next_at end,
          automatic_sync_enabled=excluded.automatic_sync_enabled,
          automatic_sync_interval_minutes=excluded.automatic_sync_interval_minutes,
          invoice_recheck_minutes=excluded.invoice_recheck_minutes,
          auto_draft_invoice_enabled=excluded.auto_draft_invoice_enabled,quote_retention_days=excluded.quote_retention_days
        """, settings.entityId(), settings.enabled(), settings.defaultOwnerId(), settings.serviceManagerId(),
        settings.lateThresholdWorkingDays(), settings.backfillDays(), actor, settings.automaticSyncEnabled(),
        settings.automaticSyncIntervalMinutes(), settings.automaticSyncEnabled(), settings.automaticSyncIntervalMinutes(),
        settings.invoiceRecheckMinutes(), !Boolean.FALSE.equals(settings.autoDraftInvoiceEnabled()), settings.quoteRetentionDays());
  }

  /**
   * GL-VJ-12: whether quote-linked jobs that become Ready to Invoice get a draft invoice automatically. An organisation
   * with no settings row, or with Green Line disabled, creates nothing automatically.
   */
  public boolean autoDraftInvoiceEnabled(UUID entity) {
    return Boolean.TRUE.equals(jdbc.query("""
        select enabled and auto_draft_invoice_enabled from public.green_line_entity_settings where entity_id=?
        """, (row, index) -> row.getBoolean(1), entity).stream().findFirst().orElse(false));
  }

  public void auditSettings(UUID entity, UUID actor, Settings before, Settings after) {
    jdbc.update("""
        insert into public.work_item_events(entity_id,actor_id,source,event_type,before,after)
        values (?,?,'USER','SETTINGS_CHANGED',
          jsonb_build_object('enabled',cast(? as boolean),'defaultOwnerId',cast(? as uuid),
            'serviceManagerId',cast(? as uuid),'lateThresholdWorkingDays',cast(? as integer),'backfillDays',cast(? as integer),
            'automaticSyncEnabled',cast(? as boolean),'automaticSyncIntervalMinutes',cast(? as integer),
            'invoiceRecheckMinutes',cast(? as integer),'autoDraftInvoiceEnabled',cast(? as boolean),
            'quoteRetentionDays',cast(? as integer)),
          jsonb_build_object('enabled',cast(? as boolean),'defaultOwnerId',cast(? as uuid),
            'serviceManagerId',cast(? as uuid),'lateThresholdWorkingDays',cast(? as integer),'backfillDays',cast(? as integer),
            'automaticSyncEnabled',cast(? as boolean),'automaticSyncIntervalMinutes',cast(? as integer),
            'invoiceRecheckMinutes',cast(? as integer),'autoDraftInvoiceEnabled',cast(? as boolean),
            'quoteRetentionDays',cast(? as integer)))
        """, entity, actor, before.enabled(), before.defaultOwnerId(), before.serviceManagerId(),
        before.lateThresholdWorkingDays(), before.backfillDays(), before.automaticSyncEnabled(), before.automaticSyncIntervalMinutes(), before.invoiceRecheckMinutes(),
        before.autoDraftInvoiceEnabled(), before.quoteRetentionDays(),
        after.enabled(), after.defaultOwnerId(), after.serviceManagerId(), after.lateThresholdWorkingDays(), after.backfillDays(),
        after.automaticSyncEnabled(), after.automaticSyncIntervalMinutes(), after.invoiceRecheckMinutes(), after.autoDraftInvoiceEnabled(), after.quoteRetentionDays());
  }

  /** Update only currently unowned items and append an event for every assignment. */
  public void fillUnowned(UUID entity, UUID actor, UUID defaultOwner, UUID serviceManager) {
    lockCurrentMapping(entity);
    if (serviceManager != null) assignUnowned(entity, actor, serviceManager, true);
    if (defaultOwner != null) {
      assignUnowned(entity, actor, defaultOwner, false);
      assignUnownedJobs(entity, actor, defaultOwner);
    }
  }

  /** GL-VJ-04: outstanding invoicing actions with no assignee go to the Financial admin, each with an audit event. */
  private void assignUnownedJobs(UUID entity, UUID actor, UUID owner) {
    jdbc.update("""
        with assigned as (
          update public.vwork_jobs set owner_id=?,review_reason=case when review_reason='NO_FINANCIAL_ADMIN' then null else review_reason end,
            version=version+1,updated_at=now()
          where entity_id=? and owner_id is null and invoicing_status in ('READY_TO_INVOICE','INVOICE_CREATED') returning id
        )
        insert into public.vwork_job_events(entity_id,job_id,actor_id,source,event_type,result,after)
        select ?,id,?,'USER','OWNER_ASSIGNED','ASSIGNED',jsonb_build_object('value',cast(? as text)) from assigned
        """, owner, entity, entity, actor, owner.toString());
  }

  private void assignUnowned(UUID entity, UUID actor, UUID owner, boolean manager) {
    String stages = manager ? "('TO_SCHEDULE')" : "('QUOTED')";
    // The stage list is a fixed server-side constant; no user-controlled SQL is interpolated.
    jdbc.update("""
        with assigned as (
          update public.work_items set owner_id=?,
            attention_codes=array_remove(array_remove(array_remove(attention_codes,'NO_SERVICE_MANAGER'),
              'NO_DEFAULT_OWNER'),'OWNER_INACTIVE'),version=version+1,updated_at=now()
          where entity_id=? and owner_id is null and stage in %s
            and exists(select 1 from public.xero_entity_connections c where c.entity_id=work_items.entity_id
              and c.tenant_id=work_items.xero_tenant_id) returning id,stage
        )
        insert into public.work_item_events(entity_id,work_item_id,actor_id,source,event_type,
          from_stage,to_stage,from_owner_id,to_owner_id)
        select ?,id,?,'USER','OWNER_ASSIGNED',stage,stage,null,? from assigned
        """.formatted(stages), owner, entity, entity, actor, owner);
  }

  private void lockCurrentMapping(UUID entity) {
    jdbc.queryForList("select entity_id from public.xero_entity_connections where entity_id=? for share", entity);
  }
}
