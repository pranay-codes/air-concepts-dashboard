# Spec pack: Green Line, sync includes Xero invoice status

- Status: approved
- Approved by / date: human, in conversation, 3 December 2026 (approved the implementation plan)
- Notion page URL: not used (human-reported defect in conversation, 3 December 2026)
- Notion last-edited date: not applicable

## Goal

After a financial admin approves and sends a draft invoice in Xero, the dashboard shows the job as Invoiced and removes the "Review and Send Invoice" action without anyone using "Mark as Invoiced". Manual and automatic sync do the same work, and the existing per-entity automatic sync interval controls how often invoice status is read.

## Cause

The only automatic invoice check was the background recheck (`dashboard.vwork-jobs.recheck-minutes`, default 30). Neither automatic sync nor "Sync now" read the invoices of unchanged vWork jobs, and the page "Refresh" buttons only reloaded stored data. Observed on Test on 3 December 2026: one job moved to Invoiced by the background recheck about 31 minutes after its invoice was created; another was marked by hand 16 minutes after creation.

## Requirement

- **GL-STATUS-09**: every sync of an entity, manual or automatic, reads Xero for that entity's vWork jobs that still await invoicing and applies the result.
- Changed on 4 December 2026 by [GL-XB-03](GL-XERO-BUDGET.md): the same jobs are still checked, but against one changed-invoices read and a local copy, not a Xero call per job.

## Acceptance criteria

- AC-1: Given a job in `INVOICE_CREATED` whose invoice is sent in Xero, when the entity syncs, the job becomes `INVOICED` and has no next action.
- AC-2: Given an invoice that is still a draft or unsent, the job stays `INVOICE_CREATED`.
- AC-3: Manual and scheduled sync run the same steps in the same order: Xero quotes, changed vWork jobs, invoice status. Invoice status is checked even when an earlier step fails.
- AC-4 (negative): A refused sync (workflow disabled, already running, or rate limited) checks nothing.
- AC-5 (security, entity isolation): Only the synced entity's jobs are read and written, using that entity's Xero access.
- AC-6 (negative): A Xero check that cannot be answered never changes a job's status. It records the time of the attempt, so the job cannot stay at the front of the queue, and the manual sync reports `INVOICE_STATUS_PARTIAL`.
- AC-7: Unsent invoices are checked first, then the least recently checked. No new check starts after 15 seconds; the manual sync reports `INVOICE_STATUS_REMAINING`.
- AC-8: "Refresh jobs" (Service jobs and vWork jobs) and "Refresh My Work" run the same sync and then reload. In My Work "All entities", each authorised entity is synced in turn.
- AC-9 (negative): If that sync is refused or fails, the page still reloads. A message explains why, except when the user has no permission to sync.
- AC-10: The settings screen states that the sync interval also checks invoice status and counts towards Xero's daily request limit.

## Confirmed decisions

- Reuse the existing automatic sync interval; no new setting or migration. A change takes effect without a restart: the next run is scheduled one interval after saving. Human, 3 December 2026.
- Sync and the Refresh buttons do the same work as automatic sync. Human, 3 December 2026.
- The fixed background recheck stays as a fallback for entities with automatic sync off.

## Provider usage

Reuses the existing invoice read and reference search. No new Xero capability and no Xero write. Each waiting job costs at least one Xero call per sync; the existing request pacing and daily reserve apply. A job found to be Invoiced queues its existing vWork invoiced note once.

## Out of scope

- Rechecking jobs already Invoiced (a later void or payment is not picked up).
- Removing the now-equivalent "Sync now" / "Refresh" button pair.
