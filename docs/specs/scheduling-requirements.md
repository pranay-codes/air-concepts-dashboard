Air Concepts — Scheduling Requirements

SCHED-CAL amendment — 16 December 2026:
- FR-01's views and defaults are superseded by [SCHED-CAL](SCHED-CAL-calendar-redesign.md).
  - The views are Day, Work week, Week, Month, Agenda and Team (employee columns).
  - The default is Week on desktop and Day on mobile (desktop changed from Work week, human decision 19 December 2026).
  - Day, Work week and Week combine all selected employees, colour-coded.
- All other FR-01 rules are unchanged: entity, employee and activity filters; Busy blocks for filtered-out commitments; conflict checking across all commitments.

Implementation amendment — 13 December 2026: each operational work period has its own employee assignments and may have multiple workers; different periods may have different workers. This supersedes the 10 December single-worker restriction. Quoting appointments retain multiple employees and one responsible employee. The FR-09 supported-representation/data-integrity gate remains applicable: dashboard allocation does not imply successful vWork dispatch.

DEF-003 amendment — a service-request assessment with outcome Quote needed queues automatic Xero draft creation as specified in [DEF-003](DEF-003-auto-draft-quote.md). This supersedes the manual-creation portions of FR-02/FR-03 for that outcome; the existing manual path remains the recovery route.

Contact-link amendment — 10 December 2026: a scheduled item may optionally link an existing Xero contact from the same entity to supply its address and contact details. Selecting a contact populates the available name, phone/email details and physical address. The site address remains editable and distinct from the contact's postal address. Applies to quoting appointments and operational scheduling entries; operational job identity/customer/description and billing remain unchanged. Persist the verified contact reference and copied schedule values locally. Changing entity clears the selection; unlinking retains the editable copied values. Do not write to Xero or vWork, overwrite saved schedule values during background refresh, or require a live provider request to open existing schedules.
Status: Agreed functional scope; technical integration feasibility to be validated
Purpose: Requirements baseline for implementation in the existing Air Concepts dashboard
Scope: Quoting appointments and operational job scheduling across all connected business entities

1. Background and objectives
   Air Concepts needs a single scheduling page that provides visibility of who is doing what, identifies scheduling conflicts across business entities and reduces duplicate scheduling administration. The current workflow uses Google Calendar, email and vWork; quoting visits also need to be tracked through to preparation of a quote.

The business objectives are to:

- Manage quoting appointments and operational job schedules through the dashboard.
- Provide a combined view of employee commitments across all connected entities.
- Schedule one or more employees against a single work period.
- Support multiple work periods for the same operational job without treating them as separate billable jobs.
- Ensure completed quoting appointments result in accountable quote preparation tasks.
- Keep operational scheduling information synchronised with vWork while retaining local database-first reads.
  Discovery sources: 7 December 2026 meeting 1, particularly 20:39–21:41, 32:06–34:08, 38:00–44:16 and 47:07–49:45; meeting 2, 00:30–00:38. Subsequent design decisions in the scheduling discussion supersede earlier suggestions where they differ.

2. Scope and system responsibilities
   Information or activity Dashboard / local database vWork Xero
   Quoting appointment and assignments Owns and stores None None
   Quote preparation task Owns through existing My Work functionality None None
   Commercial quote Stores reference and existing local integration data Existing integration only, if applicable Owns quote
   Operational job Stores existing local job record Owns operational job and execution lifecycle Existing commercial / invoice workflows
   Operational scheduling entries and assignments Stores and manages Synchronises operational scheduling changes, subject to supported representation None
   Combined employee calendar Displays local data No new quoting records None

The dashboard is the scheduling interface. The UI reads the local database; opening the schedule must not depend on a live vWork API request. The existing scheduled synchronisation runs every 30 minutes. Dashboard-originated operational scheduling changes must be sent to vWork immediately, with durable reconciliation and recovery as described in FR-09.

Out of scope: permanent teams, staff leave and unavailable blocks, configurable working hours, skills management, capacity planning, automatic resource allocation, recurring scheduling enhancements, dependency/project scheduling engines, Google Calendar integration, and new email notifications. Existing vWork behaviour and unrelated workflows must remain intact. 3. Functional requirements
FR-01 — Unified scheduling page

- Add one scheduling page for all connected entities. Default to all entities the user is authorised to view; do not create entity-specific scheduling pages.
- Display quoting appointments and operational scheduling entries together against employees.
- Support Day, Week and Month views, with Week as the default. Day view uses an hourly employee timeline; Week view supports workforce planning across days; Month view provides a high-level calendar overview.
- Provide date navigation and filters for business entity, employee and activity type. Use dynamically configured entities, not a hardcoded list. Scheduling status filtering may be provided where applicable.
- Clearly distinguish quoting appointments from operational jobs and show the business entity for each activity. Selecting an entry opens its details, including the associated job or quote where applicable.
- Show an entry on every assigned employee's schedule without duplicating its underlying record. Conflicts should be visually identifiable.
- Filtering must not change conflict checking. Where practical, show filtered-out commitments as neutral busy blocks, respecting existing entity access permissions and not leaking restricted record details.
- Use the business's local time zone (Pacific/Auckland) for display and date boundaries, with daylight-saving-safe storage and conversion using the existing application conventions.
  FR-02 — Quoting appointments
  Quoting appointments exist exclusively in the dashboard database. They must not create vWork jobs or trigger invoicing.
  Field Requirement
  Business entity Required; connected and authorised entity
  Customer name Required
  Customer contact details Required; reuse existing customer data when available
  Site address Required
  Appointment description Required
  Start and end date/time Required; end after start
  Assigned employees At least one
  Responsible employee Exactly one; must be among assigned employees
  Notes Optional
  Status Scheduled, Awaiting Quote, Quoted, Cancelled
  Linked Xero quote Required to finish quote preparation; must belong to the same entity

Users can create, view, edit, reschedule and cancel appointments, subject to permissions. An authorised user can mark a visit as completed. This transitions the appointment to Awaiting Quote, rather than assuming a quote has already been prepared. The responsible employee is accountable for preparing the quote. A quote is created in Xero using the existing business process, then linked from the dashboard using existing local quote data where available.
FR-03 — Quote preparation and My Work

1. When a quoting appointment is marked complete, automatically create one outstanding My Work task assigned to its responsible employee, referencing the appointment and entity.
2. Repeated completion requests or sync processing must not create duplicate tasks.
3. Allow the authorised user to link a valid existing Xero quote belonging to the same entity.
4. Once the quote is linked, mark the appointment Quoted and automatically complete the associated task.
5. Preserve existing quote follow-up workflows; this task tracks quote preparation, not acceptance or invoicing.
   Lifecycle: Scheduled → Awaiting Quote → Quoted. Cancelled is a separate terminal outcome. Appointment completion and task/quote linking are workflow actions, distinct from modifying past scheduling times. The assigned responsible employee must be able to perform the necessary completion and quote-linking actions after a visit, subject to entity access and workflow permissions. Proposed exception handling: cancellation of an appointment with an outstanding preparation task should close/cancel that task with an audit record; do not silently delete history or undo an existing Xero quote. Confirm any unusual reopening/relinking behaviour against existing workflow conventions.
   FR-04 — Operational job scheduling

- Every operational scheduling entry must link to an existing vWork job stored in the local database, using the correct entity/integration context and external job identifier.
- Reuse customer, site, description and job status from the existing job record. Do not require duplicate data entry.
- Allow one vWork job to have multiple independent scheduling entries, including non-consecutive dates and different employee allocations per entry.
- Each entry has its own start and end date/time and one or more assigned employees. All employees in an entry share exactly the same time range.
- Creating, editing or cancelling a scheduling entry must not create/delete/cancel the underlying operational job or cause an independent invoice to be created. Existing job creation and invoice automation are not to be redesigned.
- Operational job completion continues to come from vWork through the existing integration; scheduling is separate from operational job status and billing status.
- Do not offer completed or cancelled jobs as new unscheduled work; retain existing scheduling history.
  Illustrative example:
  vWork job Scheduling entry Employees
  #104 Monday 08:00–16:00 Sairam, Jay
  #104 Tuesday 08:00–16:00 Sairam, Jay
  #104 Friday 09:00–12:00 Sairam, Upul

This is one business job, three scheduled work periods and six employee assignments. It is not three independently billable jobs.
FR-05 — Employee allocation

- Use individual employee records, not permanent teams.
- Allow one or more distinct employees per quoting appointment or operational scheduling entry.
- Employees must have a single scheduling identity across entities. Map employees to their corresponding vWork worker identities where necessary, reusing existing user/worker mappings when available.
- Do not assume that all dashboard users have a vWork worker account. Validate mappings before attempting operational synchronisation and show actionable exceptions if they are missing.
- Different scheduling entries for the same operational job may have different employees.
  FR-06 — Scheduled / Unscheduled jobs
  Use only two derived scheduling statuses for operational jobs:
- Unscheduled: no non-cancelled scheduling entries exist for an active job.
- Scheduled: at least one non-cancelled scheduling entry exists.
  Do not introduce a Partially Scheduled or Fully Scheduled state. Users may add further work periods to a Scheduled job. If the last non-cancelled entry is cancelled, the active job becomes Unscheduled again. Historical non-cancelled work periods count as scheduled history; do not infer a need for another visit merely from the passage of time.

Provide an Unscheduled Jobs panel or accessible queue on the scheduling page. The queue respects applicable entity filters and access permissions. Selecting a job opens the scheduling form; users can also drag a job onto the calendar to prefill the form. Exclude terminal jobs from the actionable queue.
FR-07 — Scheduling interactions and conflict handling
Support both form-based and drag-and-drop scheduling.
Interaction Expected behaviour
Click an empty calendar slot Open a form to create a quoting appointment or schedule an existing vWork job
Select an unscheduled job Open its scheduling form
Drag an unscheduled job onto a slot Prefill date/time and employee where applicable, then allow confirmation
Drag an existing entry to a different time/date Move the whole scheduling entry, including every assigned employee
Resize an entry where the view supports it Change the shared duration
Select an entry View or edit its details subject to permission
Add another entry to a job Create a new work period linked to the same vWork job
Cancel an entry Remove that commitment from active scheduling; retain audit/history and underlying job

Use an explicit editing form to change assigned employees rather than implicitly changing them by dragging between employee rows. Provide form-based equivalents to drag-and-drop. Preserve the prior calendar state if a change is rejected or cancelled.

Check every assigned employee for overlapping non-cancelled commitments across all entities and both activity types whenever creating, moving, resizing or changing employee allocations. Exclude the entry being edited. Intervals that meet exactly at their boundaries do not overlap.

Conflicts are warnings, not hard blocks. Display the employee, conflicting activity (subject to access permissions) and overlapping time, and require explicit acknowledgement before saving. Users authorised for the underlying schedule action may proceed; acknowledgement must not bypass permissions. Highlight conflicts in the calendar. Revalidate on the backend at save time, including concurrent changes; if new conflicts appear, require acknowledgement of the updated conflict set. A free slot means only that no recorded commitment overlaps; there is no leave or working-hours model in this release.
FR-08 — Permissions and auditability
Use existing Director, Financial Admin and Standard User roles; enforce all rules on the backend as well as in the UI. Existing entity access restrictions continue to apply.
Action Director / Financial Admin Standard User
View schedules within existing access permissions Yes Yes
Create future schedules for one or more employees Yes Yes
Edit/reschedule/cancel own sole-assignee future entry Yes Yes
Edit/reschedule/cancel another employee's entry Yes No
Edit/reschedule/cancel a shared entry Yes No, even if assigned or original creator
Create/edit/reschedule/cancel past schedules Yes No

A standard user must not be able to circumvent these rules by changing the assigned employees, moving an entry into the past, dragging an event or calling the API directly. Creating a future entry for other employees is allowed; subsequent modification is governed by the assignment-based rule. As a conservative interpretation, a standard user editing a sole-assignee entry may not convert it into an entry affecting other employees; authorised roles handle such changes. Treat a schedule whose start is before the current time as past for schedule-edit permissions, including already-started entries. This is a proposed precise boundary to validate with the existing application conventions.

Appointment completion and quote linking are workflow actions, not historical time/assignment edits. Allow the responsible employee and authorised management roles to complete/link the quote as required by FR-03, including after the scheduled appointment has ended; this does not grant permission to alter the past schedule. Preserve any existing more restrictive entity access rules.

Maintain an audit trail of schedule creation, time/assignment changes, cancellations, acknowledged conflicts and sync outcomes using the existing audit mechanisms where possible. Record actor, timestamp, source, and relevant previous/new values. Do not expose restricted data through cross-entity conflict messages.
FR-09 — vWork synchronisation
Local-first reads and immediate writes. The schedule always loads from the local database. Save authorised operational scheduling changes locally and promptly initiate a durable outbound sync to vWork; do not wait for the 30-minute interval. Confirm external outcomes before marking synced. Retain pending local changes across restarts and API outages.

Periodic reconciliation. Extend/reuse the existing 30-minute synchronisation process to retrieve operational job and scheduling changes from vWork, reconcile outbound changes, retry recoverable failures and detect conflicting updates. Preserve existing webhook and manual sync mechanisms if present; do not add redundant polling or competing sync services. Changes made directly in vWork must appear in the local schedule after successful reconciliation. Quoting appointments never participate in vWork sync.

Status: expose Synced, Pending, Failed or Conflict for each operational entry (or its appropriate sync mapping). Failed and conflicting states must be actionable. Record last successful sync, relevant error details and external references without exposing credentials. Pending/failed entries remain visible locally and must not be represented as confirmed in vWork.

Reliability: ensure idempotency, durable change tracking, safe retries/backoff, external outcome verification for timeouts/uncertain writes, entity routing and protection from stale data overwriting unsynced local changes. Use supported external versions/timestamps or a documented reconciliation mechanism. If both systems changed the same scheduling data since the last known sync, flag a conflict rather than silently selecting a winner. Do not replay a cancellation as deletion of the job. Preserve dashboard-only data during imports.

Critical feasibility gate: before implementing outbound operational scheduling, verify the currently supported vWork API and the relevant account configuration for:

- Multiple employees assigned to the same job/work period.
- Multiple non-contiguous scheduling entries linked to one underlying job.
- Creating/updating/removing scheduling assignments without cancelling the business job.
- Stable identifiers and retrieval of assignment/visit changes from vWork, including external deletions/cancellations.
- How master/child jobs, visits or other supported representations interact with existing completion and invoice automation.
  Do not assume a vWork job supports multiple visits or workers through its API simply because the dashboard model does. If a supported external representation requires linked records, prove how they map to one business job and how duplicate/premature invoicing is prevented. Never create independent billable jobs as an undocumented workaround, silently discard extra entries, or repeatedly overwrite one remote schedule with several local entries. If the API/account cannot satisfy the agreed behaviour, report the exact limitation and viable alternatives for approval before implementing that unsupported part. The local scheduling model should remain capable of representing the agreed requirements.
  FR-10 — Notifications
  The initial release uses dashboard visibility only. Do not introduce scheduling emails, SMS or new push notifications. Existing vWork notifications remain unaffected. Structure scheduling lifecycle events or existing application hooks so email notifications can be added in future for creation, rescheduling, cancellation and assignment changes, without implementing email delivery now.

4. Non-functional and implementation requirements

- Follow existing application architecture, authentication, authorisation, integration patterns, database migrations, UI components and code conventions. Reuse the existing My Work, entities, user identities, vWork jobs and Xero quote integrations.
- Use durable transactional persistence for schedule entries and employee associations; ensure consistency between appointment completion and task creation, and between quote linking and task completion.
- Maintain referential integrity and indexes for calendar-range queries, employee overlap checks, job/quote lookups and sync processing. Use a safe migration/backfill strategy that preserves existing records and avoids duplicate imports or external writes on deployment.
- Keep calendar queries bounded by the requested date range; avoid per-event API calls or N+1 fetch patterns. Render all assigned employees correctly and maintain responsive, accessible forms and keyboard alternatives to drag-and-drop.
- Validate dates, employee IDs, entity associations, required fields and permissions on the server. Treat external data and errors safely. Use existing logging and monitoring; never log tokens or unnecessarily expose customer information.
- Preserve existing operational job completion, quote conversion, invoice reconciliation, native integration and other dashboard workflows. Ensure schedule changes cannot inadvertently trigger billing.
  The specific schema, APIs, components, sync mechanism and library choices are implementation decisions to be derived from repository inspection. They are not prescribed by this requirements document.

5. Acceptance criteria
   ID Scenario Expected result
   AC-01 Open scheduling page Week view shows both activity types across authorised connected entities using local data; Day and Month views are available.
   AC-02 Filter to one entity/employee/type Display changes; conflicts are still checked across all entities and types, with restricted details protected.
   AC-03 Create quoting appointment with two employees and one responsible employee One local appointment is displayed for both employees; no vWork write occurs.
   AC-04 Complete quoting appointment twice Appointment becomes Awaiting Quote; exactly one outstanding My Work task is assigned to the responsible employee.
   AC-05 Link same-entity Xero quote Appointment becomes Quoted and the task completes; a wrong-entity quote is rejected.
   AC-06 Schedule an existing vWork job for two workers on three separate dates Three local entries share the original job; each displays under its assigned workers and preserves separate time ranges. Supported external representation is verified.
   AC-07 Create an operational entry without an existing valid vWork job Request is rejected.
   AC-08 Add first non-cancelled entry to an active job Derived status changes from Unscheduled to Scheduled; additional entries do not introduce extra status values.
   AC-09 Cancel last entry Active job becomes Unscheduled; underlying vWork job and billing records remain intact.
   AC-10 Schedule a worker over a different entity's commitment Warning identifies the overlap; authorised user can explicitly acknowledge and save. Adjacent time intervals do not conflict.
   AC-11 Drag a shared entry two hours later All assigned employees move together after permission and conflict checks; a denied/aborted drag restores original state.
   AC-12 Standard user creates future entry for multiple employees Allowed, subject to normal entity and conflict rules.
   AC-13 Standard user edits own sole-assignee future entry Allowed; editing a shared/other employee entry or a past schedule is denied by both UI and backend.
   AC-14 Director/Financial Admin edits a shared or past entry Allowed, within entity access; audit record is created.
   AC-15 Responsible employee completes a visit after it ends and links quote Workflow progresses without granting permission to alter historical schedule time/assignments.
   AC-16 Dashboard operational schedule changes Local data persists and outbound sync starts immediately; external confirmation updates sync status.
   AC-17 vWork unavailable or write outcome unknown Local schedule stays visible with pending/failed status; safe retry/reconciliation does not duplicate external work.
   AC-18 vWork schedule changes externally Existing 30-minute process updates local state after successful reconciliation.
   AC-19 Same assignment changed in both systems Conflict is surfaced; neither change is silently overwritten.
   AC-20 Operational multi-worker/multi-visit job completes Existing billing workflow is preserved; no independent invoice is produced per scheduling entry or additional worker record.
   AC-21 Create/reschedule/cancel appointment or job No new scheduling emails are sent; existing vWork notifications remain unchanged.
   AC-22 View schedule spanning NZ daylight-saving boundary Time display and overlap calculation are correct and consistent.
   AC-23 Deploy migration/import previously scheduled jobs Existing data is retained; rerunning import is idempotent and does not create duplicate external records or invoice side effects.

6. Implementation gates and remaining details
   The business scope is agreed. The following technical/edge-case decisions require evidence from the codebase and integration, not another general scheduling redesign:
7. Verify vWork scheduling and worker-assignment API capabilities and account features (FR-09). This is the principal blocker to full operational outbound sync.
8. Confirm current employee/worker mappings, role enforcement, entity access and existing sync infrastructure.
9. Confirm how pre-existing vWork schedules map to local scheduling entries and how to perform safe initial reconciliation without creating duplicates.
10. Validate the proposed started/past boundary, task cancellation/reopening rules, and handling of quote-link corrections against existing workflow patterns. Escalate only if they change the agreed business behaviour.
11. Confirm whether a suitable calendar/scheduler component is already in the project and whether any proposed dependency has acceptable licensing and maintenance implications.
    No live vWork account, API write operation or codebase was inspected during requirements discovery. The document deliberately does not assert that the external system supports the required multi-entry/multi-worker model. The UI examples discussed earlier are conceptual, not pixel-perfect implementation specifications.
