-- SCHED-CAL-03: the Director may choose the colour of each entity on the schedule.
-- Forward-only and additive. Null keeps the automatic colour; no row is changed, and RLS and grants are unchanged.
set lock_timeout = '5s';

alter table public.entities add column calendar_colour text
  constraint entities_calendar_colour_format check (calendar_colour ~ '^#[0-9a-f]{6}$');
