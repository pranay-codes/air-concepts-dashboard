-- GL-XB-01: how often an organisation's job invoices are rechecked in Xero, set by a Director in the dashboard.
-- Forward-only. Replaces the VWORK_JOBS_RECHECK_MINUTES environment variable; the default matches its old default.
set lock_timeout = '5s';

alter table public.green_line_entity_settings
  add column invoice_recheck_minutes integer not null default 30
    constraint green_line_invoice_recheck_check check (invoice_recheck_minutes between 5 and 1440);
