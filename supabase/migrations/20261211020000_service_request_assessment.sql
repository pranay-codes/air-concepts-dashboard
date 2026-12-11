-- SR-FR-13..16, SR-FR-18, SR-FR-24: visit outcomes and findings, the expired-quote flag and the overdue threshold.
-- Forward-only. No DROP TABLE, TRUNCATE, DELETE or data rewrite.
-- Human approval required: two CHECK constraints are replaced with strictly wider ones, so every existing row stays valid:
--   1. schedule_entries status gains COMPLETED (a visit finished without needing a quote).
--      Operational entries are still limited to SCHEDULED/CANCELLED by the unchanged kind constraint, and
--      (status='QUOTED') = (quote_item_id is not null) is unchanged.
--   2. work_items attention codes gain QUOTE_EXPIRED.
set lock_timeout = '5s';

alter table public.schedule_entries add column outcome text
  check (outcome in ('QUOTE_NEEDED','RESOLVED_ON_SITE','NO_QUOTE_NEEDED','FURTHER_VISIT','CUSTOMER_DECLINED'));
alter table public.schedule_entries add column findings text not null default '' check (length(findings) <= 4000);
alter table public.schedule_entries add column chargeable boolean not null default false;
alter table public.schedule_entries add constraint schedule_entries_assessment_quoting_only
  check (kind = 'QUOTING' or (outcome is null and findings = '' and not chargeable)) not valid;
alter table public.schedule_entries validate constraint schedule_entries_assessment_quoting_only;

-- The original status check is unnamed, so find it by the single column it covers and fail if that is not exactly one.
do $$
declare found_name text; found_count integer;
begin
  select count(*), min(con.conname::text) into found_count, found_name
  from pg_constraint con
  where con.conrelid = 'public.schedule_entries'::regclass and con.contype = 'c'
    and con.conkey = array[(select a.attnum from pg_attribute a
      where a.attrelid = 'public.schedule_entries'::regclass and a.attname = 'status')]::smallint[];
  if found_count <> 1 then
    raise exception 'Expected one status check on schedule_entries, found %', found_count;
  end if;
  execute format('alter table public.schedule_entries drop constraint %I', found_name);
end $$;
alter table public.schedule_entries add constraint schedule_entries_status_check
  check (status in ('SCHEDULED','AWAITING_QUOTE','QUOTED','CANCELLED','COMPLETED')) not valid;
alter table public.schedule_entries validate constraint schedule_entries_status_check;

alter table public.work_items drop constraint work_items_attention_codes;
alter table public.work_items add constraint work_items_attention_codes check (attention_codes <@ array[
  'NO_SERVICE_MANAGER','NO_DEFAULT_OWNER','OWNER_INACTIVE','VWORK_SEARCH_UNAVAILABLE','VWORK_MULTIPLE_MATCHES',
  'VWORK_JOB_CANCELLED','OPERATION_UNKNOWN','OPERATION_FAILED','XERO_STATUS_REGRESSED','QUOTE_INVOICED_IN_XERO',
  'INVOICE_MULTIPLE_MATCHES','INVOICE_VOIDED','QUOTE_EXPIRED']::text[]) not valid;
alter table public.work_items validate constraint work_items_attention_codes;

alter table public.green_line_entity_settings
  add column request_overdue_working_days smallint not null default 3
  check (request_overdue_working_days between 1 and 60);
