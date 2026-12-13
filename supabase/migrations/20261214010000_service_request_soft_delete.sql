-- DEF-010: a deleted service request is hidden, not removed, so its reference number, links and append-only history stay.
-- Forward-only and additive. No DROP, TRUNCATE, DELETE or data rewrite; both columns are nullable, so existing rows stay
-- active. The existing service_role grants already cover the new columns.
set lock_timeout = '5s';

alter table public.service_requests
  add column deleted_at timestamptz,
  add column deleted_by uuid references public.staff_users(id) on delete restrict,
  add constraint service_requests_deleted_pair check ((deleted_at is null) = (deleted_by is null));
