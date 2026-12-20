-- Included by 03_cleanup.sql inside its transaction. Expects temp tables decisions, verification and run_settings.
-- Plain SQL. When run_settings.apply is false nothing in public or in the archive is touched.

-- Schema drift guard: stop if a table this script does not know about now references the rows being removed.
do $$
declare unknown text;
begin
  select string_agg(distinct conrelid::regclass::text, ', ') into unknown from pg_constraint
  where contype = 'f'
    and confrelid in ('public.vwork_jobs'::regclass, 'public.schedule_entries'::regclass)
    and conrelid::regclass::text not in ('vwork_job_events','vwork_job_notes','vwork_job_operations',
      'vwork_job_notifications','vwork_job_sheets','schedule_entries','schedule_assignments','schedule_preparation_tasks',
      'schedule_events','schedule_draft_quote_operations','service_request_quote_preparations',
      'public.vwork_job_events','public.vwork_job_notes','public.vwork_job_operations','public.vwork_job_notifications',
      'public.vwork_job_sheets','public.schedule_entries','public.schedule_assignments','public.schedule_preparation_tasks',
      'public.schedule_events','public.schedule_draft_quote_operations','public.service_request_quote_preparations');
  if unknown is not null then raise exception 'Unknown tables reference cleanup targets: %. Review the script.', unknown; end if;

  if (select count(*) from hotas) <> 1 then raise exception 'No single entity owns the HotAS vWork group'; end if;
  if exists (select 1 from decisions where decision not in ('DELETE','MARK_DELETED','KEEP')) then
    raise exception 'decision must be DELETE, MARK_DELETED or KEEP'; end if;
  -- A job belonging to another entity is never in scope.
  if exists (select 1 from decisions d join public.vwork_jobs j using (vwork_job_id)
             where d.decision <> 'KEEP' and j.entity_id <> (select id from hotas))
     or exists (select 1 from decisions d join public.work_items w using (vwork_job_id)
             where d.decision <> 'KEEP' and w.entity_id <> (select id from hotas)) then
    raise exception 'decisions.csv names a job owned by another entity'; end if;
end $$;

-- Block application writes to the main tables while the plan is built and applied.
do $$ begin
  if (select apply from run_settings) then
    lock table public.vwork_jobs, public.work_items, public.schedule_entries in share row exclusive mode;
  end if;
end $$;

create temp table plan (vwork_job_id text primary key, decision text, job_id uuid, item_id uuid, state text,
  reasons text) on commit drop;

with target as (
  select d.vwork_job_id, d.decision, coalesce(d.allow, '') as allow, v.result, v.checked_at, j.id as job_id, w.id as item_id, j, w
  from decisions d
  left join verification v using (vwork_job_id)
  left join public.vwork_jobs j on j.vwork_job_id = d.vwork_job_id and j.entity_id = (select id from hotas)
  left join public.work_items w on w.vwork_job_id = d.vwork_job_id and w.entity_id = (select id from hotas)
  where d.decision <> 'KEEP' and (j.id is not null or w.id is not null)
    and not (d.decision = 'MARK_DELETED' and coalesce(j.vwork_deleted, false))
),
checked as (
  select t.vwork_job_id, t.decision, t.job_id, t.item_id, concat_ws(', ',
    -- Never overridable.
    case when t.result is distinct from 'MISSING' then 'NOT_PROVEN_MISSING' end,
    case when t.checked_at is null or t.checked_at < now() - interval '24 hours' then 'VERIFICATION_STALE' end,
    case when t.decision = 'MARK_DELETED' and t.job_id is null then 'NO_JOB_ROW' end,
    -- Overridable one at a time in the allow column, only for DELETE.
    case when t.decision = 'DELETE' and t.allow !~ '\mPROD_CREATED\M' and (
        exists(select 1 from public.external_operations o where o.kind = 'VWORK_CREATE_JOB' and o.external_id = t.vwork_job_id)
        or exists(select 1 from public.provider_api_audit a where a.provider = 'VWORK' and a.method = 'POST'
             and a.operation like '%/clone.xml' and a.response_body ~ ('<id[^>]*>\s*' || t.vwork_job_id || '\s*</id>')))
      then 'PROD_CREATED' end,
    case when t.decision = 'DELETE' and t.allow !~ '\mINVOICE\M' and ((t.j).xero_invoice_id is not null
        or exists(select 1 from public.vwork_job_operations o where o.job_id = t.job_id and o.status <> 'FAILED'))
      then 'INVOICE' end,
    case when t.decision = 'DELETE' and t.allow !~ '\mSERVICE_REQUEST\M' and ((t.j).service_request_id is not null
        or (t.w).service_request_id is not null
        or exists(select 1 from public.schedule_entries s where s.job_id = t.job_id and s.service_request_id is not null))
      then 'SERVICE_REQUEST' end,
    case when t.decision = 'DELETE' and t.allow !~ '\mSCHEDULE\M'
        and exists(select 1 from public.schedule_entries s where s.job_id = t.job_id and s.status <> 'CANCELLED')
      then 'SCHEDULE' end,
    -- Unlinking such a quote makes the next sync CREATE A NEW JOB IN VWORK (AutomaticVworkJob).
    case when t.decision = 'DELETE' and t.allow !~ '\mAUTOCREATE\M' and (t.w).xero_quote_status = 'ACCEPTED'
        and (t.w).stage <> 'CLOSED' and (t.w).service_request_id is not null
        and not exists(select 1 from public.external_operations o where o.work_item_id = t.item_id and o.kind = 'VWORK_CREATE_JOB')
      then 'AUTOCREATE' end
  ) as reasons
  from target t
)
insert into plan
select vwork_job_id, decision, job_id, item_id, case when reasons = '' then 'READY' else 'HELD' end, reasons from checked;

create temp table plan_entries on commit drop as
  select s.id, p.vwork_job_id from plan p join public.schedule_entries s on s.job_id = p.job_id
  where p.state = 'READY' and p.decision = 'DELETE';

create temp table plan_rows (table_name text, action text, row_key text, vwork_job_id text) on commit drop;
insert into plan_rows
          select 'vwork_jobs', 'DELETE', x.id::text, p.vwork_job_id from plan p join public.vwork_jobs x on x.id = p.job_id where p.state='READY' and p.decision='DELETE'
union all select 'vwork_jobs', 'MARK_DELETED', x.id::text, p.vwork_job_id from plan p join public.vwork_jobs x on x.id = p.job_id where p.state='READY' and p.decision='MARK_DELETED'
union all select 'work_items', 'UNLINK', p.item_id::text, p.vwork_job_id from plan p where p.state='READY' and p.decision='DELETE' and p.item_id is not null
union all select 'vwork_job_events', 'DELETE', x.id::text, p.vwork_job_id from plan p join public.vwork_job_events x on x.job_id = p.job_id where p.state='READY' and p.decision='DELETE'
union all select 'vwork_job_notes', 'DELETE', x.id::text, p.vwork_job_id from plan p join public.vwork_job_notes x on x.job_id = p.job_id where p.state='READY' and p.decision='DELETE'
union all select 'vwork_job_operations', 'DELETE', x.id::text, p.vwork_job_id from plan p join public.vwork_job_operations x on x.job_id = p.job_id where p.state='READY' and p.decision='DELETE'
union all select 'vwork_job_notifications', 'DELETE', x.id::text, p.vwork_job_id from plan p join public.vwork_job_notifications x on x.job_id = p.job_id where p.state='READY' and p.decision='DELETE'
union all select 'vwork_job_sheets', 'DELETE', x.id::text, p.vwork_job_id from plan p join public.vwork_job_sheets x on x.job_id = p.job_id where p.state='READY' and p.decision='DELETE'
union all select 'schedule_entries', 'DELETE', e.id::text, e.vwork_job_id from plan_entries e
union all select 'schedule_assignments', 'DELETE', x.entry_id || '/' || x.employee_id, e.vwork_job_id from plan_entries e join public.schedule_assignments x on x.entry_id = e.id
union all select 'schedule_preparation_tasks', 'DELETE', x.entry_id::text, e.vwork_job_id from plan_entries e join public.schedule_preparation_tasks x on x.entry_id = e.id
union all select 'schedule_events', 'DELETE', x.id::text, e.vwork_job_id from plan_entries e join public.schedule_events x on x.entry_id = e.id
union all select 'schedule_draft_quote_operations', 'DELETE', x.entry_id::text, e.vwork_job_id from plan_entries e join public.schedule_draft_quote_operations x on x.entry_id = e.id
union all select 'service_request_quote_preparations', 'DELETE', x.entry_id::text, e.vwork_job_id from plan_entries e join public.service_request_quote_preparations x on x.entry_id = e.id
union all select 'vwork_webhook_events', 'DELETE', x.id::text, p.vwork_job_id from plan p join public.vwork_webhook_events x on x.job_id = p.vwork_job_id where p.state='READY' and p.decision='DELETE';

do $$
declare
  t text;
  ready integer := (select count(*) from plan where state = 'READY' and decision = 'DELETE');
  r run_settings%rowtype;
  -- Child-first: this is also the delete order.
  targets text[][] := array[
    ['vwork_job_notifications','job_id in (select job_id from plan where state=''READY'' and decision=''DELETE'')'],
    ['vwork_job_notes','job_id in (select job_id from plan where state=''READY'' and decision=''DELETE'')'],
    ['vwork_job_sheets','job_id in (select job_id from plan where state=''READY'' and decision=''DELETE'')'],
    ['vwork_job_operations','job_id in (select job_id from plan where state=''READY'' and decision=''DELETE'')'],
    ['vwork_job_events','job_id in (select job_id from plan where state=''READY'' and decision=''DELETE'')'],
    ['service_request_quote_preparations','entry_id in (select id from plan_entries)'],
    ['schedule_draft_quote_operations','entry_id in (select id from plan_entries)'],
    ['schedule_preparation_tasks','entry_id in (select id from plan_entries)'],
    ['schedule_events','entry_id in (select id from plan_entries)'],
    ['schedule_assignments','entry_id in (select id from plan_entries)'],
    ['schedule_entries','id in (select id from plan_entries)'],
    ['vwork_webhook_events','job_id in (select vwork_job_id from plan where state=''READY'' and decision=''DELETE'')'],
    ['vwork_jobs','id in (select job_id from plan where state=''READY'' and decision=''DELETE'')']];
  i integer;
begin
  select * into r from run_settings;
  if not r.apply then return; end if;
  if ready <> r.expect_jobs then
    raise exception 'expect_jobs=% but % deletes are READY. Review a fresh dry run.', r.expect_jobs, ready; end if;

  create schema if not exists remediation_hotas_vwork;
  revoke all on schema remediation_hotas_vwork from public;

  -- Archive before touching anything.
  for i in 1 .. array_length(targets, 1) loop
    t := targets[i][1];
    execute format('create table if not exists remediation_hotas_vwork.%I (like public.%I including indexes)', t, t);
    execute format('insert into remediation_hotas_vwork.%I select * from public.%I where %s on conflict do nothing', t, t, targets[i][2]);
  end loop;
  create table if not exists remediation_hotas_vwork.work_items (like public.work_items including indexes);
  insert into remediation_hotas_vwork.work_items select * from public.work_items
    where id in (select item_id from plan where state = 'READY' and decision = 'DELETE' and item_id is not null)
    on conflict do nothing;
  -- vwork_jobs rows that are only flagged, not removed.
  create table if not exists remediation_hotas_vwork.marked_jobs (id uuid primary key);
  insert into remediation_hotas_vwork.marked_jobs
    select job_id from plan where state = 'READY' and decision = 'MARK_DELETED' on conflict do nothing;

  insert into public.work_item_events(entity_id, work_item_id, source, event_type, from_stage, to_stage, before)
  select w.entity_id, w.id, 'SYSTEM', 'TEST_DATA_UNLINKED', w.stage,
    case when w.stage = 'CLOSED' then 'CLOSED' when w.xero_quote_status in ('ACCEPTED','INVOICED') then 'TO_SCHEDULE' else 'QUOTED' end,
    jsonb_build_object('vworkJobId', w.vwork_job_id)
  from public.work_items w join plan p on p.item_id = w.id where p.state = 'READY' and p.decision = 'DELETE';

  update public.work_items w set
    stage = case when w.stage = 'CLOSED' then 'CLOSED' when w.xero_quote_status in ('ACCEPTED','INVOICED') then 'TO_SCHEDULE' else 'QUOTED' end,
    vwork_job_id = null, vwork_job_number = null, vwork_status = null, technician_name = null, scheduled_start = null,
    completed_at = null, technician_notes = null, vwork_search_state = 'NOT_CHECKED', vwork_job_issue = null,
    attention_codes = array_remove(array_remove(w.attention_codes, 'VWORK_JOB_CANCELLED'), 'VWORK_MULTIPLE_MATCHES'),
    stage_entered_at = now(), late_after = null, updated_at = now(), version = w.version + 1
  from plan p where p.item_id = w.id and p.state = 'READY' and p.decision = 'DELETE';

  insert into public.vwork_job_events(entity_id, job_id, source, event_type, result, after)
  select j.entity_id, j.id, 'SYSTEM', 'JOB_DELETED', 'REMEDIATION', '{}'::jsonb
  from public.vwork_jobs j join plan p on p.job_id = j.id where p.state = 'READY' and p.decision = 'MARK_DELETED';
  update public.vwork_jobs j set vwork_deleted = true, updated_at = now(), version = j.version + 1
  from plan p where p.job_id = j.id and p.state = 'READY' and p.decision = 'MARK_DELETED';

  for i in 1 .. array_length(targets, 1) loop
    execute format('delete from public.%I where %s', targets[i][1], targets[i][2]);
  end loop;

  -- Fire the deferred schedule constraints now, so a violation fails before the summary is printed.
  set constraints all immediate;
end $$;
