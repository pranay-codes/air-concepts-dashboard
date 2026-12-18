-- DEF-097: the vWork job template chosen when a draft quote is created by hand from a service request. Internal to the
-- dashboard (never sent to Xero); the automatic job uses it, as it does a quoting visit's template. Additive and nullable
-- (expand only); the existing grants on the table already cover the new column.
set lock_timeout = '5s';

alter table public.service_request_quote_operations
  add column vwork_template_ref text
  check (vwork_template_ref is null or vwork_template_ref ~ '^[0-9]{1,32}$');
