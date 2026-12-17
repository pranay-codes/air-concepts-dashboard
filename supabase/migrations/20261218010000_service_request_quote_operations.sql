-- DEF-096: draft quotes created by hand from a service request, with or without an appointment.
set lock_timeout = '5s';

alter table public.green_line_entity_settings
  add column request_quote_expiry_days smallint not null default 14
  check (request_quote_expiry_days between 1 and 365);

create table public.service_request_quote_operations (
  -- Chosen by the browser, so a repeated submit cannot create a second quote; also the Xero idempotency key.
  operation_id uuid primary key,
  entity_id uuid not null,
  request_id uuid not null,
  actor_id uuid not null,
  status text not null check (status in ('PENDING','CONFIRMED','LINKED','RESOLVED','UNKNOWN','FAILED')),
  tenant_id uuid not null,
  contact_id uuid not null,
  request_reference text not null,
  external_id uuid,
  error_code text check (error_code is null or error_code ~ '^[A-Z0-9_]{1,80}$'),
  link_attempts integer not null default 0 check (link_attempts between 0 and 5),
  next_attempt_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  foreign key (entity_id,request_id) references public.service_requests(entity_id,id) on delete restrict,
  check ((status in ('CONFIRMED','LINKED','RESOLVED')) = (external_id is not null))
);
create unique index service_request_quote_unresolved on public.service_request_quote_operations(request_id)
  where status in ('PENDING','CONFIRMED','UNKNOWN');
create index service_request_quote_request on public.service_request_quote_operations(entity_id,request_id);
alter table public.service_request_quote_operations enable row level security;
revoke all on public.service_request_quote_operations from public,anon,authenticated,service_role;
grant select,insert,update on public.service_request_quote_operations to service_role;
