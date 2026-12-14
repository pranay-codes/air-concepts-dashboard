-- FR-UC04-15: record payments seen by sync and let a sync save the current forecast month. Expand only.
set lock_timeout = '5s';

create table public.forecast_grid_payments (
  id bigint generated always as identity primary key,
  entity_id uuid not null,
  xero_document_id uuid not null,
  forecast_month date not null check (forecast_month = date_trunc('month', forecast_month::timestamp)::date),
  direction text not null check (direction in ('IN','OUT')),
  contact_name text not null,
  amount numeric(18,2) not null check (amount > 0),
  recorded_at timestamptz not null default now(),
  foreign key (entity_id, xero_document_id) references public.forecast_documents(entity_id, xero_document_id) on delete restrict
);
create index forecast_grid_payments_month on public.forecast_grid_payments(entity_id, forecast_month);
alter table public.forecast_grid_payments enable row level security;
revoke all on public.forecast_grid_payments from public, anon, authenticated;
grant select, insert on public.forecast_grid_payments to service_role;
revoke all on sequence public.forecast_grid_payments_id_seq from public, anon, authenticated;
grant usage, select on sequence public.forecast_grid_payments_id_seq to service_role;

-- Keeps a finished month's staffing figure; null on revisions saved before this change.
alter table public.forecast_grid_revisions add column staffing_total numeric(18,2);
-- A scheduled sync has no staff user.
alter table public.forecast_grid_revisions alter column created_by drop not null;
