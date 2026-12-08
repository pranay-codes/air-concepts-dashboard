-- GL-VJ-06 (AC-12, changed 8 December 2026): Mark as Invoiced marks a completed job as Invoiced whatever Xero shows.
-- A job marked this way may have no linked Xero invoice, and its vWork note may name no invoice.
-- Human approval required: this drops and re-adds two CHECK constraints (no data is changed or removed).
set lock_timeout = '5s';

-- Expand: the manual mark is recorded on the job, and only an Invoiced job can carry it.
alter table public.vwork_jobs add column manually_invoiced boolean not null default false;
alter table public.vwork_jobs add constraint vwork_jobs_manual_invoiced_status
  check (not manually_invoiced or invoicing_status = 'INVOICED') not valid;
alter table public.vwork_jobs validate constraint vwork_jobs_manual_invoiced_status;

-- An invoice created from the job still needs its invoice; an Invoiced job needs an invoice or a manual mark.
alter table public.vwork_jobs drop constraint vwork_jobs_invoice_required;
alter table public.vwork_jobs add constraint vwork_jobs_invoice_required
  check (invoicing_status not in ('INVOICE_CREATED','INVOICED') or xero_invoice_id is not null
         or (invoicing_status = 'INVOICED' and manually_invoiced)) not valid;
alter table public.vwork_jobs validate constraint vwork_jobs_invoice_required;

-- The note for a manual mark without an invoice: a new kind, no invoice, and still at most one per job.
alter table public.vwork_job_notes drop constraint vwork_job_notes_kind_check;
alter table public.vwork_job_notes add constraint vwork_job_notes_kind_check
  check (kind in ('DRAFT_CREATED','INVOICED','MARKED_INVOICED')) not valid;
alter table public.vwork_job_notes validate constraint vwork_job_notes_kind_check;
alter table public.vwork_job_notes alter column xero_invoice_id drop not null;
alter table public.vwork_job_notes add constraint vwork_job_notes_invoice_required
  check (xero_invoice_id is not null or kind = 'MARKED_INVOICED') not valid;
alter table public.vwork_job_notes validate constraint vwork_job_notes_invoice_required;
create unique index vwork_job_notes_once_without_invoice on public.vwork_job_notes(job_id, kind) where xero_invoice_id is null;
