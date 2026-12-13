-- DEF-003: reserve one provider creation operation for each completed assessment.
set lock_timeout = '5s';
create table public.schedule_draft_quote_operations (
  entry_id uuid primary key,
  entity_id uuid not null,
  request_id uuid not null,
  operation_id uuid not null unique,
  status text not null check (status in ('QUEUED','PENDING','CONFIRMED','LINKED','RESOLVED','UNKNOWN','FAILED')),
  tenant_id uuid,
  contact_id uuid,
  request_reference text,
  external_id uuid,
  error_code text check (error_code is null or error_code ~ '^[A-Z0-9_]{1,80}$'),
  link_attempts integer not null default 0 check (link_attempts between 0 and 5),
  next_attempt_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  foreign key (entity_id,entry_id) references public.schedule_entries(entity_id,id) on delete restrict,
  foreign key (entity_id,request_id) references public.service_requests(entity_id,id) on delete restrict,
  check ((status in ('CONFIRMED','LINKED','RESOLVED')) = (external_id is not null)),
  check (status not in ('CONFIRMED','LINKED','RESOLVED') or (tenant_id is not null and contact_id is not null and request_reference is not null))
);
create index schedule_draft_quote_pending on public.schedule_draft_quote_operations(status,created_at)
  where status in ('QUEUED','CONFIRMED');
create index schedule_draft_quote_request on public.schedule_draft_quote_operations(entity_id,request_id);
alter table public.schedule_draft_quote_operations enable row level security;
revoke all on public.schedule_draft_quote_operations from public,anon,authenticated,service_role;
grant select,insert,update on public.schedule_draft_quote_operations to service_role;
