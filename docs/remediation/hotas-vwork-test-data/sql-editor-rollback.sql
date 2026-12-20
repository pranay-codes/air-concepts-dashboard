-- Undoes one run of sql-editor-cleanup.sql. Stop the backend first, paste the WHOLE file and run it once.
set timezone = 'Pacific/Auckland';
set lock_timeout = '5s';
begin;
drop table if exists rollback_report;

-- SETTING: the archive name the cleanup run reported.
create temp table rollback_settings (archive text) on commit drop;
insert into rollback_settings values ('remediation_hotas_YYYYMMDD_HHMMSS');

do $$
declare wanted text := (select archive from rollback_settings);
begin
  if wanted !~ '^remediation_hotas_[0-9]{8}_[0-9]{6}$' or to_regnamespace(wanted) is null then
    raise exception 'Unknown archive %. Available: %', wanted,
      (select coalesce(string_agg(nspname, ', ' order by nspname), 'none') from pg_namespace where nspname like 'remediation_hotas_%');
  end if;
  execute format('alter schema %I rename to remediation_hotas_vwork', wanted);
end $$;

-- Parent-first inserts. Safe to repeat: existing rows are skipped.
do $$
declare t text;
begin
  foreach t in array array['vwork_jobs','schedule_entries','schedule_assignments','schedule_preparation_tasks','schedule_events',
    'schedule_draft_quote_operations','service_request_quote_preparations','vwork_job_events','vwork_job_operations',
    'vwork_job_sheets','vwork_job_notes','vwork_job_notifications','vwork_webhook_events'] loop
    execute format('insert into public.%I select * from remediation_hotas_vwork.%I on conflict do nothing', t, t);
  end loop;
end $$;

update public.work_items w set
  stage = a.stage, vwork_job_id = a.vwork_job_id, vwork_job_number = a.vwork_job_number, vwork_status = a.vwork_status,
  technician_name = a.technician_name, scheduled_start = a.scheduled_start, completed_at = a.completed_at,
  technician_notes = a.technician_notes, vwork_search_state = a.vwork_search_state, vwork_job_issue = a.vwork_job_issue,
  attention_codes = a.attention_codes, stage_entered_at = a.stage_entered_at, late_after = a.late_after,
  updated_at = now(), version = w.version + 1
from remediation_hotas_vwork.work_items a
where w.id = a.id and w.vwork_job_id is null;

update public.vwork_jobs j set vwork_deleted = false, updated_at = now(), version = j.version + 1
from remediation_hotas_vwork.marked_jobs m where j.id = m.id and j.vwork_deleted;

create temp table rollback_report as
select a.quote_number as quote_not_restored, a.vwork_job_id as archived_job, w.vwork_job_id as current_job
from remediation_hotas_vwork.work_items a join public.work_items w on w.id = a.id
where w.vwork_job_id is distinct from a.vwork_job_id;

do $$
begin
  execute format('alter schema remediation_hotas_vwork rename to %I', (select archive from rollback_settings));
end $$;
commit;

-- No rows means everything was restored.
select * from rollback_report;
