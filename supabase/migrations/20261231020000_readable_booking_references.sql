-- FR-01: a breakdown or maintenance job is named after its service request (SR-0021, then SR-0021-2) in vWork.
-- Forward-only. No table or column is dropped and no row is changed; existing references stay as they were sent to vWork.
-- Human approval required: the CHECK on schedule_job_operations.reference is replaced with a wider one.
set lock_timeout = '5s';

-- The original check is unnamed, so find it by the only column it covers and fail if that is not exactly one.
do $$
declare found_name text; found_count integer;
begin
  select count(*), min(con.conname::text) into found_count, found_name
  from pg_constraint con
  where con.conrelid = 'public.schedule_job_operations'::regclass and con.contype = 'c'
    and con.conkey = array[(select a.attnum from pg_attribute a
      where a.attrelid = 'public.schedule_job_operations'::regclass and a.attname = 'reference')];
  if found_count <> 1 then
    raise exception 'Expected one reference check on schedule_job_operations, found %', found_count;
  end if;
  execute format('alter table public.schedule_job_operations drop constraint %I', found_name);
end $$;
alter table public.schedule_job_operations add constraint schedule_job_operations_reference_check
  check (reference ~ '^SR-[0-9]{4,9}(-[0-9a-f]{8}|-[0-9]{1,3})?$') not valid;
alter table public.schedule_job_operations validate constraint schedule_job_operations_reference_check;

-- Entities number their requests separately but share one vWork account, so the name must be unique across them.
create unique index schedule_job_operations_reference_one on public.schedule_job_operations(reference);
