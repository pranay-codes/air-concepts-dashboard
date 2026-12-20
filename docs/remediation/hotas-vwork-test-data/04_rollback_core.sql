-- Parent-first inserts. Safe to repeat: existing rows are skipped.
do $$
declare t text;
begin
  foreach t in array array['vwork_jobs','schedule_entries','schedule_assignments','schedule_preparation_tasks','schedule_events',
    'schedule_draft_quote_operations','service_request_quote_preparations','vwork_job_events','vwork_job_operations',
    'vwork_job_sheets','vwork_job_notes','vwork_job_notifications','vwork_webhook_events'] loop
    execute format('insert into public.%I select * from remediation_hotas_vwork.%I on conflict do nothing', t, t);
  end loop;
end $$;

update public.work_items w set
  stage = a.stage, vwork_job_id = a.vwork_job_id, vwork_job_number = a.vwork_job_number, vwork_status = a.vwork_status,
  technician_name = a.technician_name, scheduled_start = a.scheduled_start, completed_at = a.completed_at,
  technician_notes = a.technician_notes, vwork_search_state = a.vwork_search_state, vwork_job_issue = a.vwork_job_issue,
  attention_codes = a.attention_codes, stage_entered_at = a.stage_entered_at, late_after = a.late_after,
  updated_at = now(), version = w.version + 1
from remediation_hotas_vwork.work_items a
where w.id = a.id and w.vwork_job_id is null;

update public.vwork_jobs j set vwork_deleted = false, updated_at = now(), version = j.version + 1
from remediation_hotas_vwork.marked_jobs m where j.id = m.id and j.vwork_deleted;
