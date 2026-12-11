-- SR-FR-01..09, SR-INT-05/07: the service request parent record, its audit trail and the Xero contact reservation.
-- Forward-only and additive. No DROP, TRUNCATE, DELETE or data rewrite. Existing rows get a null request link.
set lock_timeout = '5s';

create table public.service_requests (
  id uuid primary key,
  entity_id uuid not null references public.entities(id) on delete restrict,
  reference text not null check (reference ~ '^SR-[0-9]{4,9}$'),
  customer_name text not null check (length(customer_name) between 1 and 500),
  contact_details text not null check (length(contact_details) between 1 and 2000),
  site_address text not null check (length(site_address) between 1 and 2000),
  issue_description text not null check (length(issue_description) between 1 and 4000),
  notes text not null default '' check (length(notes) <= 4000),
  source text not null default 'PHONE' check (source in ('PHONE','EMAIL','WALK_IN','OTHER')),
  equipment_note text not null default '' check (length(equipment_note) <= 500),
  preferred_date date,
  xero_contact_id uuid,
  contact_tenant_id uuid,
  -- The accountable person. action_owner_id is derived: whoever holds the next action.
  owner_id uuid references public.staff_users(id) on delete restrict,
  status text not null default 'NEW' check (status in ('NEW','ASSESSMENT_SCHEDULED','AWAITING_QUOTE','QUOTE_OUT',
    'QUOTE_DECISION','JOB_TO_CREATE','JOB_TO_SCHEDULE','JOB_SCHEDULED','READY_TO_INVOICE','INVOICE_DRAFT','INVOICED',
    'CLOSURE_TO_CONFIRM','CLOSED')),
  next_action text not null default 'ARRANGE_ASSESSMENT' check (next_action ~ '^[A-Z_]{1,40}$'),
  action_owner_id uuid references public.staff_users(id) on delete restrict,
  attention_codes text[] not null default '{}' check (attention_codes <@ array['UNASSIGNED','QUOTE_DECISION_NEEDED',
    'CHARGEABLE_VISIT','INVOICE_NEEDS_REVIEW','VWORK_JOB_CANCELLED']::text[]),
  other_quotes smallint not null default 0 check (other_quotes >= 0),
  other_jobs smallint not null default 0 check (other_jobs >= 0),
  status_entered_at timestamptz not null default now(),
  overdue_after date,
  close_reason text check (close_reason in ('PAID','RESOLVED','NO_QUOTE_NEEDED','CUSTOMER_DECLINED','LOST','DUPLICATE','OTHER')),
  closing_note text check (closing_note is null or length(closing_note) between 1 and 500),
  closed_at timestamptz,
  -- Set when a person reopens a request, so payment never closes it again behind their back.
  auto_close_disabled boolean not null default false,
  created_by uuid not null references public.staff_users(id) on delete restrict,
  request_hash text not null check (request_hash ~ '^[0-9a-f]{64}$'),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version integer not null default 0 check (version >= 0),
  constraint service_requests_entity_id unique (entity_id, id),
  constraint service_requests_reference unique (entity_id, reference),
  constraint service_requests_contact_pair check ((xero_contact_id is null) = (contact_tenant_id is null)),
  constraint service_requests_contact_entity foreign key (entity_id, contact_tenant_id, xero_contact_id)
    references public.schedule_xero_contacts(entity_id, tenant_id, contact_id) on delete restrict,
  constraint service_requests_closed_reason check ((status = 'CLOSED') = (close_reason is not null)),
  constraint service_requests_closed_at check ((status = 'CLOSED') = (closed_at is not null))
);
create index service_requests_open on public.service_requests(entity_id, status, status_entered_at) where status <> 'CLOSED';
create index service_requests_action_owner on public.service_requests(action_owner_id) where status <> 'CLOSED';
create index service_requests_contact on public.service_requests(entity_id, contact_tenant_id, xero_contact_id)
  where xero_contact_id is not null;
create index service_requests_updated on public.service_requests(entity_id, updated_at desc);

-- Per-entity reference numbers. Incremented with one upsert, so concurrent creates cannot share a number.
create table public.service_request_counters (
  entity_id uuid primary key references public.entities(id) on delete restrict,
  last_number integer not null check (last_number > 0)
);

create table public.service_request_events (
  id bigserial primary key,
  entity_id uuid not null references public.entities(id) on delete restrict,
  request_id uuid not null,
  at timestamptz not null default now(),
  actor_id uuid references public.staff_users(id) on delete restrict,
  source text not null check (source in ('USER','SYSTEM')),
  event_type text not null check (event_type ~ '^[A-Z][A-Z0-9_]{1,63}$'),
  before_value jsonb not null default '{}'::jsonb check (jsonb_typeof(before_value) = 'object'),
  after_value jsonb not null default '{}'::jsonb check (jsonb_typeof(after_value) = 'object'),
  check ((source = 'USER') = (actor_id is not null)),
  foreign key (entity_id, request_id) references public.service_requests(entity_id, id) on delete restrict
);
create index service_request_events_request on public.service_request_events(request_id, at desc, id desc);

-- Xero contact creation is reserved before Xero is called. No payloads or credentials are stored.
create table public.service_request_operations (
  id uuid primary key,
  entity_id uuid not null references public.entities(id) on delete restrict,
  request_id uuid not null,
  kind text not null check (kind = 'XERO_CREATE_CONTACT'),
  status text not null check (status in ('PENDING','SUCCEEDED','UNKNOWN','FAILED')),
  attempt smallint not null default 1 check (attempt between 1 and 20),
  tenant_id uuid not null,
  request_fingerprint text not null check (request_fingerprint ~ '^[0-9a-f]{64}$'),
  external_id uuid,
  error_code text check (error_code ~ '^[A-Z0-9_]{1,80}$'),
  upstream_status integer check (upstream_status between 0 and 599),
  requested_by uuid not null references public.staff_users(id) on delete restrict,
  requested_at timestamptz not null default now(),
  completed_at timestamptz,
  foreign key (entity_id, request_id) references public.service_requests(entity_id, id) on delete restrict,
  unique (request_id, kind, attempt),
  check ((status in ('PENDING','UNKNOWN')) = (completed_at is null)),
  check ((status = 'SUCCEEDED') = (external_id is not null))
);
create unique index service_request_operations_one_active on public.service_request_operations(request_id, kind)
  where status in ('PENDING','UNKNOWN');
create unique index service_request_operations_one_success on public.service_request_operations(request_id, kind)
  where status = 'SUCCEEDED';
-- Two requests for the same customer name cannot create the contact at the same time.
create unique index service_request_operations_same_contact on public.service_request_operations(entity_id, tenant_id, request_fingerprint)
  where status in ('PENDING','UNKNOWN');

-- Links from existing records. Composite keys make a cross-entity link impossible.
alter table public.schedule_entries add column service_request_id uuid;
alter table public.schedule_entries add constraint schedule_entries_service_request
  foreign key (entity_id, service_request_id) references public.service_requests(entity_id, id) on delete restrict not valid;
alter table public.schedule_entries validate constraint schedule_entries_service_request;
create index schedule_entries_service_request on public.schedule_entries(service_request_id) where service_request_id is not null;

alter table public.work_items add column service_request_id uuid;
alter table public.work_items add constraint work_items_service_request
  foreign key (entity_id, service_request_id) references public.service_requests(entity_id, id) on delete restrict not valid;
alter table public.work_items validate constraint work_items_service_request;
create index work_items_service_request on public.work_items(service_request_id) where service_request_id is not null;

alter table public.vwork_jobs add column service_request_id uuid;
alter table public.vwork_jobs add constraint vwork_jobs_service_request
  foreign key (entity_id, service_request_id) references public.service_requests(entity_id, id) on delete restrict not valid;
alter table public.vwork_jobs validate constraint vwork_jobs_service_request;
create index vwork_jobs_service_request on public.vwork_jobs(service_request_id) where service_request_id is not null;

alter table public.service_requests enable row level security;
alter table public.service_request_counters enable row level security;
alter table public.service_request_events enable row level security;
alter table public.service_request_operations enable row level security;
revoke all on table public.service_requests, public.service_request_counters, public.service_request_events,
  public.service_request_operations from public, anon, authenticated, service_role;
grant select, insert, update on table public.service_requests, public.service_request_counters,
  public.service_request_operations to service_role;
-- Audit events are append-only.
grant select, insert on table public.service_request_events to service_role;
revoke all on sequence public.service_request_events_id_seq from public, anon, authenticated;
grant usage, select on sequence public.service_request_events_id_seq to service_role;
