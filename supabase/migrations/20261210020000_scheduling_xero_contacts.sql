-- FR-SCHED contact-link amendment: verified local snapshots; no provider reads or writes on deployment.
set lock_timeout = '5s';
create table public.schedule_xero_contacts (
  entity_id uuid not null references public.entities(id) on delete restrict,
  tenant_id uuid not null,
  contact_id uuid not null,
  name text not null check (length(name) between 1 and 500),
  contact_details text not null check (length(contact_details)<=10000),
  street_address text not null check (length(street_address)<=10000),
  postal_address text not null check (length(postal_address)<=10000),
  fetched_at timestamptz not null,
  primary key (entity_id,tenant_id,contact_id)
);
alter table public.schedule_xero_contacts enable row level security;
revoke all on public.schedule_xero_contacts from public,anon,authenticated,service_role;
grant select,insert,update on public.schedule_xero_contacts to service_role;
alter table public.schedule_entries add column xero_contact_id uuid;
alter table public.schedule_entries add column contact_tenant_id uuid;
alter table public.schedule_entries add constraint schedule_contact_pair
  check ((xero_contact_id is null)=(contact_tenant_id is null));
alter table public.schedule_entries add constraint schedule_contact_entity
  foreign key (entity_id,contact_tenant_id,xero_contact_id)
  references public.schedule_xero_contacts(entity_id,tenant_id,contact_id) on delete restrict;
create index schedule_entries_contact on public.schedule_entries(entity_id,contact_tenant_id,xero_contact_id)
  where xero_contact_id is not null;
