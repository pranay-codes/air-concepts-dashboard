-- ADMIN-ROLE: add the fixed-access Admin role. Forward-only; no data is changed.
set local lock_timeout = '5s';

alter table public.staff_users drop constraint if exists staff_users_role_check;
alter table public.staff_users
  add constraint staff_users_role_check
  check (role in ('DIRECTOR', 'ADMIN', 'FINANCIAL_ADMIN', 'STANDARD_USER'));

alter table public.staff_provisions drop constraint if exists staff_provisions_role_check;
alter table public.staff_provisions
  add constraint staff_provisions_role_check
  check (role in ('DIRECTOR', 'ADMIN', 'FINANCIAL_ADMIN', 'STANDARD_USER'));

-- Defence in depth: an Admin can never be a schedule assignee, whatever the application does.
create or replace function public.reject_admin_schedule_assignment() returns trigger
language plpgsql set search_path = public as $$
begin
  if exists (select 1 from public.staff_users where id = new.employee_id and role = 'ADMIN') then
    raise exception 'Admin users cannot be assigned to schedule entries' using errcode = '23514';
  end if;
  return new;
end $$;

drop trigger if exists schedule_assignments_no_admin on public.schedule_assignments;
create trigger schedule_assignments_no_admin before insert or update of employee_id
  on public.schedule_assignments for each row execute function public.reject_admin_schedule_assignment();

revoke all on function public.reject_admin_schedule_assignment() from public, anon, authenticated;
