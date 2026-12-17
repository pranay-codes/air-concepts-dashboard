-- DEF-087: no existing users receive grants during migration.
set lock_timeout = '5s';

create table public.module_permissions (
  user_id uuid not null references public.staff_users(id) on delete restrict,
  module_id text not null check (module_id ~ '^[a-z][a-z0-9_]{0,63}$'),
  level text not null check (level in ('READ_ONLY', 'READ_WRITE')),
  primary key (user_id, module_id)
);

create table public.module_permission_audit (
  id bigint generated always as identity primary key,
  user_id uuid not null references public.staff_users(id) on delete restrict,
  module_id text not null check (module_id ~ '^[a-z][a-z0-9_]{0,63}$'),
  old_level text not null check (old_level in ('NO_ACCESS', 'READ_ONLY', 'READ_WRITE')),
  new_level text not null check (new_level in ('NO_ACCESS', 'READ_ONLY', 'READ_WRITE')),
  changed_by uuid not null references public.staff_users(id) on delete restrict,
  changed_at timestamptz not null default now()
);

alter table public.module_permissions enable row level security;
alter table public.module_permission_audit enable row level security;
revoke all on table public.module_permissions from public, anon, authenticated;
revoke all on table public.module_permission_audit from public, anon, authenticated;
grant select, insert, update, delete on table public.module_permissions to service_role;
grant select, insert on table public.module_permission_audit to service_role;
grant usage, select on sequence public.module_permission_audit_id_seq to service_role;
