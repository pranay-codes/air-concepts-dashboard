-- GL-COMPLETE-03: the last successful incremental vWork read per entity. Forward-only; no provider payloads are stored.
set lock_timeout = '5s';
create table public.vwork_sync_cursors (
  entity_id uuid primary key references public.entities(id) on delete restrict,
  updated_after timestamptz not null,
  updated_at timestamptz not null default now()
);
alter table public.vwork_sync_cursors enable row level security;
revoke all on public.vwork_sync_cursors from public, anon, authenticated;
grant select, insert, update on public.vwork_sync_cursors to service_role;
