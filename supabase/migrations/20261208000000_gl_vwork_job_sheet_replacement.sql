-- Keep the previously confirmed attachment identity while a replacement is queued.
set lock_timeout = '5s';
alter table public.vwork_job_sheets add column replacement_attachment_id uuid;
