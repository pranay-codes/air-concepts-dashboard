# DEF-007, DEF-008, DEF-009: vWork link, job naming and work period status

Source: UAT Defect Register, test case E2E-001.

## DEF-007: open a job in vWork
- A vWork job page shows **Open in vWork** (new tab).
- Address: `https://go.vworkapp.com/html_client/jobs/{vWork job id}`, confirmed by the client on 14 December 2026. vWork does not document it.
- `VWORK_JOB_URL_TEMPLATE` replaces the default; blank shows no link.

## DEF-008: name jobs by third-party ID
- Scheduling (calendar, editor, unscheduled jobs and job search) shows the job's vWork third-party ID.
- A job without one shows its vWork job ID. Search matches either.
- Links and navigation still use the vWork job ID.

## DEF-009: work period status
- A scheduled work period shows **Completed** once the synced vWork job is completed, on Scheduling, the service request and My Work (where it drops out of open appointments).
- A completed work period cannot be edited or cancelled.
- The status is derived when read and not stored: no migration, existing records are correct at once, and a job reopened in vWork shows as scheduled again.
- Cancelled periods stay cancelled. Deleted vWork jobs do not mark periods completed.
- Every non-cancelled period of a completed job shows Completed, including one dated later than the completion.
- The dashboard learns of completion through the existing webhook, scheduled sync or **Sync Workflows**.
