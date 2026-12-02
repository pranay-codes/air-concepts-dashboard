-- GL-VJ-01..09: vWork Jobs. Service Jobs (work_items) now ends at JOB_CREATED; every vWork job, its latest vWork status and
-- the completed-job invoicing workflow live in vwork_jobs. Forward-only: no DROP TABLE, TRUNCATE or DELETE; the invoice
-- columns on work_items stay (expand and contract) but are no longer written. The only constraint replaced is the stage
-- check, as in 20261124010000 and 20261124020000.
-- A vWork job has at most one Xero quote (work_items.vwork_job_id is already unique, so the quote is derived by join) and
-- at most one Xero invoice (unique per entity below).
set local lock_timeout = '5s';

create table public.vwork_jobs (
  id uuid primary key default gen_random_uuid(),
  entity_id uuid not null references public.entities(id) on delete restrict,
  -- One vWork account serves every entity, so a vWork job ID is unique across entities.
  vwork_job_id text not null check (length(vwork_job_id) between 1 and 120),
  reference text check (reference is null or length(reference) between 1 and 255),
  customer_name text check (customer_name is null or length(customer_name) <= 500),
  description text check (description is null or length(description) <= 2000),
  -- The vWork status exactly as vWork reports it. It is never derived from the invoicing status.
  vwork_status text not null check (vwork_status in ('UNASSIGNED','UNPUBLISHED','DRAFT','PENDING','DECLINED','ASSIGNED',
    'POSTPONED','STARTED','PAUSED','CANCELED','COMPLETED')),
  worker_name text,
  scheduled_start timestamptz,
  completed_at timestamptz,
  vwork_deleted boolean not null default false,
  -- Xero invoice (at most one). Xero stays the source of truth; these columns are a cache of its last read.
  xero_invoice_id uuid,
  invoice_tenant_id uuid,
  invoice_number text,
  invoice_status text check (invoice_status is null or invoice_status in ('DRAFT','SUBMITTED','AUTHORISED','PAID','VOIDED','DELETED')),
  invoice_sent boolean,
  invoice_total numeric(18,4),
  invoice_amount_due numeric(18,4),
  invoice_date date,
  invoice_due_date date,
  invoice_reference text,
  invoice_contact_id uuid,
  invoice_origin text check (invoice_origin is null or invoice_origin in ('DASHBOARD_DRAFT','REFERENCE_MATCH','MANUAL','MIGRATED')),
  -- Dashboard-owned invoicing workflow, separate from the vWork status.
  invoicing_status text not null default 'NOT_COMPLETED' check (invoicing_status in ('NOT_COMPLETED','READY_TO_INVOICE',
    'INVOICE_CREATED','INVOICED','NEEDS_REVIEW','NO_INVOICE_NEEDED')),
  review_reason text check (review_reason is null or review_reason ~ '^[A-Z0-9_]{1,80}$'),
  no_invoice_reason text check (no_invoice_reason is null or length(no_invoice_reason) between 1 and 500),
  owner_id uuid references public.staff_users(id) on delete restrict,
  historic boolean not null default false,
  first_completed_seen_at timestamptz,
  invoiced_at timestamptz,
  fetched_at timestamptz not null,
  last_invoice_check_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version integer not null default 0 check (version >= 0),
  constraint vwork_jobs_vwork_job unique (vwork_job_id),
  constraint vwork_jobs_entity_id_unique unique (entity_id, id),
  constraint vwork_jobs_invoice_required check (invoicing_status not in ('INVOICE_CREATED','INVOICED') or xero_invoice_id is not null),
  constraint vwork_jobs_no_invoice_reason check ((invoicing_status = 'NO_INVOICE_NEEDED') = (no_invoice_reason is not null))
);
create unique index vwork_jobs_entity_invoice on public.vwork_jobs(entity_id, xero_invoice_id) where xero_invoice_id is not null;
create index vwork_jobs_entity_status on public.vwork_jobs(entity_id, invoicing_status, completed_at desc);
create index vwork_jobs_entity_updated on public.vwork_jobs(entity_id, updated_at desc);
create index vwork_jobs_owner_open on public.vwork_jobs(owner_id) where invoicing_status in ('READY_TO_INVOICE','INVOICE_CREATED','NEEDS_REVIEW');
create index vwork_jobs_invoice_check on public.vwork_jobs(entity_id, last_invoice_check_at nulls first)
  where invoicing_status in ('READY_TO_INVOICE','INVOICE_CREATED','INVOICED','NEEDS_REVIEW');

create table public.vwork_job_events (
  id bigserial primary key,
  entity_id uuid not null references public.entities(id) on delete restrict,
  job_id uuid not null,
  at timestamptz not null default now(),
  actor_id uuid references public.staff_users(id) on delete restrict,
  source text not null check (source in ('USER','WEBHOOK','SYNC','SYSTEM')),
  event_type text not null check (event_type ~ '^[A-Z][A-Z0-9_]{1,63}$'),
  result text check (result is null or result ~ '^[A-Z0-9_]{1,80}$'),
  before jsonb not null default '{}'::jsonb check (jsonb_typeof(before) = 'object'),
  after jsonb not null default '{}'::jsonb check (jsonb_typeof(after) = 'object'),
  check ((source = 'USER') = (actor_id is not null)),
  foreign key (entity_id, job_id) references public.vwork_jobs(entity_id, id) on delete restrict
);
create index vwork_job_events_job on public.vwork_job_events(job_id, at desc, id desc);

-- Invoiced and draft-created notes written back to vWork. Tracked apart from the invoicing status.
create table public.vwork_job_notes (
  id uuid primary key default gen_random_uuid(),
  entity_id uuid not null references public.entities(id) on delete restrict,
  job_id uuid not null,
  kind text not null check (kind in ('DRAFT_CREATED','INVOICED')),
  xero_invoice_id uuid not null,
  body text not null check (length(body) between 1 and 1000),
  status text not null default 'PENDING' check (status in ('PENDING','POSTED','FAILED','UNKNOWN')),
  attempts smallint not null default 0 check (attempts >= 0),
  next_attempt_at timestamptz,
  last_error text check (last_error is null or last_error ~ '^[A-Z0-9_]{1,80}$'),
  requested_by uuid references public.staff_users(id) on delete restrict,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  posted_at timestamptz,
  foreign key (entity_id, job_id) references public.vwork_jobs(entity_id, id) on delete restrict,
  constraint vwork_job_notes_once unique (job_id, kind, xero_invoice_id),
  check ((status = 'POSTED') = (posted_at is not null))
);
create index vwork_job_notes_due on public.vwork_job_notes(next_attempt_at nulls first) where status in ('PENDING','FAILED','UNKNOWN');

-- Draft invoice creation is reserved before Xero is called. No payloads or credentials are stored.
create table public.vwork_job_operations (
  id uuid primary key,
  entity_id uuid not null references public.entities(id) on delete restrict,
  job_id uuid not null,
  kind text not null check (kind = 'XERO_CREATE_INVOICE'),
  status text not null check (status in ('PENDING','SUCCEEDED','UNKNOWN','FAILED')),
  outcome text check (outcome in ('CREATED','LINKED_EXISTING')),
  attempt smallint not null default 1 check (attempt between 1 and 20),
  lookup_reference text not null check (length(lookup_reference) between 1 and 255),
  request_fingerprint text not null check (request_fingerprint ~ '^[0-9a-f]{64}$'),
  external_id uuid,
  error_code text check (error_code ~ '^[A-Z0-9_]{1,80}$'),
  upstream_status integer check (upstream_status between 0 and 599),
  requested_by uuid references public.staff_users(id) on delete restrict,
  requested_at timestamptz not null default now(),
  completed_at timestamptz,
  foreign key (entity_id, job_id) references public.vwork_jobs(entity_id, id) on delete restrict,
  unique (job_id, kind, attempt),
  check ((status in ('PENDING','UNKNOWN')) = (completed_at is null)),
  check ((status = 'SUCCEEDED' and outcome is not null and external_id is not null)
    or (status = 'FAILED' and outcome is null and external_id is null)
    or (status in ('PENDING','UNKNOWN') and outcome is null and external_id is null))
);
create unique index vwork_job_operations_one_active on public.vwork_job_operations(job_id, kind) where status in ('PENDING','UNKNOWN');
create unique index vwork_job_operations_one_success on public.vwork_job_operations(job_id, kind) where status = 'SUCCEEDED';

-- Ready to Invoice emails. One row per job, kind and recipient, so repeated events never send twice.
create table public.vwork_job_notifications (
  id uuid primary key default gen_random_uuid(),
  entity_id uuid not null references public.entities(id) on delete restrict,
  job_id uuid not null,
  kind text not null check (kind in ('READY_TO_INVOICE')),
  recipient_id uuid not null references public.staff_users(id) on delete restrict,
  status text not null default 'PENDING' check (status in ('PENDING','SENT','FAILED','SKIPPED')),
  attempts smallint not null default 0 check (attempts >= 0),
  next_attempt_at timestamptz,
  last_error text check (last_error is null or last_error ~ '^[A-Z0-9_]{1,80}$'),
  created_at timestamptz not null default now(),
  sent_at timestamptz,
  foreign key (entity_id, job_id) references public.vwork_jobs(entity_id, id) on delete restrict,
  constraint vwork_job_notifications_once unique (job_id, kind, recipient_id),
  check ((status = 'SENT') = (sent_at is not null))
);
create index vwork_job_notifications_due on public.vwork_job_notifications(next_attempt_at nulls first) where status in ('PENDING','FAILED');

-- Webhook inbox. The body is kept (bounded) for audit and retry; vWork webhooks carry no credentials.
create table public.vwork_webhook_events (
  id uuid primary key default gen_random_uuid(),
  dedupe_key text not null unique check (length(dedupe_key) between 1 and 128),
  event_type text check (event_type is null or length(event_type) <= 80),
  resource text check (resource is null or length(resource) <= 80),
  resource_id text check (resource_id is null or length(resource_id) <= 120),
  job_id text check (job_id is null or length(job_id) between 1 and 120),
  event_time timestamptz,
  received_at timestamptz not null default now(),
  payload text not null check (length(payload) <= 65536),
  status text not null default 'RECEIVED' check (status in ('RECEIVED','PROCESSED','FAILED','IGNORED')),
  attempts smallint not null default 0 check (attempts >= 0),
  next_attempt_at timestamptz,
  last_error text check (last_error is null or last_error ~ '^[A-Z0-9_]{1,80}$'),
  processed_at timestamptz
);
create index vwork_webhook_events_due on public.vwork_webhook_events(next_attempt_at nulls first, received_at) where status in ('RECEIVED','FAILED');
create index vwork_webhook_events_cleanup on public.vwork_webhook_events(processed_at) where status in ('PROCESSED','IGNORED');

-- The one-off backfill that brings completed, uninvoiced jobs into the vWork Jobs table. Incremental reads reuse the
-- existing vwork_sync_cursors row for the entity, so a single vWork read serves both the quote link and this table.
create table public.vwork_job_sync_state (
  entity_id uuid primary key references public.entities(id) on delete restrict,
  backfill_from timestamptz not null,
  backfilled_at timestamptz,
  updated_at timestamptz not null default now()
);

-- Carry the existing vWork-linked work items into vwork_jobs before their stage is remapped. Insert only.
insert into public.vwork_jobs (entity_id, vwork_job_id, reference, customer_name, vwork_status, worker_name, scheduled_start,
  completed_at, xero_invoice_id, invoice_tenant_id, invoice_number, invoice_status, invoice_sent, invoice_total,
  invoice_amount_due, invoice_due_date, invoice_origin, invoicing_status, review_reason, no_invoice_reason, owner_id, historic,
  first_completed_seen_at, invoiced_at, fetched_at)
select w.entity_id, w.vwork_job_id, w.job_id, w.customer_name, coalesce(w.vwork_status, 'PENDING'), w.technician_name,
  w.scheduled_start, w.completed_at, w.xero_invoice_id, case when w.xero_invoice_id is null then null else w.xero_tenant_id end,
  w.invoice_number, w.invoice_status, w.invoice_sent, w.invoice_total, w.invoice_amount_due, w.invoice_due_date,
  case when w.xero_invoice_id is null then null else 'MIGRATED' end,
  case
    when w.stage = 'JOB_COMPLETED' then 'READY_TO_INVOICE'
    when w.stage in ('INVOICE_CREATED','INVOICED') and w.xero_invoice_id is not null then w.stage
    when w.stage in ('INVOICE_CREATED','INVOICED') then 'NEEDS_REVIEW'
    when w.stage = 'CLOSED' and w.close_reason = 'NO_INVOICE_NEEDED' then 'NO_INVOICE_NEEDED'
    when w.stage = 'CLOSED' and w.close_reason = 'PAID' and w.xero_invoice_id is not null then 'INVOICED'
    when w.stage = 'CLOSED' and w.close_reason = 'PAID' then 'NEEDS_REVIEW'
    when w.vwork_status = 'COMPLETED' then 'READY_TO_INVOICE'
    else 'NOT_COMPLETED' end,
  case when w.stage in ('INVOICE_CREATED','INVOICED') and w.xero_invoice_id is null then 'INVOICE_NOT_LINKED'
       when w.stage = 'CLOSED' and w.close_reason = 'PAID' and w.xero_invoice_id is null then 'INVOICE_NOT_LINKED' end,
  case when w.stage = 'CLOSED' and w.close_reason = 'NO_INVOICE_NEEDED' then coalesce(w.closing_note, 'Closed as no invoice needed') end,
  case when w.stage in ('JOB_COMPLETED','INVOICE_CREATED') then w.owner_id end,
  true, w.completed_at,
  case when w.stage in ('INVOICED') or (w.stage = 'CLOSED' and w.close_reason = 'PAID') then w.updated_at end,
  w.updated_at
from public.work_items w
where w.vwork_job_id is not null;

alter table public.work_items drop constraint if exists work_items_stage_check;
update public.work_items set stage = 'JOB_CREATED'
  where stage in ('SCHEDULED','WORK_IN_PROGRESS','JOB_COMPLETED','INVOICE_CREATED','INVOICED')
     or (stage = 'TO_SCHEDULE' and vwork_job_id is not null);
alter table public.work_items add constraint work_items_stage_check check (stage in ('QUOTED','TO_SCHEDULE','JOB_CREATED','CLOSED'));

alter table public.vwork_jobs enable row level security;
alter table public.vwork_job_events enable row level security;
alter table public.vwork_job_notes enable row level security;
alter table public.vwork_job_operations enable row level security;
alter table public.vwork_job_notifications enable row level security;
alter table public.vwork_webhook_events enable row level security;
alter table public.vwork_job_sync_state enable row level security;
revoke all on table public.vwork_jobs, public.vwork_job_events, public.vwork_job_notes, public.vwork_job_operations,
  public.vwork_job_notifications, public.vwork_webhook_events, public.vwork_job_sync_state from public, anon, authenticated;
revoke all on table public.vwork_jobs, public.vwork_job_events, public.vwork_job_notes, public.vwork_job_operations,
  public.vwork_job_notifications, public.vwork_webhook_events, public.vwork_job_sync_state from service_role;
grant select, insert, update on table public.vwork_jobs, public.vwork_job_notes, public.vwork_job_operations,
  public.vwork_job_notifications, public.vwork_job_sync_state to service_role;
-- Audit events are append-only. Processed webhook rows may be purged by the retention job.
grant select, insert on table public.vwork_job_events to service_role;
grant select, insert, update, delete on table public.vwork_webhook_events to service_role;
revoke all on sequence public.vwork_job_events_id_seq from public, anon, authenticated;
grant usage, select on sequence public.vwork_job_events_id_seq to service_role;
