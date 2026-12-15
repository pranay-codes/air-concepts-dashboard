-- DEF-018: highlight a forecast grid number red, yellow or green. Display only; never changes amounts or reaches Xero.
-- "No colour" is stored as NONE so the API role needs no delete privilege. Expand only.
set lock_timeout = '5s';

create table public.forecast_grid_highlights (
  entity_id uuid not null references public.entities(id) on delete restrict,
  forecast_month date not null check (forecast_month = date_trunc('month', forecast_month::timestamp)::date),
  row_key text not null check (char_length(row_key) between 1 and 600),
  colour text not null check (colour in ('NONE','RED','YELLOW','GREEN')),
  updated_by uuid not null references public.staff_users(id) on delete restrict,
  updated_at timestamptz not null default now(),
  primary key (entity_id, forecast_month, row_key)
);
alter table public.forecast_grid_highlights enable row level security;
revoke all on table public.forecast_grid_highlights from public, anon, authenticated, service_role;
grant select, insert, update on table public.forecast_grid_highlights to service_role;
