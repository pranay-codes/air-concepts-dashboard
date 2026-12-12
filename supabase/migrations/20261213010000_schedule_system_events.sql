-- Allow system-origin scheduling events without assigning them to a person.
set lock_timeout = '5s';
alter table public.schedule_events alter column actor_id drop not null;
alter table public.schedule_events add constraint schedule_events_user_actor_required
  check (source <> 'USER' or actor_id is not null) not valid;
alter table public.schedule_events validate constraint schedule_events_user_actor_required;
