-- Puts back everything 03_cleanup.sql removed or changed, from the remediation_hotas_vwork archive.
--   psql "$LIVE_DB_URL" -X -v run_id=20261220_153000 -f 04_rollback.sql
-- Stop the backend first. A quote that has since been linked to another job is left alone and listed.
\set ON_ERROR_STOP on
\pset pager off
set lock_timeout = '5s';
\if :{?run_id}
\else
  \echo 'Pass -v run_id=<the run to undo>'
  \quit
\endif
\set archive remediation_hotas_ :run_id
begin;
alter schema :"archive" rename to remediation_hotas_vwork;
\ir 04_rollback_core.sql
\echo '--- Quotes NOT restored because they now have a different job'
select a.id, a.quote_number, a.vwork_job_id as archived_job, w.vwork_job_id as current_job
from remediation_hotas_vwork.work_items a join public.work_items w on w.id = a.id
where w.vwork_job_id is distinct from a.vwork_job_id;
alter schema remediation_hotas_vwork rename to :"archive";
commit;
