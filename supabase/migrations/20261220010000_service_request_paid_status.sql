-- Service requests whose invoices are all paid now show a PAID status (next action CLOSE_REQUEST).
-- Forward-only: replaces the status check constraint with one that also allows 'PAID'.
-- Existing open requests are recalculated by the application before they are read, so no data backfill is needed.
set lock_timeout = '5s';

alter table public.service_requests drop constraint if exists service_requests_status_check;
alter table public.service_requests add constraint service_requests_status_check check (status in ('NEW',
  'ASSESSMENT_SCHEDULED','AWAITING_QUOTE','QUOTE_OUT','QUOTE_DECISION','JOB_TO_CREATE','JOB_TO_SCHEDULE','JOB_SCHEDULED',
  'READY_TO_INVOICE','INVOICE_DRAFT','INVOICED','CLOSURE_TO_CONFIRM','PAID','CLOSED'));
