-- QP-02, QP-03: quote lines captured on a visit, and the visits whose lines went into a hand-made quote.
-- Forward-only. No DROP, TRUNCATE, DELETE or data rewrite.
set lock_timeout = '5s';

create table public.service_request_quote_preparations (
  entry_id uuid primary key,
  entity_id uuid not null,
  request_id uuid not null,
  lines jsonb not null check (jsonb_typeof(lines) = 'array' and jsonb_array_length(lines) <= 50),
  version integer not null default 0 check (version >= 0),
  updated_by uuid not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  foreign key (entity_id,entry_id) references public.schedule_entries(entity_id,id) on delete restrict,
  foreign key (entity_id,request_id) references public.service_requests(entity_id,id) on delete restrict
);
create index service_request_quote_preparations_request
  on public.service_request_quote_preparations(entity_id,request_id);
alter table public.service_request_quote_preparations enable row level security;
revoke all on public.service_request_quote_preparations from public,anon,authenticated,service_role;
grant select,insert,update on public.service_request_quote_preparations to service_role;

alter table public.service_request_quote_operations
  add column preparation_entry_ids uuid[] not null default '{}';
