-- GL-XB-02..04: changed-since cursors, a local copy of Xero sales invoices for matching vWork jobs, and the Xero limit
-- headers in the provider audit. Forward-only and additive. Xero remains the source of truth.
set lock_timeout = '5s';

create table public.xero_sync_cursors (
  entity_id uuid not null references public.entities(id) on delete restrict,
  kind text not null check (kind in ('INVOICES','QUOTES')),
  tenant_id uuid,
  synced_to timestamptz,
  full_at timestamptz,
  attempted_at timestamptz,
  primary key (entity_id, kind)
);

create table public.xero_sales_invoices (
  entity_id uuid not null references public.entities(id) on delete restrict,
  tenant_id uuid not null,
  invoice_id uuid not null,
  invoice_number text,
  reference text,
  status text not null check (status in ('DRAFT','SUBMITTED','AUTHORISED','PAID','VOIDED','DELETED')),
  total numeric(18,4),
  amount_due numeric(18,4),
  invoice_date date,
  due_date date,
  sent_to_contact boolean,
  contact_id uuid,
  fetched_at timestamptz not null default now(),
  primary key (entity_id, tenant_id, invoice_id)
);

alter table public.xero_sync_cursors enable row level security;
alter table public.xero_sales_invoices enable row level security;
revoke all on table public.xero_sync_cursors, public.xero_sales_invoices from public, anon, authenticated;
grant select, insert, update on table public.xero_sync_cursors to service_role;
-- Delete: a copy row is dropped when Xero no longer returns that invoice by ID.
grant select, insert, update, delete on table public.xero_sales_invoices to service_role;

alter table public.provider_api_audit
  add column rate_limit_problem text check (rate_limit_problem is null or length(rate_limit_problem) <= 40),
  add column day_limit_remaining integer;
