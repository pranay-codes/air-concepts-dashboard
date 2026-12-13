-- DEF-005: the vWork job type chosen when a visit is completed as "Quote needed". When the linked quote is accepted, the
-- dashboard creates the vWork job from this template. Additive and nullable (expand only); existing grants already cover it.
set lock_timeout = '5s';
alter table public.schedule_entries add column vwork_template_ref text
  check (vwork_template_ref is null or vwork_template_ref ~ '^[0-9]{1,32}$');
alter table public.schedule_entries add constraint schedule_entries_vwork_template_quote_needed
  check (vwork_template_ref is null or (kind is not distinct from 'QUOTING' and outcome is not distinct from 'QUOTE_NEEDED')) not valid;
alter table public.schedule_entries validate constraint schedule_entries_vwork_template_quote_needed;
