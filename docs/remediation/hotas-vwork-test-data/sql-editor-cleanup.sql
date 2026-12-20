-- HotAS vWork test-data cleanup for the Supabase SQL Editor. Paste the WHOLE file and run it once.
-- It never calls vWork or Xero. Preview (apply = false) changes nothing.
--
-- BEFORE RUNNING: delete from the list below every job you have NOT confirmed is gone from vWork.
-- This script cannot check vWork: a job left in the list is treated as confirmed deleted.
-- Keep the last line of the list ending in a semicolon.

set timezone = 'Pacific/Auckland';
set lock_timeout = '5s';
begin;
drop table if exists cleanup_report;

-- SETTINGS: preview is (false, -1). To apply use (true, <number of READY jobs shown by the preview>).
create temp table run_settings (apply boolean not null, expect_jobs integer not null) on commit drop;
insert into run_settings values (false, -1);

-- JOBS: created by the Test dashboard. The second value releases a held job, for example 'SCHEDULE SERVICE_REQUEST'.
create temp table confirmed_deleted (vwork_job_id text primary key, allow text not null) on commit drop;
insert into confirmed_deleted values
  ('53405652', ''),  -- QU-0017, created 2026-12-02
  ('53411071', ''),  -- QU-0018, created 2026-12-02
  ('53412448', ''),  -- QU-0019, created 2026-12-02
  ('53421695', ''),  -- PO-123, created 2026-12-03
  ('53421891', ''),  -- PO-123, created 2026-12-03
  ('53422039', ''),  -- PO492, created 2026-12-03
  ('53422123', ''),  -- QU-0023, created 2026-12-03
  ('53423746', ''),  -- 03a240fe-9bd2-4c6d-b72b-ee75aef7214c, created 2026-12-03
  ('53424135', ''),  -- QU-0025, created 2026-12-03
  ('53427630', ''),  -- QU-0026, created 2026-12-03
  ('53428136', ''),  -- QU-0027, created 2026-12-03
  ('53443229', ''),  -- QU-0028, created 2026-12-04
  ('53443605', ''),  -- QU-0029, created 2026-12-04
  ('53470418', ''),  -- QU-0030, created 2026-12-07
  ('53470670', ''),  -- QU-0031, created 2026-12-07
  ('53473638', ''),  -- QU-0032, created 2026-12-07
  ('53473839', ''),  -- QU-0033, created 2026-12-07
  ('53473920', ''),  -- QU-0034, created 2026-12-07
  ('53481601', ''),  -- QU-0035, created 2026-12-08
  ('53556728', ''),  -- QU-0040, created 2026-12-12
  ('53556824', ''),  -- QU-0041, created 2026-12-12
  ('53564159', ''),  -- QU-0042, created 2026-12-13
  ('53564433', ''),  -- QU-0043, created 2026-12-13
  ('53573969', ''),  -- QU-0048, created 2026-12-14
  ('53581186', ''),  -- QU-0049, created 2026-12-14
  ('53581291', ''),  -- QU-0050, created 2026-12-14
  ('53612857', ''),  -- QU-0058, created 2026-12-16
  ('53630097', ''),  -- QU-0059, created 2026-12-17
  ('53640946', ''),  -- QU-0060, created 2026-12-17
  ('53641859', ''),  -- QU-0061, created 2026-12-18
  ('53655275', ''),  -- QU-0062, created 2026-12-18
  ('53656785', ''),  -- QU-0063, created 2026-12-18
  ('53657146', ''),  -- QU-0064, created 2026-12-18
  ('53657997', ''),  -- QU-0069, created 2026-12-18
  ('53658291', ''),  -- QU-0070, created 2026-12-18
  ('53658651', ''),  -- QU-0072, created 2026-12-18
  ('53672908', ''),  -- QU-0074, created 2026-12-20
  ('53673228', ''),  -- QU-0075, created 2026-12-20
  ('53673307', ''),  -- QU-0076, created 2026-12-20
  ('53673561', ''),  -- QU-0077, created 2026-12-20
  ('53673872', '');  -- QU-0078, created 2026-12-20

-- Nothing below needs editing.
-- Every job the Test dashboard created, used only to label origin. Independent of the list above.
create temp table test_jobs on commit drop as select unnest(string_to_array(
  '53405652,53411071,53412448,53421695,53421891,53422039,53422123,53423746,53424135,53427630,53428136,53443229,53443605,53470418,53470670,53473638,53473839,53473920,53481601,53556728,53556824,53564159,53564433,53573969,53581186,53581291,53612857,53630097,53640946,53641859,53655275,53656785,53657146,53657997,53658291,53658651,53672908,53673228,53673307,53673561,53673872', ',')) as vwork_job_id;
create temp table hotas on commit drop as select entity_id as id from public.vwork_entity_groups where group_id = '9418';
create temp table decisions on commit drop as
  select vwork_job_id, 'DELETE'::text as decision, allow, ''::text as note from confirmed_deleted;
create temp table verification on commit drop as
  select vwork_job_id, 'MISSING'::text as result, 'manual'::text as http_status, now() as checked_at, ''::text as group_ids
  from confirmed_deleted;


create temp table origins on commit drop as
select i.vwork_job_id, case
    when i.vwork_job_id in (select vwork_job_id from test_jobs) then 'TEST'
    when exists (select 1 from public.external_operations o where o.kind = 'VWORK_CREATE_JOB' and o.external_id = i.vwork_job_id) then 'PRODUCTION'
    when j.reference is null then 'ENTERED IN VWORK'
    else 'CHECK BY HAND'
  end as origin, concat_ws(' | ', 'ref ' || j.reference, j.customer_name, j.vwork_status) as summary
from (select vwork_job_id from public.vwork_jobs where entity_id = (select id from hotas)
      union select vwork_job_id from confirmed_deleted) i
left join public.vwork_jobs j on j.vwork_job_id = i.vwork_job_id;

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

create temp table cleanup_report (sort int, section text, item text, state text, detail text, origin text);
insert into cleanup_report (sort, section, item, state, detail)
select 0, 'RUN', e.display_name, case when r.apply then 'APPLIED' else 'PREVIEW, nothing changed' end,
  (select count(*) from plan where state = 'READY') || ' READY, ' || (select count(*) from plan where state = 'HELD') || ' HELD'
from run_settings r cross join hotas h join public.entities e on e.id = h.id;

insert into cleanup_report
select 1, 'JOB', p.vwork_job_id, p.state,
  concat_ws(' | ', nullif(p.reasons, ''), 'ref ' || j.reference, j.customer_name, j.vwork_status, 'quote ' || w.quote_number)
from plan p
left join public.vwork_jobs j on j.id = p.job_id
left join public.work_items w on w.id = p.item_id;
-- After an apply the deleted job rows are gone, so their names are only in the preview.

insert into cleanup_report
select 2, 'ROW', table_name || ' ' || row_key, action, 'job ' || vwork_job_id from plan_rows;

insert into cleanup_report
select 3, 'NOT IN THIS DATABASE', c.vwork_job_id, 'SKIPPED', null from confirmed_deleted c
where not exists (select 1 from plan p where p.vwork_job_id = c.vwork_job_id);

-- Every other HotAS job, so the whole picture is in one result. These are not touched.
insert into cleanup_report (sort, section, item, state, detail)
select 4, 'NOT ON THE LIST', o.vwork_job_id, 'KEPT', o.summary from origins o
where not exists (select 1 from confirmed_deleted c where c.vwork_job_id = o.vwork_job_id);

update cleanup_report r set origin = o.origin from origins o
where o.vwork_job_id = case
  when r.section = 'ROW' then substr(r.detail, 5)
  else r.item end;

-- Give this run's archive its own name, needed for rollback.
do $$
declare name text := 'remediation_hotas_' || to_char(now(), 'YYYYMMDD_HH24MISS');
begin
  if (select apply from run_settings) then
    execute format('alter schema remediation_hotas_vwork rename to %I', name);
    insert into cleanup_report (sort, section, item, state, detail) values (0, 'ARCHIVE (write this down)', name, 'SAVED', 'use it in sql-editor-rollback.sql');
  end if;
end $$;
commit;

select section, origin, item, state, detail from cleanup_report order by sort, origin, state, item;
