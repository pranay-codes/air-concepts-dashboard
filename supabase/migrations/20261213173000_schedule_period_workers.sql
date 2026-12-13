-- Each work period has independent assignments. Keep the deferred requirement
-- that every schedule entry has at least one employee.
set lock_timeout = '5s';
create or replace function public.check_schedule_assignments() returns trigger language plpgsql set search_path = '' as $$
declare target uuid; n integer;
begin
  if tg_table_name = 'schedule_entries' then target := new.id;
  elsif tg_op = 'DELETE' then target := old.entry_id;
  else target := new.entry_id; end if;
  if not exists (select 1 from public.schedule_entries where id=target) then return null; end if;
  select count(*) into n from public.schedule_assignments where entry_id=target;
  if n < 1 then
    raise exception 'Schedule requires valid employee allocation' using errcode='23514';
  end if;
  return null;
end $$;
