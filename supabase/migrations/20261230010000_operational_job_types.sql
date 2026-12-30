-- FR-01, FR-02: job types, breakdown and maintenance bookings without a quote, and invoices for chargeable resolved visits.
-- Forward-only. No DROP TABLE, TRUNCATE, DELETE or data rewrite. Existing operational entries keep a null job_type.
-- Human approval required: one CHECK constraint on schedule_entries is replaced with a wider one. An operational entry must
-- still have its vWork job, except a breakdown or maintenance booking on a service request that is waiting for its job.
set lock_timeout = '5s';

-- One row per booking, shared by all its days, so a booking can only ever have one vWork job.
create table public.schedule_job_operations (
  id uuid primary key,
  entity_id uuid not null references public.entities(id) on delete restrict,
  request_id uuid not null,
  job_type text not null check (job_type in ('BREAKDOWN','MAINTENANCE')),
  reference text not null check (reference ~ '^SR-[0-9]{4,9}-[0-9a-f]{8}$'),
  status text not null default 'QUEUED' check (status in ('QUEUED','PENDING','SUCCEEDED','UNKNOWN','FAILED')),
  error_code text check (error_code is null or error_code ~ '^[A-Z0-9_]{1,80}$'),
  attempts integer not null default 0 check (attempts >= 0),
  last_attempt_at timestamptz,
  -- What was sent to vWork; the draft invoice is written from this copy.
  contact_id uuid,
  contact_tenant_id uuid,
  description text check (description is null or length(description) between 1 and 4000),
  site_address text check (site_address is null or length(site_address) between 1 and 2000),
  job_id uuid,
  created_by uuid not null references public.staff_users(id) on delete restrict,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (entity_id, id),
  unique (entity_id, reference),
  unique (job_id),
  foreign key (entity_id, request_id) references public.service_requests(entity_id, id) on delete restrict,
  foreign key (entity_id, job_id) references public.vwork_jobs(entity_id, id) on delete restrict,
  check ((status = 'SUCCEEDED') = (job_id is not null)),
  check (status <> 'SUCCEEDED' or (contact_id is not null and contact_tenant_id is not null and description is not null and site_address is not null))
);
create index schedule_job_operations_request on public.schedule_job_operations(entity_id, request_id);

alter table public.schedule_entries add column job_type text
  check (job_type in ('BREAKDOWN','MAINTENANCE','SUPPLY_INSTALLATION'));
alter table public.schedule_entries add column job_operation_id uuid;
alter table public.schedule_entries add constraint schedule_entries_job_operation
  foreign key (entity_id, job_operation_id) references public.schedule_job_operations(entity_id, id) on delete restrict not valid;
alter table public.schedule_entries validate constraint schedule_entries_job_operation;
create index schedule_entries_job_operation on public.schedule_entries(job_operation_id) where job_operation_id is not null;

-- The original activity check is unnamed, so find it by the job column it covers and fail if that is not exactly one.
do $$
declare found_name text; found_count integer;
begin
  select count(*), min(con.conname::text) into found_count, found_name
  from pg_constraint con
  where con.conrelid = 'public.schedule_entries'::regclass and con.contype = 'c'
    and (select a.attnum from pg_attribute a
      where a.attrelid = 'public.schedule_entries'::regclass and a.attname = 'job_id') = any(con.conkey);
  if found_count <> 1 then
    raise exception 'Expected one activity check on schedule_entries, found %', found_count;
  end if;
  execute format('alter table public.schedule_entries drop constraint %I', found_name);
end $$;
alter table public.schedule_entries add constraint schedule_entries_activity_check check (
  (kind = 'QUOTING' and job_id is null and job_type is null and job_operation_id is null
    and responsible_id is not null and sync_status is null)
  or (kind = 'OPERATIONAL' and responsible_id is null and quote_item_id is null and sync_status is not null
    and status in ('SCHEDULED','CANCELLED')
    and (job_operation_id is null or (job_type is not null and job_type in ('BREAKDOWN','MAINTENANCE')))
    and (job_id is not null or (job_operation_id is not null and service_request_id is not null)))) not valid;
alter table public.schedule_entries validate constraint schedule_entries_activity_check;

-- One row per chargeable visit resolved on site, so a visit can only ever have one automatic invoice.
create table public.schedule_visit_invoice_operations (
  entry_id uuid primary key,
  entity_id uuid not null,
  request_id uuid,
  operation_id uuid not null unique,
  reference text not null check (length(reference) between 1 and 255),
  status text not null default 'QUEUED' check (status in ('QUEUED','PENDING','CREATED','UNKNOWN','FAILED')),
  error_code text check (error_code is null or error_code ~ '^[A-Z0-9_]{1,80}$'),
  tenant_id uuid,
  contact_id uuid,
  invoice_id uuid,
  invoice_number text,
  invoice_status text,
  lookups integer not null default 0 check (lookups between 0 and 5),
  next_attempt_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (entity_id, reference),
  foreign key (entity_id, entry_id) references public.schedule_entries(entity_id, id) on delete restrict,
  foreign key (entity_id, request_id) references public.service_requests(entity_id, id) on delete restrict,
  check ((status = 'CREATED') = (invoice_id is not null)),
  check (status <> 'CREATED' or tenant_id is not null)
);
create unique index schedule_visit_invoice_one on public.schedule_visit_invoice_operations(tenant_id, invoice_id)
  where invoice_id is not null;
create index schedule_visit_invoice_pending on public.schedule_visit_invoice_operations(status, next_attempt_at)
  where status in ('QUEUED','PENDING','UNKNOWN');
create index schedule_visit_invoice_request on public.schedule_visit_invoice_operations(entity_id, request_id);

-- The Director's vWork template for each quote-free job type. No row means it has not been chosen; nothing is assumed.
create table public.vwork_job_type_templates (
  entity_id uuid not null references public.entities(id) on delete restrict,
  job_type text not null check (job_type in ('BREAKDOWN','MAINTENANCE')),
  template_ref text check (template_ref is null or template_ref ~ '^[0-9]{1,32}$'),
  updated_by uuid not null references public.staff_users(id) on delete restrict,
  updated_at timestamptz not null default now(),
  primary key (entity_id, job_type)
);

alter table public.schedule_job_operations enable row level security;
alter table public.schedule_visit_invoice_operations enable row level security;
alter table public.vwork_job_type_templates enable row level security;
revoke all on public.schedule_job_operations, public.schedule_visit_invoice_operations, public.vwork_job_type_templates
  from public, anon, authenticated, service_role;
grant select, insert, update on public.schedule_job_operations, public.schedule_visit_invoice_operations,
  public.vwork_job_type_templates to service_role;
