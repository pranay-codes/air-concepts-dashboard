-- AUDIT-01: restricted, sanitised provider diagnostics. No provider secrets or raw bodies.
set lock_timeout = '5s';
create table public.provider_api_audit (
  id uuid primary key default gen_random_uuid(),
  created_at timestamptz not null default now(),
  correlation_id uuid not null default gen_random_uuid(),
  entity_id uuid references public.entities(id) on delete restrict,
  provider text not null check (provider in ('XERO', 'VWORK')),
  method text not null check (method in ('GET', 'POST', 'PUT', 'PATCH', 'DELETE')),
  operation text not null check (length(operation) <= 200),
  status integer check (status between 100 and 599),
  duration_ms bigint not null check (duration_ms >= 0),
  outcome text generated always as (case when status is null then 'UNKNOWN' when status between 200 and 299 then 'SUCCESS' else 'HTTP_ERROR' end) stored,
  request_body text check (length(request_body) <= 100000),
  response_body text check (length(response_body) <= 100000)
);
create index provider_api_audit_created_at on public.provider_api_audit(created_at);
alter table public.provider_api_audit enable row level security;
revoke all on public.provider_api_audit from public, anon, authenticated, service_role;
grant select, insert, delete on public.provider_api_audit to service_role;
