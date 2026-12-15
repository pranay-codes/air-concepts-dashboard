-- Dashboard-only quote lifecycle. Xero remains unchanged.
set local lock_timeout = '5s';

alter table public.green_line_entity_settings
  add column quote_retention_days integer not null default 90
    check (quote_retention_days between 1 and 3650);

alter table public.work_items
  add column dashboard_archived_at timestamptz,
  add column dashboard_removed_at timestamptz;

create index work_items_quote_retention_due
  on public.work_items (entity_id, quote_expiry_date)
  where xero_quote_status = 'SENT' and dashboard_removed_at is null;
