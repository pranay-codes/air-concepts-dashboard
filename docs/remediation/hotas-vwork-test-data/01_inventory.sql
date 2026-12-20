-- Read-only inventory of HotAS vWork data. Writes nothing to public tables.
-- Run from this folder:  psql "$LIVE_DB_URL" -X -f 01_inventory.sql
-- Produces inventory.csv (input to 02_verify_vwork.py) and prints diagnostics. Keep the output private.
\set ON_ERROR_STOP on
\pset pager off
set timezone = 'Pacific/Auckland';

\if :{?group_id}
\else
  \set group_id 9418
\endif
begin;
-- The HotAS entity is whichever one owns the HotAS vWork group. Entity codes are generated and cannot be relied on.
create temp table hotas on commit drop as select entity_id as id from public.vwork_entity_groups where group_id = :'group_id';
\echo '--- Entity in scope (must be exactly one row, and must be HotAS)'
select e.id, e.display_name from public.entities e join hotas h on h.id = e.id;

-- One row per vWork job ID that HotAS data refers to, with where it came from.
create temp view inventory as
with refs as (
  select j.vwork_job_id from public.vwork_jobs j join hotas h on h.id = j.entity_id
  union
  select w.vwork_job_id from public.work_items w join hotas h on h.id = w.entity_id where w.vwork_job_id is not null
)
select r.vwork_job_id,
  j.id is not null as in_vwork_jobs, j.reference, j.customer_name, j.vwork_status, j.vwork_deleted,
  j.invoicing_status, j.invoice_number, j.invoice_status, j.invoice_origin,
  j.created_at as first_seen, j.completed_at,
  w.quote_number as linked_quote, w.xero_quote_status, w.stage as quote_stage,
  coalesce(j.service_request_id, w.service_request_id) as service_request_id,
  (select count(*) from public.schedule_entries s where s.job_id = j.id) as work_periods,
  -- Evidence that THIS database created the job. Audit rows only cover the retention window (30 days by default).
  exists(select 1 from public.external_operations o where o.kind = 'VWORK_CREATE_JOB' and o.external_id = r.vwork_job_id) as created_by_operation,
  exists(select 1 from public.provider_api_audit a where a.provider = 'VWORK' and a.method = 'POST'
    and a.operation like '%/clone.xml' and a.response_body ~ ('<id[^>]*>\s*' || r.vwork_job_id || '\s*</id>')) as created_per_audit
from refs r
left join public.vwork_jobs j on j.vwork_job_id = r.vwork_job_id
left join public.work_items w on w.vwork_job_id = r.vwork_job_id;

\echo '--- Group mappings (every environment sharing a group ID will ingest the same jobs)'
select e.code, g.group_id, g.group_name, g.created_at from public.vwork_entity_groups g join public.entities e on e.id = g.entity_id order by 1, 2;

\echo '--- HotAS counts'
select 'vwork_jobs' as item, count(*) from public.vwork_jobs where entity_id = (select id from hotas)
union all select 'vwork_jobs flagged deleted', count(*) from public.vwork_jobs where vwork_deleted and entity_id = (select id from hotas)
union all select 'work_items linked to a vWork job', count(*) from public.work_items where vwork_job_id is not null and entity_id = (select id from hotas)
union all select 'operational work periods', count(*) from public.schedule_entries where job_id is not null and entity_id = (select id from hotas);

\echo '--- Invalid: quote linked to a job with no vwork_jobs row'
select vwork_job_id, linked_quote, quote_stage from inventory where not in_vwork_jobs;

\echo '--- Invalid: quote and job belong to different entities'
select w.vwork_job_id, w.quote_number from public.work_items w join public.vwork_jobs j on j.vwork_job_id = w.vwork_job_id
where j.entity_id <> w.entity_id;

\echo '--- Duplicates: one reference on several jobs (job IDs themselves are unique by constraint)'
select upper(btrim(reference)) as reference, count(*), string_agg(vwork_job_id, ', ' order by vwork_job_id)
from public.vwork_jobs where reference is not null and entity_id = (select id from hotas)
group by 1 having count(*) > 1;

\echo '--- Live Xero drafts raised by this dashboard from HotAS jobs (check each in Xero)'
select vwork_job_id, reference, invoice_number, invoice_status, invoicing_status from public.vwork_jobs
where invoice_origin = 'DASHBOARD_DRAFT' and entity_id = (select id from hotas);

\copy (select * from inventory order by vwork_job_id) to 'inventory.csv' with csv header
rollback;
