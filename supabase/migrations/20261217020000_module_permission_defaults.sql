-- DEF-087: Scheduling now defaults to Read Only, so an explicit NO_ACCESS must be storable.
-- Absence of a row means "use the default"; the application treats Director and My Work separately.
-- Existing users without a scheduling row therefore become Read Only; no data is backfilled.
set lock_timeout = '5s';

alter table public.module_permissions
  drop constraint if exists module_permissions_level_check;
alter table public.module_permissions
  add constraint module_permissions_level_check
  check (level in ('NO_ACCESS', 'READ_ONLY', 'READ_WRITE'));
