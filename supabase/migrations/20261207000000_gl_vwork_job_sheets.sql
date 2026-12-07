set lock_timeout = '5s';

alter table public.vwork_job_operations add column create_confirmed_invoice_id uuid;

create table public.vwork_job_sheets (
  id uuid primary key default gen_random_uuid(),
  entity_id uuid not null,
  job_id uuid not null,
  tenant_id uuid not null,
  invoice_id uuid not null,
  status text not null default 'PENDING' check (status in ('PENDING','ATTACHED','FAILED','UNKNOWN')),
  attachment_id uuid,
  upload_size integer check (upload_size > 0 and upload_size <= 10000000),
  upload_sha256 text check (upload_sha256 ~ '^[a-f0-9]{64}$'),
  claim_token uuid,
  attempts integer not null default 0,
  next_attempt_at timestamptz default now(),
  last_error text,
  upstream_status integer,
  foreign key (entity_id, job_id) references public.vwork_jobs(entity_id, id) on delete restrict,
  unique (entity_id, job_id, tenant_id, invoice_id),
  check ((status = 'ATTACHED') = (attachment_id is not null))
);

create index vwork_job_sheets_due on public.vwork_job_sheets(next_attempt_at) where next_attempt_at is not null;
alter table public.vwork_job_sheets enable row level security;
revoke all on public.vwork_job_sheets from public, anon, authenticated;
grant select, insert, update on public.vwork_job_sheets to service_role;
