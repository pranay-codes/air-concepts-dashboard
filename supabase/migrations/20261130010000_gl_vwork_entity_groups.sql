-- GL-COMPLETE-01/02: vWork groups identify the owning entity. One shared vWork account; each group maps to at most one entity.
-- Forward-only. No provider payloads or credentials are stored.
set lock_timeout = '5s';
create table public.vwork_entity_groups (
  group_id text primary key check (group_id ~ '^[0-9]{1,32}$'),
  entity_id uuid not null references public.entities(id) on delete restrict,
  group_name text check (group_name is null or length(group_name) <= 160),
  created_by uuid not null references public.staff_users(id) on delete restrict,
  created_at timestamptz not null default now()
);
create index vwork_entity_groups_entity on public.vwork_entity_groups(entity_id);
alter table public.vwork_entity_groups enable row level security;
revoke all on public.vwork_entity_groups from public, anon, authenticated;
grant select, insert, update, delete on public.vwork_entity_groups to service_role;
