# HotAS vWork test data: cleanup report

Prepared 20 December 2026 (Pacific/Auckland) from `origin/main` and `supabase/migrations`.

**Status (20 December 2026):** the cleanup was run by hand on Live with `sql-editor-cleanup.sql`, and the test records
were reported removed. Never run: `sql-editor-rollback.sql`, the `psql` files (`01`, `03`, `04`) and `cleanup.py` against a
real database. Rehearse those (section 4) before relying on them.

**Since this report:** ENV-VWORK-01 (`docs/specs/ENV-VWORK-01.md`) keeps Test and Live jobs apart in the shared group. The
findings below describe the system before it was released.

## 1. Summary

Not examined: the Live database and the live vWork account. "Production schema" here means the migrations on `main`;
confirm the deployed release matches. A missing table or column stops the script before any change.

From read-only queries on the **Test** project:

| Finding | Value |
| --- | --- |
| Shared vWork group | 9418, "Hot As Heat Pumps", mapped in Test to the entity named "Demo" |
| Jobs Test holds for that group | 96 |
| Created by the Test dashboard | 41 (`test_created_jobs.csv`), 2 to 20 December |
| Not created by Test | 55. No third-party ID. These look like real HotAS jobs. **Keep.** |
| Flagged deleted in Test | 1 |

**Decision (20 December 2026):** Test keeps using group 9418 for now. So new Test jobs will keep reaching Live, and
this cleanup removes what is there at the time, not future test data. While the group is shared:

- Live can link a Test job to a real quote with the same number, and if that job is completed, raise a draft invoice in
  Live Xero.
- Deleting a Test job in vWork does not remove it from Live.
- Re-export `test_created_jobs.csv` from Test just before each cleanup, and pause Test job creation while running it.

### Why deleted jobs stay in the database

- The sync asks vWork only for jobs **updated since** the last run (`VworkSync.runByGroups`). A deleted job is never returned.
- Deletion is noticed only when one job is read by ID and returns 404: a webhook or the manual Refresh (`VworkJobRefresh`).
  vWork discards failed webhook deliveries without retrying.
- Even then the row is only flagged `vwork_deleted`. A linked quote (`work_items.vwork_job_id`) keeps pointing at the job.

## 2. Records proposed for deletion or correction

The Live list cannot be produced without the Live data. Steps 1 and 2 of section 5 produce it as `decisions.csv`.
A job is proposed for **DELETE only if** it is gone from vWork **and** is in the Test-created list **and** the Live
database has no evidence of creating it.

| Situation in Live | Proposal |
| --- | --- |
| Missing in vWork, created by Test | DELETE |
| Missing in vWork, not created by Test (a real job since removed) | MARK_DELETED, history kept |
| Present in vWork | KEEP. If Test created it, delete it in vWork yourself and verify again |
| vWork answered anything other than found or 404 | KEEP |

Delete is refused (HELD) in these cases until you add the word to that row's `allow` column:

| `allow` word | Why it is held |
| --- | --- |
| `PROD_CREATED` | Live created this job, so it may not be test data |
| `INVOICE` | A Live Xero invoice is linked or a draft was attempted. A test job can share a quote number with a real quote. Check in Xero; the script never changes Xero |
| `SERVICE_REQUEST` | Someone attached it to a service request |
| `SCHEDULE` | It has active work periods, which would be deleted |
| `AUTOCREATE` | **Unlinking would make the next sync create a new job in vWork** (accepted quote on a service request). Before allowing it, remove the quote from the service request in the dashboard, or decide you want the new job |

| Table | Action for a deleted job |
| --- | --- |
| `vwork_jobs` and its events, notes, operations, notifications, job sheets | Delete |
| `schedule_entries` for the job and their assignments, tasks, events | Delete |
| `vwork_webhook_events` for the job | Delete |
| `work_items` (the quote mirror) | Keep; unlink and return to To schedule or Quoted |
| `service_requests` | Keep; open ones recalculate when next read. Check any closed as Paid because of a test invoice |
| Xero mirrors, forecasts, users, permissions, settings, group and template mappings, `external_operations`, `provider_api_audit`, `work_item_events` | Not deleted (one event is added per unlinked quote) |

Job IDs are unique in the database, so there are no duplicate job rows. Repeated references are listed by
`01_inventory.sql` for review; they are not removed automatically.

Outside the database and not changed here: vWork customers, assets and notes written by Test, uploaded job-sheet
attachments in Xero, and emails already sent.

## 3. Files

| File | Purpose |
| --- | --- |
| `cleanup.py` | Runs the steps below: `plan`, `apply`, `rollback` |
| `01_inventory.sql` | Read-only diagnostics, writes `inventory.csv` |
| `02_verify_vwork.py` | GET-only check of each job against vWork, writes `verification.csv`, `decisions.csv`, `vwork_only.csv` |
| `03_cleanup.sql` (+ `_core`) | Dry run by default; apply needs `apply=true` and the expected delete count |
| `04_rollback.sql` (+ `_core`) | Restores one run from its archive schema |
| `sql-editor-cleanup.sql` | The same cleanup for the Supabase SQL Editor; preview by default (section 5a) |
| `sql-editor-rollback.sql` | Restores one SQL Editor run from its archive schema |
| `test_created_jobs.csv` | Job IDs the Test dashboard created (export of 20 December; re-export if Test has created more) |

Needs `psql` and `pg_dump` 17, Python 3.11+, the Live connection string (direct or session pooler) and the vWork key.
Enter secrets as environment variables; do not save them in files. The CSVs hold customer names: do not commit them.

## 4. Backup, rehearsal and rollback

1. In Supabase Live, confirm a recent daily backup or point-in-time recovery and record the time.
2. Take your own dump and store it encrypted:
   `pg_dump "$LIVE_DB_URL" --format=custom --schema=public --file=live-before-hotas-cleanup.dump`
3. Restore into a scratch Supabase project (runbook section 1.4). A backup is verified only once restored.
4. **Rehearse on that copy:** inventory, verify, dry run, apply, rollback, apply again. Compare row counts before apply
   and after rollback. Fix any script error here. Delete the scratch project afterwards. Never point a backend at it.

Rollback after Live apply: stop the backend, then `python cleanup.py rollback <run id>`. It restores removed
rows, quote links and deleted flags, and lists quotes that were relinked since. It stops without changes if a released
invoice has since been linked to another job; use point-in-time recovery or the dump then.

## 5. Running it (repeat whenever test data needs removing)

Set `LIVE_DB_URL`, `TEST_DB_URL` and `VWORK_API_KEY` in the environment. Delete the finished test jobs in vWork first:
a job still in vWork is always kept.

1. `python cleanup.py plan`
   Re-reads the Test job list, inventories Live, checks vWork and does a dry run. Output is in `runs/<run id>/`.
2. Review the dry run and `runs/<run id>/decisions.csv`. To release a held row, edit `allow` (section 2).
3. `python cleanup.py apply <run id>`
   Shows the dry run again, then asks for the READY delete count. Anything else cancels. Apply within 24 hours of step 1,
   at a quiet time.
4. `python cleanup.py plan` again: it should show no READY deletes. Refresh HotAS and check vWork shows no new jobs.

Undo one run: `python cleanup.py rollback <run id>`. Each run has its own schema, `remediation_hotas_<run id>`. They hold
customer data, so drop them (with approval) once accepted.

Run it on demand with a person reviewing. Do not schedule `apply`.

## 5a. Running it by hand in the Supabase SQL Editor

Use `sql-editor-cleanup.sql` (preview by default) and `sql-editor-rollback.sql`. Delete from the job list anything you
have not confirmed is gone from vWork; the SQL cannot check. It covers the Test-created list only and does not flag
other jobs as deleted. The rollback file has not been run: try it on a restored copy before you need it.

## 6. Preventing recurrence

In order of value. Items 3 to 6 are code changes and need a spec and their own task.

1. **Deferred by decision:** separate vWork groups or accounts for Test and Live. ENV-VWORK-01 covers the shared group
   in the meantime: Test marks its jobs, Live ignores them, and Test never writes to unmarked jobs. vWork customers and
   assets stay shared.
2. **Now:** in vWork, confirm the Live webhook includes the *Job Deleted* event. The existing processor already handles it.
3. Environment guard: each environment lists its permitted group IDs; mapping or syncing any other group is refused.
4. Daily deletion sweep: read open, linked jobs by ID (bounded, rate-limit aware). Flag `vwork_deleted` only after two
   404s at least a day apart, with a successful control read in the same run. Stop and alert if more than a small
   share of jobs would be flagged. Never hard-delete automatically.
5. When a job is flagged deleted, surface the linked quote and work periods for a person to unlink. Do not unlink
   automatically, because that can trigger automatic job creation.
6. Done by ENV-VWORK-01: each environment ingests only its own jobs.
