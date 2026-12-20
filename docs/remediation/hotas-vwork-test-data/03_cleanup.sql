-- HotAS vWork test-data cleanup. DRY RUN unless apply=true. Never calls vWork or Xero.
-- Run from this folder, after reviewing decisions.csv:
--   Dry run: psql "$LIVE_DB_URL" -X -f 03_cleanup.sql
--   Apply:   psql "$LIVE_DB_URL" -X -v apply=true -v expect_jobs=N -f 03_cleanup.sql   (N = READY deletes from the dry run)
\set ON_ERROR_STOP on
\pset pager off
\if :{?apply}
\else
  \set apply false
\endif
\if :{?expect_jobs}
\else
  \set expect_jobs -1
\endif
set timezone = 'Pacific/Auckland';
set lock_timeout = '5s';
-- Each applied run gets its own archive schema, so it can be rolled back on its own.
\if :{?run_id}
\else
  \set run_id manual
\endif
\set archive remediation_hotas_ :run_id

\if :{?group_id}
\else
  \set group_id 9418
\endif

begin;

create temp table hotas on commit drop as select entity_id as id from public.vwork_entity_groups where group_id = :'group_id';
\echo '--- Entity in scope (must be HotAS)'
select e.id, e.display_name from public.entities e join hotas h on h.id = e.id;
create temp table decisions (vwork_job_id text primary key, decision text not null, allow text, note text) on commit drop;
create temp table verification (vwork_job_id text primary key, result text not null, http_status text,
  checked_at timestamptz not null, group_ids text) on commit drop;
create temp table run_settings (apply boolean not null, expect_jobs integer not null) on commit drop;
\copy decisions from 'decisions.csv' with csv header
\copy verification from 'verification.csv' with csv header
insert into run_settings values (:'apply', :expect_jobs);

\ir 03_cleanup_core.sql

\echo '--- Proposed actions (READY runs, HELD is skipped)'
select p.vwork_job_id, p.decision, p.state, p.reasons, d.note from plan p join decisions d using (vwork_job_id)
order by p.state, p.decision, p.vwork_job_id;
\echo '--- Totals'
select decision, state, count(*) from plan group by 1, 2 order by 1, 2;
\echo '--- Rows affected by table'
select table_name, action, count(*) from plan_rows group by 1, 2 order by 1, 2;
\echo '--- Every row affected'
select table_name, action, row_key, vwork_job_id from plan_rows order by 1, 4, 3;

\if :apply
  alter schema remediation_hotas_vwork rename to :"archive";
  commit;
  \echo 'APPLIED.'
\else
  rollback;
  \echo 'DRY RUN. Nothing was changed.'
\endif
