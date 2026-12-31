-- FR-01 / DEF-006. Existing jobs acquire their site on their next provider read.
set lock_timeout = '5s';
alter table public.vwork_jobs
  add column work_site text,
  add column work_contact text;

-- Keep the provider receipt independently of local request refresh.
alter table public.schedule_visit_invoice_operations add column confirmed_invoice_id uuid;

create table public.vwork_employee_mappings (
  entity_id uuid not null references public.entities(id) on delete restrict,
  employee_id uuid not null references public.staff_users(id) on delete restrict,
  worker_id text check (worker_id ~ '^[1-9][0-9]{0,31}$'),
  updated_by uuid not null references public.staff_users(id) on delete restrict,
  updated_at timestamptz not null default now(),
  primary key (entity_id, employee_id),
  unique (entity_id, worker_id)
);
alter table public.vwork_employee_mappings enable row level security;
revoke all on public.vwork_employee_mappings from public, anon, authenticated, service_role;
grant select, insert, update on public.vwork_employee_mappings to service_role;
