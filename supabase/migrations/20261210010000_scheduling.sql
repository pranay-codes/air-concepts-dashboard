-- FR-SCHED-01..10: additive local scheduling; no provider writes or legacy-record rewrite.
set lock_timeout = '5s';
create table public.schedule_entries (
  id uuid primary key,
  entity_id uuid not null references public.entities(id) on delete restrict,
  kind text not null check (kind in ('QUOTING','OPERATIONAL')),
  job_id uuid,
  customer_name text not null check (length(customer_name) between 1 and 500),
  contact_details text not null check (length(contact_details) between 1 and 2000),
  site_address text not null check (length(site_address) between 1 and 2000),
  description text not null check (length(description) between 1 and 4000),
  notes text not null default '' check (length(notes) <= 4000),
  starts_at timestamptz not null,
  ends_at timestamptz not null check (ends_at > starts_at),
  responsible_id uuid references public.staff_users(id) on delete restrict,
  status text not null default 'SCHEDULED' check (status in ('SCHEDULED','AWAITING_QUOTE','QUOTED','CANCELLED')),
  quote_item_id uuid,
  sync_status text check (sync_status in ('SYNCED','PENDING','FAILED','CONFLICT')),
  sync_error text check (sync_error is null or sync_error ~ '^[A-Z0-9_]{1,80}$'),
  last_synced_at timestamptz,
  external_ref text,
  created_by uuid not null references public.staff_users(id) on delete restrict,
  request_hash text not null check (request_hash ~ '^[0-9a-f]{64}$'),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version integer not null default 0 check (version >= 0),
  unique (entity_id,id),
  foreign key (entity_id,job_id) references public.vwork_jobs(entity_id,id) on delete restrict,
  foreign key (entity_id,quote_item_id) references public.work_items(entity_id,id) on delete restrict,
  check ((kind='QUOTING' and job_id is null and responsible_id is not null and sync_status is null)
      or (kind='OPERATIONAL' and job_id is not null and responsible_id is null and quote_item_id is null
          and sync_status is not null and status in ('SCHEDULED','CANCELLED'))),
  check ((status='QUOTED') = (quote_item_id is not null))
);
create table public.schedule_assignments (
  entry_id uuid not null references public.schedule_entries(id) on delete restrict,
  employee_id uuid not null references public.staff_users(id) on delete restrict,
  primary key (entry_id,employee_id)
);
create index schedule_assignments_employee on public.schedule_assignments(employee_id,entry_id);
-- Defer until commit so entry and assignments can be written atomically in either order.
alter table public.schedule_entries add constraint schedule_responsible_is_assigned
  foreign key (id,responsible_id) references public.schedule_assignments(entry_id,employee_id)
  deferrable initially deferred;
create function public.check_schedule_assignments() returns trigger language plpgsql set search_path = '' as $$
declare target uuid; s public.schedule_entries%rowtype; n integer;
begin
  if tg_table_name = 'schedule_entries' then target := new.id;
  elsif tg_op = 'DELETE' then target := old.entry_id;
  else target := new.entry_id; end if;
  select * into s from public.schedule_entries where id=target;
  if not found then return null; end if;
  select count(*) into n from public.schedule_assignments where entry_id=target;
  if n < 1 or (s.kind='OPERATIONAL' and n <> 1) then
    raise exception 'Schedule requires valid employee allocation' using errcode='23514';
  end if;
  if s.kind='OPERATIONAL' and s.status<>'CANCELLED' and exists (
    select 1 from public.schedule_entries other
    join public.schedule_assignments a on a.entry_id=other.id
    join public.schedule_assignments b on b.entry_id=target
    where other.job_id=s.job_id and other.status<>'CANCELLED' and a.employee_id<>b.employee_id
  ) then raise exception 'One worker is required across all job periods' using errcode='23514'; end if;
  return null;
end $$;
revoke all on function public.check_schedule_assignments() from public,anon,authenticated;
grant execute on function public.check_schedule_assignments() to service_role;
create constraint trigger schedule_entry_assignments after insert or update on public.schedule_entries
  deferrable initially deferred for each row execute function public.check_schedule_assignments();
create constraint trigger schedule_assignment_count after insert or update or delete on public.schedule_assignments
  deferrable initially deferred for each row execute function public.check_schedule_assignments();
create index schedule_entries_range on public.schedule_entries(starts_at,ends_at) where status <> 'CANCELLED';
create index schedule_entries_overlap on public.schedule_entries using gist (tstzrange(starts_at,ends_at,'[)'));
create index schedule_entries_job on public.schedule_entries(job_id,status);
create index schedule_entries_entity_range on public.schedule_entries(entity_id,starts_at);
create index schedule_entries_sync on public.schedule_entries(sync_status,updated_at) where sync_status <> 'SYNCED';
create table public.schedule_preparation_tasks (
  entry_id uuid primary key references public.schedule_entries(id) on delete restrict,
  employee_id uuid not null references public.staff_users(id) on delete restrict,
  status text not null check (status in ('OUTSTANDING','COMPLETED','CANCELLED')),
  created_at timestamptz not null default now(),
  closed_at timestamptz,
  check ((status='OUTSTANDING') = (closed_at is null))
);
create index schedule_preparation_owner on public.schedule_preparation_tasks(employee_id,created_at) where status='OUTSTANDING';
-- Append-only lifecycle hooks, also suitable for a future notification consumer. No email is dispatched.
create table public.schedule_events (
  id uuid primary key default gen_random_uuid(),
  entry_id uuid not null references public.schedule_entries(id) on delete restrict,
  actor_id uuid not null references public.staff_users(id) on delete restrict,
  at timestamptz not null default now(),
  source text not null default 'USER' check (source in ('USER','SYNC','SYSTEM')),
  event_type text not null check (event_type in ('CREATED','UPDATED','CANCELLED','COMPLETED','QUOTE_LINKED','SYNC_FAILED')),
  before_value jsonb not null default '{}'::jsonb,
  after_value jsonb not null default '{}'::jsonb,
  acknowledged_conflicts text
);
create index schedule_events_entry on public.schedule_events(entry_id,at,id);
alter table public.schedule_entries enable row level security;
alter table public.schedule_assignments enable row level security;
alter table public.schedule_preparation_tasks enable row level security;
alter table public.schedule_events enable row level security;
revoke all on public.schedule_entries,public.schedule_assignments,public.schedule_preparation_tasks,public.schedule_events from public,anon,authenticated,service_role;
grant select,insert,update on public.schedule_entries,public.schedule_preparation_tasks to service_role;
grant select,insert,delete on public.schedule_assignments to service_role;
grant select,insert on public.schedule_events to service_role;
