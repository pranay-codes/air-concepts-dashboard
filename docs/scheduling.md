# Scheduling

The Scheduling destination is one employee calendar across connected entities. It reads the dashboard database, defaults to Week, and also offers Day (an hourly workforce timeline) and Month. Filters do not narrow backend conflict checks. Hidden commitments appear as neutral busy blocks. All times and day boundaries use Pacific/Auckland; storage and transport use instants. Autumn's repeated hour requires an explicit offset and spring's missing times are rejected.

## Calendar workspace

Week uses employee rows with today/weekend highlights; Day uses employee columns on a vertical hourly timeline, with each shared entry shown once per assignee and overlapping cards in separate lanes. Month provides an overview with up to three cards per date and a View all route into that day. Date headings in Week also open Day. Day's empty slots support Up/Down, Home/End and Enter; repeated DST hours have distinct offset labels. An empty slot means no recorded commitment, never confirmed employee availability.

The collapsible Unscheduled jobs panel sits beside the desktop calendar and stacks below it on small screens. Search and pagination use the existing bounded local API. Entity labels identify aggregate job results; the panel's entity control explicitly filters both the calendar and jobs. Open additional filters from the toolbar. Calendar and queue refresh together after local mutations, manual refresh and workflow sync events.

Select an empty slot, a job or an activity card to open the contextual editor over the calendar. Slot context fills date/time, employee and selected entity. Dragging an existing entry preserves its assignees and duration; Week/Month moves preserve its time of day. Dropping onto occupied cards still opens the form and existing conflict acknowledgement. Day supports duration dragging, with the time fields as its keyboard/touch alternative. Dragging opens a review form and never writes immediately. Escape/Close protects unsaved changes; saving blocks closure, failures focus the error/conflicts, and a successful mutation returns focus to New schedule. Enter in a search field never submits the schedule. Quote preparation actions and operational sync status remain separate from time editing.

## Schedule editor

The editor is a right-hand drawer (full screen on small screens) with one scrolling body and the actions fixed below it, in three sections: Activity, Schedule and Details. Fields are required unless marked optional, and validation messages appear beside the field. Jobs, Xero contacts and quotes are autocompletes. Operational entries keep contact, site and notes collapsed until needed.

Each work period has a date, start and end; moving the start keeps the duration, with shortcuts from 30 minutes to 8 hours and an end date for periods spanning days. A new operational schedule can hold several periods. They are saved one at a time, each as an independent entry with its own client UUID. If one has a conflict or fails, earlier periods stay saved and locked, and only the remainder is resubmitted. "Add another work period" on an existing operational entry starts a new one on the next day with the same job, worker, times and visit details.

The worker list shows recorded overlaps for the proposed times, read from the calendar endpoint. This is a preview and never confirms availability: the server check and explicit acknowledgement at save remain authoritative.

## Job types (FR-01, FR-02)

| Type | Booked from | vWork job created | Draft invoice created |
| --- | --- | --- | --- |
| Quoting appointment | Service request or Xero contact | Never | When completed as Resolved on site and chargeable |
| Breakdown, Maintenance | Service request, no quote | When the booking is saved | When the job is completed in vWork |
| Supply and installation | Its vWork job, after the quote is accepted | When the customer accepts the quote | When the job is completed in vWork |

- Older job entries have no recorded type and show "Operational job".
- A breakdown or maintenance booking takes its customer, site and issue from the service request. The request needs a physical site address, a phone number and a current Xero contact; saving stops and names what is missing.
- A booking can have several days. They share one row in `schedule_job_operations`, one vWork job and one invoice. Once the job is completed in vWork, further work is a new booking with its own job and invoice.
- The booking always saves first. If its vWork job cannot be created, the entry says why and offers **Create vWork job**. Each attempt looks the job up in vWork by its reference before creating it, so a retry does not create a second job.
- A Director chooses the vWork template for each type and entity in Settings. Without one, no job is created; the entity's default template is never used instead.
- The job type is fixed once the vWork job exists. Address changes and cancellations must also be made in vWork.
- The draft invoice has one line: the issue, the site and the completion date. It has no price, account or tax, and is never approved or sent. Scheduling notes go to vWork only.
- Both kinds of automatic invoice follow the entity's automatic draft invoice setting and make one attempt. A vWork job without an invoice stays Ready to Invoice for the manual button. A visit's failed invoice is shown on its service request.

## Workflow and permissions

Quoting appointments have one or more employees and one responsible employee. Complete visit moves Scheduled → Awaiting Quote and atomically creates one quote-preparation task in My Work. Linking a local quote belonging to the same entity/current Xero tenant moves Awaiting Quote → Quoted and completes the task. Existing acceptance/follow-up and invoicing queues remain separate. Repeated completion/link requests are idempotent. Management can cancel an appointment awaiting a quote, closing its task and retaining the audit history. Quoted/cancelled records cannot be reopened or relinked through this release; quote correction needs review.

A quoting appointment on a [service request](service-requests.md) also needs an outcome when it is completed: Quote needed, Resolved on site, No quote needed, Further visit needed or Customer declined. Findings are required for Quote needed and Resolved on site, and the visit can be marked chargeable. Only Quote needed moves it to Awaiting Quote and creates the preparation task; the other outcomes move it to Completed, which can no longer be edited or cancelled. Appointments without a request complete as before.

A chargeable visit resolved on site stays on its original request once invoicing is queued. Staff with permission can move the visit only after a confirmed failure with no invoice. A timeout or inconclusive lookup keeps the link locked. Check Xero before creating any invoice manually. The request remains available for follow-up visits and quotes.

Operational periods reference the existing `vwork_jobs` row. Per the 10 December scope amendment, there is exactly one worker per operational job, the same worker across every non-cancelled period, including historic periods. Several independent local periods may reference the same job. Except for the breakdown and maintenance bookings described above, scheduling never creates an operational job. It never deletes, cancels or completes one. Scheduled means at least one non-cancelled period exists; otherwise an active job is Unscheduled. Completed, cancelled and deleted jobs cannot be offered for new work. Their scheduling history remains available.

All existing active roles can view schedules and create future schedules for other employees. Standard Users can edit/cancel only their own sole-assignee entry, whose start has not passed; they cannot change it to affect other employees or move it into the past. Shared entries and historical scheduling edits require Director/Financial Admin. Existing inactive employees can be retained on historical management edits; they cannot be newly assigned or moved into a future commitment. The responsible employee can complete a visit and link a quote after it ends, independently of time-edit permissions. **FR-08 amendment, 11 December 2026:** the entity's designated Service Manager may create, edit, reschedule, cancel, complete and link quotes on any entry in that entity that has not started, including other employees' and shared entries, and it must still not have started after the change. Started entries keep the rules above, and the designation grants nothing in other entities.

EntityService remains the authority: the current application permits all three roles to view all unarchived entities; this feature does not create a separate entity access model. Connected entities are determined from server-side Xero mappings and must remain valid when the transaction acquires its context locks.

## Persistence and concurrency

Scheduled items can optionally link a Xero contact from their own entity's current organisation. The contact picker searches after 300 ms and shows up to 20 matches; narrow the search if needed. Selecting a contact explicitly reads its current details and fills the editable contact details and STREET address. POBOX is shown separately and is never substituted for the visit address. A quoting appointment also receives the customer name; an operational item's job/customer identity stays linked to the existing job. Confirm the actual site address before saving. Removing the link retains the copied values. Saved items and calendar reads use local snapshots, so later contact changes never silently replace a saved visit address.

Migration `20261210020000_scheduling_xero_contacts.sql` adds a verified contact cache keyed by entity, tenant and contact, plus optional composite references from entries. Resolve rechecks active role, authorised entity, contact-read scope and tenant/grant after the provider read, then locks the current entity/connection before caching. Saving checks the verified reference against the current tenant inside the scheduling transaction. A remap or invalid reference requires selecting again or removing the link. Browser clients cannot supply tenant IDs or read the cache directly. Existing entries have no link and need no backfill.

Migration `20261210010000_scheduling.sql` adds `schedule_entries`, `schedule_assignments`, `schedule_preparation_tasks` and append-only `schedule_events`. Composite entity/job and entity/quote foreign keys prevent cross-entity links. Global `staff_users.id` is the employee identity across entities. Deferred constraints require assignments, enforce the responsible employee's membership, and require one operational worker across all periods. Tables use RLS, explicit service-role grants and restricted browser access. Events record actor/time/source, previous and new state and acknowledged conflict fingerprints, and provide durable hooks for future email consumers. There is no scheduling email dispatcher.

Mutations use one transaction advisory lock (`150017`) to serialise cross-entity overlap checks and writes. This intentionally simple consistency boundary trades peak write throughput for correctness on the existing single-host architecture. Optimistic versions reject stale edits. Client-generated UUIDs and persisted normalised request hashes make uncertain create retries safe. Completion and quote linking update entries, tasks and events within one transaction.

Overlap intervals are half-open: adjacent boundaries do not conflict. A save that discovers overlaps returns `saved=false`, a warning list and a SHA-256 fingerprint of the current conflict set. A user must explicitly acknowledge that exact set. The save rechecks inside the lock; any changed conflict version/time/assignment produces a new warning. Conflicts include all recorded commitments, including disconnected/archived-entity commitments; inaccessible activity details are masked as Busy with opaque identifiers. Calendar reads span at most 42 days and return at most 2,000 entries with an explicit truncation warning. Job and quote search returns 50 records per page with all matching pages reachable. Calendar reads do not call providers.

## API

All endpoints are authenticated, enforce service-side permissions and return `Cache-Control: no-store`. Generated contracts are in `docs/api/openapi.json` and `frontend/src/api/generated/schema.d.ts`.

| Endpoint | Behaviour |
| --- | --- |
| `GET /api/v1/scheduling?from=YYYY-MM-DD&to=YYYY-MM-DD` | Calendar, employees, truncation; exclusive end date |
| `GET /api/v1/scheduling/{id}` | Entry details |
| `PUT /api/v1/scheduling/{id}` | Create (`version=-1`) or edit; exact conflict acknowledgement |
| `GET /api/v1/scheduling/choices?type=JOBS|UNSCHEDULED|QUOTES&entityId=...&search=...&page=1` | Local search; quotes require an entity, job queues can span all connected entities |
| `POST /api/v1/scheduling/{id}/complete` | Atomic visit completion/task creation; a visit on a service request also takes `outcome`, `findings` and `chargeable`, and with `QUOTE_NEEDED` the selected `vworkTemplateRef` for the automatic vWork job (DEF-005). The API validates a supplied template against vWork. |
| `GET /api/v1/scheduling/vwork-templates?entityId=...` | All available vWork templates, with the entity default marked when configured (DEF-005). Provider failures are reported rather than treated as an empty list. |
| `POST /api/v1/scheduling/{id}/vwork-job` | Create the vWork job of a saved breakdown or maintenance booking that has none |
| `GET`, `PUT /api/v1/entities/{entityId}/vwork-job-type-templates` | The breakdown and maintenance templates; only a Director can change them |
| `POST /api/v1/scheduling/{id}/quote` | Same-entity quote link/task completion |
| `POST /api/v1/scheduling/{id}/cancel` | Commitment cancellation; no job/billing mutation |
| `GET /api/v1/scheduling/preparation-tasks` | Current employee's outstanding My Work tasks |
| `GET /api/v1/scheduling/assigned` | Open appointments and work periods the current employee is assigned to or responsible for (My Work "Scheduled for you"); they leave the list when completed or cancelled |
| `GET /api/v1/scheduling/contacts?entityId=...&search=...` | Explicit read-only Xero contact search; requires `accounting.contacts.read` |
| `POST /api/v1/scheduling/contacts/resolve` | Read selected contact by `{entityId,contactId}` and cache a verified local snapshot; no provider mutation |

## Integration limitation and recovery

**Operational outbound synchronisation and scheduling imports are blocked by provider feasibility, not implemented.** See [the provider spike](spikes/scheduling-vwork.md). The official API exposes one current worker/planned start/duration; no supported independent visits collection was established. Multi-worker linked-job creation is expressly unsupported. Broadcast allocation is not simultaneous allocation. The single-worker amendment removes the multi-worker requirement, but not the multiple-period representation problem.

**DEF-006 (13 December 2026): first work period planned start.**
- After an operational work period is saved or cancelled, the API sends the planned start and duration of the job's earliest active period to the vWork job. It uses the documented job update and sends no worker ([spike note](spikes/scheduling-vwork-planned-start.md)).
- A new period is `PENDING` until the push finishes. The first period then shows `SYNCED`, or `FAILED` with `VWORK_SCHEDULE_REJECTED`, `VWORK_UNAVAILABLE`, `VWORK_JOB_CLOSED` or `VWORK_JOB_OWNERSHIP_CHANGED`. Later periods show `FAILED` / `VWORK_LATER_PERIOD_NOT_SENT`.
- The result is recorded without changing the entry's version. A failure never undoes the dashboard save; saving the period again retries.
- Assign the worker, and add any later periods, in vWork by hand.
- Entries saved before this change keep `VWORK_SCHEDULING_UNSUPPORTED` until they are saved again. Existing per-entity vWork polling, manual refresh, webhook processing, invoice automation and note retries remain intact. No competing scheduling poller or new environment flags were added. FR-09 immediate outbound updates, 30-minute schedule reconciliation, external conflict resolution and provider deletion/import handling require a verified adapter/account contract before they can be enabled safely.

The current local job mirror has worker names/start but no stable worker IDs, visit IDs, duration or site/contact fields. Never infer global worker identity from a display name. Existing customer names/descriptions are reused from job/quote mirrors. Site/contact fields can be entered manually or copied from an explicitly linked Xero contact, independently of the job mirror; missing optional operational details remain unrecorded. Accurate legacy import requires verified stable worker/visit mapping and a review of child-job billing/completion semantics. Deployment performs no historical import, provider write or invoice action. The local model retains all existing job records without claiming they have been imported into the calendar.

To unblock, obtain provider-supported assignment/visit CRUD/read/deletion/version semantics and synthetic-account evidence; then implement durable outbound operations, outcome reconciliation before retries, bounded backoff with jitter/Retry-After and 30-minute reconciliation through the existing sync infrastructure. Prove a single commercial job/invoice across periods before using child records. Dashboard-owned scheduling with manual dispatch or an approved project representation are alternatives requiring an explicit scope decision; neither has been silently adopted as successful vWork sync.

## Deployment and rollback

Apply both additive scheduling migrations in timestamp order through the existing CI path before deploying the API/UI. Contact lookup reuses existing Xero OAuth configuration and requires granted `accounting.contacts.read`; missing consent shows an actionable failure and manual fields remain available. No new dependencies, secrets, worker services or notification configuration are needed. No hosted database or production account was accessed during implementation. Test acceptance and provider account verification remain separate gates.

Application rollback can restore the previous API/frontend while leaving the additive tables intact; never delete scheduling/task/audit history to roll back. Use a later compensating migration for schema changes. The migration has no DROP, TRUNCATE, DELETE or unscoped UPDATE. The assignment replacement delete in application code is scoped to one entry within its transaction.
