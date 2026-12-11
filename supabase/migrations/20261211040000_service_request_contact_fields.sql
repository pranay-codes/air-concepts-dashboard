-- SR-FR-01: contact name, email, phone and mobile held separately on a service request.
-- Forward-only and additive. No DROP, TRUNCATE, DELETE or data rewrite. contact_details stays as the readable summary,
-- so requests recorded before this change keep their text with the new columns empty.
set lock_timeout = '5s';

alter table public.service_requests
  add column contact_name text not null default '' check (length(contact_name) <= 255),
  add column contact_email text not null default '' check (length(contact_email) <= 255),
  add column contact_phone text not null default '' check (length(contact_phone) <= 50),
  add column contact_mobile text not null default '' check (length(contact_mobile) <= 50);
