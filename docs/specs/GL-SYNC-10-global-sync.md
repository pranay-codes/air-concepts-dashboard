# Spec pack: one global Sync Workflows action

The combined-sync access and step rules below are superseded by the human-approved [DEF-087 follow-up](DEF-087-role-permissions-follow-up.md): Service Requests or Forecasting write access permits the complete sync for an accessible entity.

- Status: approved
- Approved by / date: human, request in conversation, 3 December 2026. The request says to implement after inspecting the code, without stopping at a plan.
- Notion page URL: not used
- Requirement ID: `GL-SYNC-10`, assigned for this task because the request supplied none.

## Goal

Users keep their workflows current with one header action, without knowing which integration holds which data, and without refreshing individual pages.

## What existed before

| Control | Where | What it did | Decision |
|---|---|---|---|
| Sync now | Service jobs, My Work | `POST .../green-line/sync`: Xero quotes, changed vWork jobs, invoice status | Consolidated |
| Refresh jobs | Service jobs, vWork jobs | The same sync, then a page reload | Consolidated |
| Refresh My Work | My Work | The same sync for each entity in view, then a reload | Consolidated |
| Sync now | Forecast | `POST .../forecast/sync`: Xero invoices and bills into the forecast mirror | Consolidated |
| Refresh from vWork | vWork job detail | `POST .../vwork-jobs/{job}/refresh`: one job from vWork and its invoice from Xero | Removed from the page; endpoint kept |
| Refresh overview, Refresh invoices, Refresh details, Refresh connection, Refresh users | Pages and header | Reloaded what the page shows | Removed; pages load on opening and reload after a sync |
| Refresh templates | Create job form | Reloads the vWork template list without losing the form | Retained |
| Retry / Check again buttons on errors | Many | Recover from a failed load or authorisation step | Retained |
| Create forecast, Mark as Invoiced, job creation retry and lookup | Pages | Business actions | Retained |

Scheduled and background work (per-entity automatic sync, the 04:30 forecast sync, vWork webhooks, note retries, emails, invoice rechecks) is not changed.

## Acceptance criteria

- AC-1: The header of every authenticated page has one **Sync Workflows** button for a user who may sync an entity in view.
- AC-2: One request syncs, per entity, Xero quotes, then changed vWork jobs, then invoice status, and, for Director and Financial Admin, Xero invoices and bills for the forecast. The forecast step runs concurrently with the other three.
- AC-3: The request returns before the work finishes. The user can keep navigating; the button shows progress and cannot be submitted twice.
- AC-4: A repeated or concurrent request for a running entity joins that run. A new run within one minute of the previous one is refused with `SYNC_RATE_LIMITED`.
- AC-5: The result is reported as complete, partly completed or failed, per step. One failing step does not stop independent steps. A disabled quote-to-invoice workflow skips its steps and is not a failure.
- AC-6 (security): Director and Financial Admin may sync every step. The designated Service Manager may sync the three workflow steps only. Other users get 403 and no button. Every run is scoped to one authorised entity.
- AC-7: When a run finishes, mounted pages reload their data and keep filters, sorting, pagination and selections. A reload waits while there are unsaved changes, and a failed reload keeps the data already shown.
- AC-8: The header shows the last successful synchronisation time in Pacific/Auckland: the oldest of the latest successful Xero quote, vWork job and forecast syncs that apply to the user and entity.
- AC-9: Sync makes no new kind of external write and does not change manual forecast entries, follow-ups or notes.

## Contract

`GET /api/v1/entities/{entityId}/sync` returns the status; `POST` the same path starts or joins a run and returns 202 with the status.

`WorkflowSyncStatus`: `entityId`, `state` (`IDLE`, `RUNNING`, `SUCCEEDED`, `PARTIAL`, `FAILED`), `canSync`, `steps[]` (`step`: `QUOTES`, `VWORK_JOBS`, `INVOICE_STATUS`, `FORECAST`; `state`: `PENDING`, `SUCCEEDED`, `FAILED`, `SKIPPED`; `code`), and optional `runId`, `startedAt`, `finishedAt`, `lastSuccessfulAt`.

`POST .../green-line/sync` and `POST .../forecast/sync` are deprecated and kept so an already-loaded frontend keeps working during a release. Their `GET` forms are unchanged.

## Decisions

- Run state is held in memory on the single API host. No migration. Durable per-system run tables and their database locks still prevent overlapping provider runs, including scheduled ones.
- Two single-thread lanes (workflow, forecast) serialise entities, so the shared vWork connection and Xero limits are not hit in parallel by one click across entities.
- vWork webhooks, note retries and emails are already automatic and are not part of the button.

## Plan

1. Backend: `sync/WorkflowSyncService`, views, config and controller; expose per-step outcomes from `GreenLineSyncService`. Tests: `WorkflowSyncServiceTest`, `WorkflowSyncEndpointTest`, `GreenLineSyncServiceTest`.
2. Contract: regenerate OpenAPI and frontend types.
3. Frontend: header control and polling hook, reload-on-completion, remove the superseded buttons. Tests for each.
4. Docs, checks, pull request.

## Out of scope

Removing the deprecated endpoints; a durable run history for the combined sync; per-job forced vWork reads; changing provider schedules or limits.
