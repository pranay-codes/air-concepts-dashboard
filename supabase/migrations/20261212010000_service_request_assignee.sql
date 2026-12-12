-- SR-FR-08: anyone may reassign who a service request is with (the Assignee).
-- Forward-only and additive. No DROP, TRUNCATE, DELETE or data rewrite; both columns are nullable, so existing rows are unchanged.
-- The derived action_owner_id stays the single value that is read. An override is applied on top of it by the recalculation
-- and holds only while the request stays at the step it was set on (assignee_override_step = status ':' next action).
-- When the step moves on, the recalculation clears the override and the workflow holder applies again.
set lock_timeout = '5s';

alter table public.service_requests
  add column assignee_override_id uuid references public.staff_users(id) on delete restrict,
  add column assignee_override_step text check (length(assignee_override_step) <= 100),
  add constraint service_requests_assignee_override_pair
    check ((assignee_override_id is null) = (assignee_override_step is null));
