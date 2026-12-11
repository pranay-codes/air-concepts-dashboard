# Service Request Workflow: Requirements and Gap Analysis

- Status: **draft for human review**. Analysis only; nothing has been implemented, planned in detail or approved as a spec pack.
- Date: 11 December 2026 (Pacific/Auckland)
- Branch context: `feat/FR-SCHED-form-redesign`
- Source of the target workflow: the 12-step brief supplied by the human on 11 December 2026.
- Notion was not read (AGENTS.md §2). Requirement IDs below (`SR-…`) are provisional and need a human-approved spec pack (`spec-slice`) before planning starts.

## How to read this document

Every statement carries one of these tags where it is not self-evident.

| Tag | Meaning |
|---|---|
| **[C]** Confirmed | Stated in the 12-step brief, or already recorded as a human decision in `AGENTS.md` or an approved spec in `docs/specs/`. |
| **[R]** Recommendation | My proposal. Reviewable and replaceable. |
| **[A]** Assumption | Not confirmed by any source I read. Becomes a question in section 11 if it changes the design. |
| **[V]** Verified in code | Read directly in the repository on this date. |
| **[U]** Unverified | Depends on provider or account behaviour that nobody has tested. |

**Evidence base.** I read the scheduling migrations, `work_items`, `vwork_jobs`, staff and contact-cache migrations, `StageMachine`, `WorkItemPolicy`, `MyWorkService`, `OverviewMetrics`, `SchedulePolicy`, the Xero quote and contact clients, `JobNotificationService`, the workspace route table, the scheduling and Green Line specs, and the vWork and Xero spikes. I did not read the scheduling service internals, the React components line by line, the OpenAPI snapshot or the UI/UX specification. UI recommendations therefore still need a pass against `docs/ui-ux-design-specification.md` before any frontend work (AGENTS.md §14).

---

## 0. Executive summary

1. **Most of the back half of this workflow (steps 6–8 and 10–11) already exists** [V]: Xero quote mirror and follow-up, quote acceptance, vWork job creation, completed-job invoicing, draft invoice creation, My Work, a Director overview, and a unified calendar with quoting appointments that already spawn a "prepare quote" task.
2. **The front half does not exist.** Nothing records the customer enquiry, the reported fault, or who owns the request before a quote exists. Customer, site and contact details are free text copied onto each `schedule_entries` row [V]. `work_items` cannot exist before a Xero quote (`xero_quote_id uuid not null`) [V].
3. **Nothing joins the records.** A quote, an appointment, a vWork job and an invoice are linked pairwise (appointment→quote, quote→job, job→invoice) but there is no shared parent, so "show me everything about this customer's fault" cannot be answered and no single status or next action exists.
4. **Recommendation: add one record, `service_request`**, as a thin parent that *links to* existing records rather than copying them. Add three nullable foreign keys and an append-only event table. Do not move or duplicate data. Existing flows keep working with no backfill.
5. **Status and next action should be derived** from the linked records by one pure function (the same pattern as `StageMachine`), then persisted for indexed lists. Users should not drive the lifecycle by hand except to close or reopen.
6. **Three things block or bend the target workflow and need a human decision before building:**
   - **Step 9 (schedule the operational job in vWork).** Outbound vWork scheduling is blocked by provider feasibility; operational entries currently end as `FAILED / VWORK_SCHEDULING_UNSUPPORTED` [V]. The dashboard can still hold the local schedule and the request can still show it, but "synced to vWork" cannot be promised.
   - **Service Manager permissions (steps 3–4).** The Service Manager is a per-entity designation, not a role [V]. If that person is a Standard User, the current scheduling rules forbid editing shared or other people's entries [V]. They could not reschedule the visits they are meant to run.
   - **Completing a visit always forces a quote task.** A fault fixed on the first visit, a chargeable diagnostic or a second visit cannot be expressed today [V].
7. **Provider write capabilities are still gated.** Quote acceptance and vWork job creation are off by default (`XERO_QUOTE_WORKFLOW_ENABLED=false`, `VWORK_JOB_CREATION_ENABLED=false`) pending Test verification [V]. Steps 7–8 are only as live as those flags.

---

## 1. Current application capabilities

### 1.1 What exists, where it lives, and its limits

| Capability | Exists? | Where [V] | Limits relevant to this workflow |
|---|---|---|---|
| **Multiple entities** | Yes | `entities` table, `EntityService`, `EntityController`; per-entity Xero org in `xero_entity_connections`; one shared vWork account across entities | Entities are dynamic (not hard-coded). A request must belong to exactly one entity because that entity selects the Xero org. |
| **Customer / contact management** | Partial | Xero contact search/resolve and cache: `schedule_xero_contacts`, `ScheduleContactService`, `/api/v1/scheduling/contacts`; vWork customer resolution by name at job creation | **No customer table.** Customer is a Xero contact reference plus copied text on each schedule entry. Read-only against Xero. Three identities exist (Xero contact, vWork customer, free text). |
| **Appointment creation** | Yes | `schedule_entries` (`kind='QUOTING'`), `ScheduleService`, `/api/v1/scheduling` | Free-text customer, contact, site, description. No link to an enquiry. |
| **Employee assignment** | Yes | `schedule_assignments`, one `responsible_id` for quoting; exactly one worker per operational job | Employees are `staff_users`; no technician role. vWork worker mapping not verified. |
| **Conflict checks, calendar, drag/drop** | Yes | `docs/scheduling.md`, `SchedulePolicy`, advisory lock `150017` | Local-first. Reusable as is. |
| **Assessment findings** | No | `schedule_entries.notes` (≤4,000 chars) only | No structured outcome, no findings field, no attachments. |
| **Quote preparation task** | Yes | `schedule_preparation_tasks`; `POST /scheduling/{id}/complete`; `GET /scheduling/preparation-tasks` | One task per appointment, created on completion. Always assumes a quote is needed. |
| **Quotes** | Mirror only | `work_items` (Xero quote mirror, `green_line_entity_settings.enabled`), incremental Xero sync | Quotes are created and sent **in Xero by hand**. The dashboard cannot create a quote. `XeroQuoteWriteClient` can only set ACCEPTED and is not live until verified. |
| **Quote follow-up** | Yes | `work_items.follow_up_date`, `owner_id`, `notes`; My Work "Follow Up Quote"; `late_threshold_working_days` | Single notes field, no contact log. No `EXPIRED` handling (Xero has no expired status; only `quote_expiry_date` is mirrored). |
| **Quote acceptance** | Yes, gated | `POST …/work-items/{id}/mark-accepted`; also inferred from Xero `ACCEPTED` | Hand-off sets owner to the entity Service Manager. |
| **vWork job creation** | Yes, gated | `POST …/work-items/{id}/vwork-job`, `WorkItemPolicy.CREATE_JOB` (Director or Service Manager), template selection, `third_party_id` = quote number | One quote ⇒ at most one job (GL-VJ-01). Needs an accepted quote. |
| **vWork job tracking** | Yes | `vwork_jobs`, webhooks, reconciliation, job sheets | Status mirrored from vWork. |
| **Operational scheduling** | Local only | `schedule_entries` (`kind='OPERATIONAL'`, `job_id`) | vWork outbound sync blocked (`docs/spikes/scheduling-vwork.md`). Derived Scheduled/Unscheduled exists. |
| **Invoicing** | Yes | `vwork_jobs.invoicing_status`, auto draft invoice (GL-VJ-12), manual link, Mark as Invoiced, vWork note write-back | Dashboard creates a **draft**; sending stays in Xero. Invoices attach to jobs, not to appointments or requests. |
| **Task management / My Work** | Yes, computed | `MyWorkService`, `GET /api/v1/work-items/my-work` | **No generic task table.** My Work is a read model over quotes, vWork jobs and preparation tasks. |
| **Roles / permissions** | Yes | `Role`: `DIRECTOR`, `FINANCIAL_ADMIN`, `STANDARD_USER`; `WorkItemPolicy`; `SchedulePolicy`; server-side `RoleLookup` | **Service Manager is not a role.** It is `green_line_entity_settings.service_manager_id` (one per entity). |
| **Notifications** | Minimal | SMTP email only for Ready to Invoice (`JobNotificationService`, `vwork_job_notifications`) | Scheduling spec FR-10 forbids new scheduling emails. `schedule_events` exists as a future hook. No in-app notification centre. |
| **Audit / history** | Yes | `work_item_events`, `vwork_job_events`, `schedule_events`, provider API audit table | Three separate event streams; no combined timeline. |
| **Director visibility** | Partial | `OverviewService`, `OverviewMetrics`, `DirectorOverview`; route `overview` (Director only) | Quote-to-job cycle times. Knows nothing of enquiries, assessments or scheduling backlog. |

### 1.2 Today's navigation [V]

`overview` (Director), `mywork`, `invoices`, `jobs` ("Service Jobs", the quote lifecycle), `vworkjobs`, `forecast` (not Standard Users), `scheduling`, `settings` (Director).

### 1.3 The three links that already exist

```
schedule_entries ──quote_item_id──▶ work_items (Xero quote mirror) ──vwork_job_id──▶ vwork_jobs ──xero_invoice_id──▶ Xero invoice
        │                                                                                ▲
        └──────────────────────job_id (operational entries)──────────────────────────────┘
```

Composite `(entity_id, id)` foreign keys prevent cross-entity links [V]. Reuse this pattern.

---

## 2. Proposed end-to-end business workflow

System of record per step. "Dashboard record" is the thing a user touches.

| # | Brief step [C] | System of record | Dashboard record | Responsible | Exit evidence |
|---|---|---|---|---|---|
| 1 | Customer contacts Financial Admin | Dashboard | **Service request (new)** | Financial Admin | Request saved |
| 2 | Capture customer, site, issue; create/link contact | Dashboard; Xero holds the contact | Service request + optional Xero contact link | Financial Admin | Request has entity, customer, site, issue |
| 3 | Service Manager assigned | Dashboard | `service_request.owner_id` (default: entity `service_manager_id`) | Financial Admin → Service Manager | Owner set |
| 4 | Service Manager contacts customer, schedules, assigns employees | Dashboard | **Quoting appointment** (`schedule_entries`, `kind='QUOTING'`) linked to the request | Service Manager | Non-cancelled appointment exists |
| 5 | Technician attends, records findings | Dashboard | Appointment completion with **outcome + findings** | Responsible employee | Appointment completed with outcome |
| 6 | Quote prepared | **Xero** (created by hand) | Existing preparation task → quote link (`quote_item_id`) | Responsible employee (or delegate) | Mirrored quote linked |
| 7 | Quote sent and followed up | **Xero** sends; dashboard tracks | `work_items` follow-up, owner, notes | Quote owner | Xero status ACCEPTED, DECLINED or expired |
| 8 | Accepted ⇒ vWork job created | **vWork** owns job | Existing "Create vWork job" | Service Manager | `vwork_jobs` row linked to quote |
| 9 | Service Manager schedules job, assigns employees | Dashboard (local); vWork sync **blocked** | Operational `schedule_entries` | Service Manager | Non-cancelled operational entry |
| 10 | Technician completes job in vWork | **vWork** | `vwork_jobs.vwork_status = COMPLETED` (webhook/sync) | Technician | Completed status seen |
| 11 | Financial Admin creates and sends invoice | **Xero** | Existing Ready to Invoice → draft → sent | Financial Admin | Xero invoice sent |
| 12 | Request closed | Dashboard | `service_request.status = CLOSED` + reason | System, or Financial Admin | See rule R-CLOSE (section 10) |

Steps 6–8 and 10–11 are already built (subject to the provider flags). Steps 1–5 and 9 need new dashboard capability. Step 12 and the cross-step visibility are new.

---

## 3. Gap analysis

| # | Required | Today | Gap | Reuse / extend / new | Why |
|---|---|---|---|---|---|
| G1 | Capture an enquiry before any quote exists | Nothing. `work_items` requires a Xero quote | Missing front door | **New**: `service_requests` | Only way to track the work before Xero knows about it |
| G2 | One place linking enquiry, appointments, quotes, jobs, invoices | Pairwise links only | No parent | **New** FK `service_request_id` on three tables (nullable) | Avoids copying; keeps existing flows valid |
| G3 | Reuse existing customer instead of retyping | Xero contact picker exists but only inside the schedule form | Not available at enquiry time | **Reuse** `ScheduleContactPicker`, `schedule_xero_contacts`, `ScheduleContactService` | Already verified, same-entity, tenant-checked |
| G4 | Ownership at each stage | `work_items.owner_id`, `vwork_jobs.owner_id`, `responsible_id`, `service_manager_id` | Four owners in four places; none before quote | **Extend**: request-level `owner_id` + derived "current owner" | Single accountable person per request |
| G5 | Next action per request | My Work buckets per record type | No cross-record next action | **New** pure derivation (reuse `StageMachine` style) | Brief: "staff identify the next action for each service request" |
| G6 | Assessment findings | `notes` only | No outcome or findings | **Extend** `schedule_entries` (quoting only) | Needed for step 5 and for branching |
| G7 | Visit outcome other than "needs quote" | `complete` always → `AWAITING_QUOTE` + task | Cannot express resolved-on-site, no-quote, further-visit, chargeable | **Extend** completion API and status check | Alternative workflows (section 10) |
| G8 | Service Manager can schedule and reschedule | `SchedulePolicy`: Standard Users cannot edit shared/other entries | Permission mismatch if SM is Standard User | **Decision needed**; possibly extend policy | Step 4 and 9 |
| G9 | Technician sees own work and records findings | Scheduling page filterable by employee; responsible employee can complete visit | No "my visits today" view; no findings form | **Extend** Scheduling/My Work | Step 5 |
| G10 | Quote follow-up tied to request | Exists on `work_items` | Not visible from request | **Reuse**; link only | Avoid duplicating follow-up |
| G11 | Expired quotes | `quote_expiry_date` mirrored; no attention code | No expiry handling | **Extend** `attention_codes` (new code) | Brief: "rejected, expired or cancelled quotes" |
| G12 | Declined quote ≠ request closed | Declined ⇒ work item `CLOSED/LOST` automatically | Request must stay open for re-quote decision | **New** rule at request level | Multiple quotes per request |
| G13 | Multiple quotes / jobs per request | Quote ≤ 1 job; schedule entry ≤ 1 quote | Model allows many via FK on children; UI shows none | **New** UI; model OK | Additional work, re-quotes |
| G14 | Operational job linked to request automatically | Job created from quote has no request | Propagate `service_request_id` at job creation | **Extend** job-creation path | Visibility without manual linking |
| G15 | Jobs without quotes | vWork jobs sync in with no quote | Cannot attach to a request | **Reuse** link-dialog pattern (GL-VJ-13 style) | "Jobs that do not require quotes" |
| G16 | Chargeable diagnostic visit invoicing | Invoices only reach the dashboard via `vwork_jobs` | A visit with no job has no invoice path | **Decision needed** | Alternative workflow |
| G17 | Operational scheduling synced to vWork | Blocked | Provider limitation | **Out of scope until decided** | `docs/spikes/scheduling-vwork.md` |
| G18 | Closure rule | Quote close reasons `LOST/PAID/NO_INVOICE_NEEDED`; job `INVOICED` | No request-level closure | **New** | Step 12 |
| G19 | Combined history | Three event streams | No timeline | **New read model** (UNION at read time) | "Complete history" without duplication |
| G20 | Director sees outstanding, delayed, unassigned | Quote cycle-time overview | No request backlog/ageing | **Extend** `OverviewService` | Brief section 6 |
| G21 | Notifications on assignment | None for scheduling | Dashboard-only visibility today | **Decision needed** | FR-10 forbids scheduling emails |
| G22 | Quote created from findings | Not possible | Dashboard cannot create quotes in Xero | **Out of scope** (keep manual) unless spiked | AGENTS.md: no Xero write assumed |
| G23 | Photos/attachments from technician | `AttachmentService` handles Xero invoice attachments only | No site photo capture | **Defer / question** | Not in the brief |

---

## 4. Functional requirements

Priority: **M** must (needed for the 12 steps), **S** should, **C** could. Tag is the provenance.

### 4.1 Service request core

| ID | Requirement | Pri | Tag |
|---|---|---|---|
| SR-FR-01 | A Financial Admin or Director can create a service request with: entity, customer name, contact details, site address, reported issue. Optional: link a same-entity Xero contact, source channel, equipment note, preferred date. | M | [C] steps 1–2; fields [R] |
| SR-FR-02 | Selecting a Xero contact copies its name, details and STREET address into editable fields, exactly as the schedule form does today. The site address stays editable and independent of the postal address. | M | [R], consistent with the 10 Dec contact-link amendment [C] |
| SR-FR-03 | Every request has a human reference unique per entity (for example `SR-0042`). | M | [R] |
| SR-FR-04 | A new request is assigned to the entity's Service Manager by default; the creator may choose another active staff member. If no Service Manager is set, the request is flagged unassigned, not blocked. | M | [C] step 3; default [R] |
| SR-FR-05 | One request can have many appointments, quotes and operational jobs. Invoices are reached through jobs. | M | [C] brief section 3 |
| SR-FR-06 | Existing appointments, quotes and vWork jobs can be linked to a request after the fact, from either side, with same-entity checks. Linking never alters the linked record's own status. | M | [R] |
| SR-FR-07 | Linked records created later inherit the request: an appointment created from a request, a job created from a request-linked quote, a quote linked from a request-linked appointment. | M | [R] |
| SR-FR-08 | A request has one derived **status** and one derived **next action** with a named owner (SR-FR-20). | M | [C] "current status, responsible employee, outstanding actions" |
| SR-FR-09 | A request can be closed with a reason and note, and reopened by a Director or Financial Admin. | M | [R] |
| SR-FR-10 | Records without a request continue to work exactly as today. No backfill. | M | [R] "preserve existing functionality" [C] |
| SR-FR-11 | Warn (do not block) when a new request matches an open request for the same Xero contact or the same site address. | S | [R] |

### 4.2 Assessment

| ID | Requirement | Pri | Tag |
|---|---|---|---|
| SR-FR-12 | A Service Manager can create a quoting appointment from the request with customer, contact and site pre-filled, and assign employees and a responsible employee. | M | [C] step 4 |
| SR-FR-13 | Completing a visit requires an **outcome**: Quote needed, Resolved on site, No quote needed, Further visit needed, Customer declined/cancelled. | M | [R] (section 10) |
| SR-FR-14 | Completing a visit records **findings** (free text, required for Quote needed and Resolved on site). | M | [C] step 5; structure [R] |
| SR-FR-15 | "Quote needed" keeps today's behaviour: Awaiting Quote plus exactly one preparation task for the responsible employee. Other outcomes create no quote task. | M | [V] existing + [R] |
| SR-FR-16 | A visit marked chargeable is flagged for Financial Admin attention. How it is invoiced is open (Q4). | S | [A] |

### 4.3 Quote, job, invoice (reuse)

| ID | Requirement | Pri | Tag |
|---|---|---|---|
| SR-FR-17 | A request shows its quotes with Xero status, expiry, follow-up date and owner, linking to the existing Service Job detail. Follow-up continues to live on the quote. | M | [R] |
| SR-FR-18 | A quote that Xero marks Declined, or that is Sent and past its expiry date, raises a request-level attention flag "Quote decision needed", not an automatic request closure. | M | [R] |
| SR-FR-19 | A request shows its vWork jobs with vWork status, local schedule (Scheduled/Unscheduled), and invoice status, linking to the existing vWork Job detail. | M | [R] |

### 4.4 Visibility and ownership

| ID | Requirement | Pri | Tag |
|---|---|---|---|
| SR-FR-20 | Next action and owner are derived from the furthest-progressed active branch (section 6) and appear in the list, on the detail page and in My Work. | M | [R] |
| SR-FR-21 | Requests list supports filters: entity, owner, status, "needs action", unassigned, overdue; plus search by customer, reference, site. | M | [R] |
| SR-FR-22 | The detail page shows a single chronological timeline merging request, appointment, quote, job and invoice events, built at read time from existing event tables plus the new request events. | M | [C] "view the complete history" |
| SR-FR-23 | The Director overview shows open requests by status, unassigned requests, oldest-in-status and overdue counts. | M | [C] "Director can identify outstanding, delayed or unassigned work" |
| SR-FR-24 | A request is "overdue" when it exceeds a per-entity threshold in its current status (reuse the existing working-days setting pattern). | S | [R] |
| SR-FR-25 | Customer history: from a request, list other requests for the same Xero contact within the entity. | S | [R] |

### 4.5 Non-functional (all [C] from existing project rules)

- Entity isolation on every query and link; role and entity checked server-side (AGENTS.md §7).
- No provider call to render the list or detail pages; read local data only.
- Idempotent create (client UUID, request hash), optimistic `version`, as in scheduling.
- Additive forward-only migrations with RLS and explicit grants (AGENTS.md §8).
- UI follows `docs/ui-ux-design-specification.md`; WCAG 2.2 AA.

---

## 5. Proposed data model

### 5.1 Options considered

| Option | Verdict | Reason |
|---|---|---|
| **A. New parent `service_requests`** with nullable FKs on existing tables | **Recommended** | Smallest change that gives one parent. Existing flows untouched. |
| B. Extend `work_items` to hold the enquiry | Rejected | `work_items` is keyed by Xero quote (`xero_quote_id not null`, unique per entity) and fed by Xero sync. Requests exist before quotes and can have several quotes. Would break the sync model. |
| C. No new entity; saved views and tags | Rejected | Cannot capture the enquiry or the reported issue, cannot show one status, nothing owns a request with no quote. |

### 5.2 New table: `service_requests` [R]

| Column | Notes |
|---|---|
| `id uuid pk`, `entity_id` | `unique (entity_id, id)` for composite FKs, like `work_items` |
| `reference text` | Per-entity sequence, unique `(entity_id, reference)` |
| `customer_name`, `contact_details`, `site_address`, `issue_description`, `notes` | Same length limits and meaning as `schedule_entries` so values copy straight across |
| `xero_contact_id`, `contact_tenant_id` | Optional; composite FK to `schedule_xero_contacts` (same pair constraint as scheduling) |
| `source` | Phone, email, walk-in, other (small check list) |
| `owner_id` | `staff_users`; null ⇒ unassigned flag |
| `status` | Derived and persisted (section 6) |
| `next_action` | Derived code, persisted for indexed lists |
| `attention_codes text[]` | Same pattern as `work_items` (for example `UNASSIGNED`, `QUOTE_DECISION_NEEDED`, `OVERDUE`) |
| `status_entered_at` | For ageing and overdue |
| `close_reason`, `closing_note`, `closed_at` | `check ((status='CLOSED') = (close_reason is not null))` |
| `created_by`, `request_hash`, `created_at`, `updated_at`, `version` | Idempotent create and optimistic locking, as scheduling |

### 5.3 New table: `service_request_events` [R]

Append-only, same shape as `work_item_events` and `schedule_events`: actor, source, event type, before/after JSON. It records only request-level facts (created, assigned, linked, unlinked, closed, reopened, status derived). It does **not** copy events of linked records; the timeline reads those in place.

### 5.4 Changes to existing tables (all additive and nullable) [R]

| Table | Change | Purpose |
|---|---|---|
| `schedule_entries` | `service_request_id uuid`, composite FK `(entity_id, service_request_id)` | Appointments and operational periods belong to a request |
| `schedule_entries` | `outcome text`, `findings text` (quoting only, constrained) | G6, G7 |
| `schedule_entries` | Replace `status` check to add a completed state for non-quote outcomes; relax `(status='QUOTED') = (quote_item_id is not null)` accordingly | G7. A forward-only constraint replacement, a precedent already used for `work_items.stage` |
| `work_items` | `service_request_id` + composite FK | Quote belongs to request |
| `vwork_jobs` | `service_request_id` + composite FK | Job belongs to request |
| `work_items.attention_codes` | Add `QUOTE_EXPIRED` | G11 |

**No change to invoices.** An invoice belongs to a request through its job (`vwork_jobs.xero_invoice_id`), so there is no separate link to keep in sync. If Q4 decides diagnostic fees need an invoice with no job, add a request-level invoice link then, not now.

### 5.5 Relationships

```
service_request 1 ──< schedule_entries (QUOTING)       appointment(s), each 0..1 quote link
service_request 1 ──< work_items (Xero quote mirror)   quote(s), each 0..1 vWork job
service_request 1 ──< vwork_jobs                       job(s), each 0..1 Xero invoice
vwork_jobs      1 ──< schedule_entries (OPERATIONAL)   work periods, one worker per job [V]
```

### 5.6 What is deliberately not added

- No customer table; Xero contact stays the identity.
- No generic task table; My Work stays a read model.
- No copy of quote, job or invoice fields onto the request.
- No new notification subsystem.
- No "request lines", priorities, SLA engine or skills matrix.

---

## 6. Workflow statuses and transition rules

### 6.1 Principle [R]

The status is a **pure function of the request and its linked records**, written as a small state-derivation class like `StageMachine` and recomputed in the same transaction as any change to a linked record or link. Xero and vWork states are inputs; the request never writes back to them. Users act on the underlying records; the request follows.

### 6.2 Statuses

| Status | Meaning | Derived when | Owner | Next action shown |
|---|---|---|---|---|
| `NEW` | Logged, no assessment arranged | No non-cancelled appointment, no quote | Request owner (Service Manager) | Arrange assessment |
| `ASSESSMENT_SCHEDULED` | Visit booked | ≥1 appointment `SCHEDULED` | Appointment's responsible employee | Attend / complete visit |
| `AWAITING_QUOTE` | Visit done, quote needed | Appointment `AWAITING_QUOTE` and no linked quote | Responsible employee | Prepare quote in Xero and link it |
| `QUOTE_OUT` | Quote exists, awaiting customer | Linked quote `DRAFT` or `SENT` | Quote owner | Follow up quote |
| `QUOTE_DECISION` | Needs a human decision | Quote declined, expired, or deleted and no other live quote | Request owner | Re-quote, reassess or close |
| `JOB_TO_CREATE` | Accepted, no vWork job | Quote `ACCEPTED` and no job | Service Manager | Create vWork job |
| `JOB_TO_SCHEDULE` | Job exists, Unscheduled | Job active and no non-cancelled operational entry | Service Manager | Schedule job |
| `JOB_SCHEDULED` | Work booked or underway | Operational entry exists, or vWork `ASSIGNED/STARTED/PAUSED` | Assigned worker | Complete job in vWork |
| `READY_TO_INVOICE` | Work complete | `vwork_jobs.invoicing_status = READY_TO_INVOICE` | Financial Admin | Review and create draft invoice |
| `INVOICE_DRAFT` | Draft invoice exists | `INVOICE_CREATED` | Financial Admin | Review and send in Xero |
| `INVOICED` | Invoice sent | `INVOICED` | System | None, or await payment (Q6) |
| `CLOSED` | Finished | Manual close, or rule R-CLOSE | n/a | None |

`NEEDS_REVIEW` and `NO_INVOICE_NEEDED` on a job map to attention flags and to `CLOSED`/`INVOICED` respectively. They do not become further statuses.

**Precedence when a request has several live branches** (for example a second quote for extra work): show the status of the branch that most needs a human, then the furthest-progressed one. Show the count of other live branches ("+1 quote, +1 job") instead of inventing combined statuses.

### 6.3 Transition rules

| From | To | Trigger | Actor | Rule |
|---|---|---|---|---|
| (none) | `NEW` | Create request | Financial Admin, Director | Idempotent by client UUID |
| `NEW` | `ASSESSMENT_SCHEDULED` | Appointment created and linked | Service Manager | Automatic |
| `ASSESSMENT_SCHEDULED` | `NEW` | Last appointment cancelled | Service Manager | Automatic, no history lost |
| `ASSESSMENT_SCHEDULED` | `AWAITING_QUOTE` | Visit completed, outcome Quote needed | Responsible employee | Automatic; creates the one prep task |
| `ASSESSMENT_SCHEDULED` | `JOB_TO_CREATE`/`INVOICE_DRAFT`/`CLOSED` | Visit completed, outcome Resolved on site / No quote needed | Responsible employee | Depends on Q3 and Q4; default `CLOSED` suggestion after confirmation |
| `ASSESSMENT_SCHEDULED` | `ASSESSMENT_SCHEDULED` | Outcome Further visit needed | Responsible employee | No quote task; Service Manager prompted to book another visit |
| `AWAITING_QUOTE` | `QUOTE_OUT` | Same-entity quote linked | Responsible employee, manager | Existing rule; wrong-entity quote rejected |
| `QUOTE_OUT` | `JOB_TO_CREATE` | Xero `ACCEPTED` (observed or via mark-accepted) | Xero / Finance | Existing |
| `QUOTE_OUT` | `QUOTE_DECISION` | Declined, expired, deleted | System | New; request does not close |
| `QUOTE_DECISION` | `AWAITING_QUOTE` / `NEW` / `CLOSED` | Re-quote, reassess, or close | Request owner | Close requires reason |
| `JOB_TO_CREATE` | `JOB_TO_SCHEDULE` | vWork job confirmed | Service Manager | Existing; inherits request |
| `JOB_TO_SCHEDULE` | `JOB_SCHEDULED` | First non-cancelled operational entry | Service Manager | Existing derivation |
| `JOB_SCHEDULED` | `JOB_TO_SCHEDULE` | Last entry cancelled | Service Manager | Existing derivation |
| `JOB_SCHEDULED` | `READY_TO_INVOICE` | vWork `COMPLETED` | vWork | Existing; Financial Admin assigned |
| `READY_TO_INVOICE` | `INVOICE_DRAFT` | Draft created (auto for quote-linked jobs, GL-VJ-12) | System / Financial Admin | Existing |
| `INVOICE_DRAFT` | `INVOICED` | Xero shows sent | Xero | Existing |
| `INVOICED` | `CLOSED` | Rule R-CLOSE | System / Financial Admin | See Q6 |
| any | `CLOSED` | Manual close | Director, Financial Admin | Reason required; blocked while any linked job is non-terminal unless Director confirms |
| `CLOSED` | previous derived | Reopen | Director, Financial Admin | Event recorded; status re-derived |

A backwards move happens only when the underlying record moves backwards (cancelled appointment, voided invoice). The request never moves backwards by itself.

---

## 7. Roles and responsibilities

Existing roles are `DIRECTOR`, `FINANCIAL_ADMIN`, `STANDARD_USER` [V]. I propose no new role.

| Actor | How they are identified today [V] | Responsibilities in this workflow | Needs |
|---|---|---|---|
| **Financial Admin** | `FINANCIAL_ADMIN` | Create requests, link contacts, link quotes/jobs, create and send invoices, close requests | Create request; link records |
| **Service Manager** | `green_line_entity_settings.service_manager_id`; **role unknown** [A] | Own new requests, schedule assessments and jobs, create vWork jobs | Create/edit appointments **for others**; create jobs |
| **Technician** | A `staff_users` row, presumably `STANDARD_USER` [A]; vWork worker mapping unverified | Attend visits, record findings, complete visits; complete jobs in vWork | See own visits; record outcome and findings |
| **Director** | `DIRECTOR` | Everything, plus overview, reassign, reopen | Overview extension |

**Key gap (G8).** `SchedulePolicy` lets a Standard User edit only their own sole-assignee future entry; shared entries and other people's entries need Director or Financial Admin [V]. A Standard-User Service Manager could create visits for others but not move them. Options for a human to choose between:

1. Make the Service Manager a Financial Admin (grants finance data access they may not need; not recommended).
2. Amend the scheduling permission matrix so the entity's designated Service Manager may manage any schedule entry in that entity (small policy change, needs spec amendment to FR-08).
3. Accept the limitation and have a Director or Financial Admin reschedule.

**Recommendation: option 2.** It keeps finance access separate and matches how `WorkItemPolicy` already treats the Service Manager for job creation [V].

Responsibility rule: every status has exactly one accountable owner (section 6). If the owner is missing or inactive, the request shows an attention flag and appears in the Director's and the Service Manager's My Work, as the existing quote hand-off does [V].

---

## 8. Required UI/UX changes

Apply `docs/ui-ux-design-specification.md` first. The items below state intent, not pixel design.

| # | Change | Reuse | Rationale |
|---|---|---|---|
| U1 | New navigation destination **Service requests** (list), placed before Scheduling | `AppFrame`, `PageHeader`, list/filter patterns from `JobsList` | Primary entry point for all roles |
| U2 | **Quick create** drawer: entity, customer (contact picker or typed name), phone, site address, issue. Everything else optional. Owner defaults to Service Manager. Fields remembered per entity are not needed | `ScheduleContactPicker`, schedule-form drawer pattern | "Minimal data entry" [C] |
| U3 | **Request detail** as a case file: header (reference, status, owner, age), a single prominent **Next action** button, cards for Customer/Site, Appointments, Quotes, Jobs and Invoices, and the merged timeline | `ActivityTimeline`, existing detail panels | One page answers "where are we" |
| U4 | Every linked-record card **links to the existing screen** (quote in Service Jobs, job in vWork Jobs, appointment in Scheduling) rather than reimplementing it | Deep-link routing in `Workspace.tsx` (`openTarget`) | Preserves working screens |
| U5 | "Schedule assessment" on the request opens the schedule drawer with customer, contact, site pre-filled and the request linked | `ScheduleForm`, `scheduleFormModel` | Removes retyping |
| U6 | **Complete visit** dialog: outcome selector then findings; shows what happens next ("Creates a quote task for …") | Existing complete action UI | Explicit consequences |
| U7 | **My Work** gains: "Assessments to arrange" (Service Manager, Director), and request context (reference, customer) on existing quote/job rows | `MyWorkService`, `myWorkModel` | One inbox; no new task system |
| U8 | **Technician view**: a "My visits" quick filter on Scheduling (today / next 7 days) | Scheduling filters | Technicians need their day, not the whole calendar |
| U9 | Requests list quick filters: *Needs me*, *Unassigned*, *Overdue*, *Awaiting quote*, *Quote decision*, *To schedule*, *To invoice*, plus counts | Overview filter patterns | Staff and Director triage |
| U10 | **Director overview** gets a backlog panel: open requests by status, unassigned, overdue, oldest | `DirectorOverview`, `OverviewService` | Brief section 6 |
| U11 | Existing Service Job, vWork Job and schedule entry detail show a **"Service request SR-0042"** chip when linked, with a "Link to request" action when not | `LinkQuoteDialog` pattern | Adoption without a big migration |
| U12 | Empty and error states, mobile layout and keyboard paths as per the UI/UX specification; status never conveyed by colour alone | UI/UX specification | WCAG 2.2 AA [C] |

Do not build a Kanban board, a second calendar or a separate task list. The Requests list with status filters and My Work already provide the board and the inbox.

---

## 9. Integration requirements

### 9.1 Source of truth [C: "existing architectural direction"]

| Data | Source of truth | Dashboard holds |
|---|---|---|
| Enquiry, site, issue, ownership, request status | **Dashboard** | Full record |
| Appointments, assessment findings, operational schedule | **Dashboard** (operational schedule is local until vWork sync is resolved) | Full record |
| Contact (name, address, phone) | **Xero** | Verified snapshot used for the form; editable copy on the request |
| Quote | **Xero** | Read-only mirror (`work_items`) |
| Invoice | **Xero** | Read-only mirror on `vwork_jobs` |
| Operational job and completion | **vWork** | Mirror (`vwork_jobs`) |

### 9.2 Requirements

| ID | Requirement | Tag |
|---|---|---|
| SR-INT-01 | Phases 1–2 add **no new Xero or vWork writes**. They read existing mirrors only. | [R] |
| SR-INT-02 | Linking a quote, job or contact verifies same entity and, for Xero, the current tenant, exactly as the scheduling link does. | [V] pattern |
| SR-INT-03 | Quote creation and sending remain manual in Xero. The request depends on the incremental Xero sync to see a new quote; the user waits for the next refresh before linking. | [V] |
| SR-INT-04 | Job creation from an accepted quote reuses the existing endpoint and copies `service_request_id` from the quote. It remains gated by `VWORK_JOB_CREATION_ENABLED` and the Test verification in `docs/spikes/gl-vwork-job-create.md`. | [V] |
| SR-INT-05 | Invoice creation remains draft-only and user- or setting-initiated; sending stays in Xero. The request observes. | [C] AGENTS.md |
| SR-INT-06 | Do not rely on vWork operational scheduling sync. Show the entry's `sync_status` (currently `FAILED / VWORK_SCHEDULING_UNSUPPORTED`) honestly on the request. | [V] |
| SR-INT-07 | Creating a Xero contact from an enquiry, and creating a Xero quote from findings, are **not** proposed. Both are unverified provider writes and need a spike first. | [U] |
| SR-INT-08 | Contact lookup requires `accounting.contacts.read`. If consent is missing, the request is still creatable with typed details. | [V] pattern |

### 9.3 Critical dependency for step 9

`docs/spikes/scheduling-vwork.md` lists three options needing approval: provider-supported visits API, dashboard-owned scheduling with manual vWork dispatch, or a proven linked-job representation. The service request does not need any of them to be **tracked**, but "technician sees the job in vWork on the scheduled day" does. This is a business decision, not a request-feature decision. I recommend raising it now because the whole workflow's credibility at step 9 depends on it.

---

## 10. Business rules and exception handling

### 10.1 Core rules [R unless marked]

| ID | Rule |
|---|---|
| R-OWN | Every open request has one owner. A missing or inactive owner raises `UNASSIGNED` and surfaces in the Service Manager's and Director's My Work. |
| R-ENT | A request, and everything linked to it, belongs to one entity. Cross-entity links are rejected by composite FKs and server checks. |
| R-LINK | Linking never edits the linked record's status. Unlinking is allowed for Director/Financial Admin and audited; it re-derives status. |
| R-IDEM | Create, complete, link and close are idempotent (client UUID or version). |
| R-NODUP | Never copy a Xero or vWork field onto a request except the customer/site snapshot taken at creation. |
| R-QUOTE-TASK | One preparation task per appointment, created only for outcome Quote needed [V + R]. |
| R-CLOSE | Auto-close happens only when: the last live branch is terminal (job `INVOICED` with Xero invoice paid or a Financial Admin confirmation, per Q6) **or** all quotes are lost/expired and the owner chooses close. Otherwise closure is manual. |
| R-PAST | Completing a visit or linking a quote after the visit ended stays allowed without granting past schedule edits [V, FR-08]. |
| R-NOBILL | Scheduling and request actions never create invoices [V, FR-04]. |

### 10.2 Alternative workflows

| Scenario | Proposed handling | Reuse | Needs clarification |
|---|---|---|---|
| **Free assessment** | Default path. Appointment outcome Quote needed. | Yes | No |
| **Chargeable diagnostic** | Visit flagged chargeable; Financial Admin attention flag. Invoicing route open: (a) raise manually in Xero and link later, (b) create a vWork job for the diagnostic so the normal invoice flow runs. | Partly | **Q4** |
| **Fault resolved at first visit** | Outcome Resolved on site; no quote task. Then either close, or follow a no-quote invoicing route. | Partly | **Q3, Q4** |
| **Job needs no quote** | Request created; a vWork job (made in vWork or via the dashboard) is linked to the request. Skips quote statuses. Job invoicing runs unchanged; the auto-draft invoice setting only applies to quote-linked jobs [V], so Financial Admin uses the manual button. | Yes (link dialog) | Q3 |
| **Quote without assessment** | Request goes `NEW` → link a quote directly (no appointment). Status becomes `QUOTE_OUT` once linked. | Reuse quote link search | No |
| **Quote declined** | Work item closes as LOST (existing). Request moves to `QUOTE_DECISION`, stays open. | Yes + new rule | Q5 |
| **Quote expired** | Xero has no expired status; flag when SENT and past `quote_expiry_date`. Needs a new attention code. | Extend | Q5 |
| **Quote cancelled/deleted in Xero** | Existing: work item closes as LOST ("Deleted in Xero"). Request → `QUOTE_DECISION`. | Yes | Q5 |
| **Appointment cancelled** | Existing: preparation task closed, history retained. Request returns to `NEW` if no other appointment. | Yes | No |
| **Multiple site visits** | Many appointments per request. Outcome Further visit needed avoids a spurious quote task. | New outcome | Q3 |
| **Existing customer, several requests** | Each is its own request; Xero contact link lets the UI list history and warn on duplicates (SR-FR-11, SR-FR-25). | Yes | No |
| **Extra work found during a job** | New quote in Xero, linked to the same request. A quote creates its own job (GL-VJ-01: one quote ≤ one job). The request shows several jobs/invoices. | Yes | **Q7**: do they invoice extra work on the original job instead? |
| **Same customer, second entity** | A separate request in the other entity. Not shared. | Yes | **Q8** |
| **vWork cancels job** | Existing attention code `VWORK_JOB_CANCELLED`. Request raises attention. | Yes | No |
| **Voided invoice** | Job goes Needs Review (existing). Request status steps back. | Yes | No |
| **Provider outage** | Pages are local-first. Sync freshness already shown. | Yes | No |
| **Technician not mapped to a vWork worker** | Already surfaced as an exception in scheduling spec FR-05. | Yes | Operational |

### 10.3 Exception handling

- **Cannot derive a status** (conflicting inputs): show `NEEDS_REVIEW` as an attention flag with the reason; never guess (matches the Green Line approach).
- **Stale link** (quote mirror not yet synced): linking disabled with an explanation and a refresh action.
- **Duplicate enquiry**: warning and "open existing" action; allow override.
- **Owner leaves**: reassign flow for Director, bulk reassign deferred.

---

## 11. Outstanding questions requiring business clarification

Each has my proposed default so work is not blocked, but a default is not an answer.

| # | Question | Why it matters | Proposed default | Blocks |
|---|---|---|---|---|
| Q1 | **What role does the Service Manager have in the dashboard?** And who are the technicians in it (do they log in)? | Permissions (G8), My Work, findings capture | Service Manager = Standard User; amend policy per option 2. Technicians log in as Standard Users | Phase 1 permissions, Phase 2 |
| Q2 | Which fields does the Financial Admin actually have at the first call? Is the customer usually already in Xero? | Shapes quick-create and contact handling | Typed details first, link Xero contact optionally | Phase 1 form |
| Q3 | When a visit resolves the fault or needs no quote, what happens next: close, invoice, or create a job? | Outcome list and transitions | Close after Financial Admin confirmation; invoice route per Q4 | Phase 2 |
| Q4 | **How are chargeable diagnostics and on-the-spot repairs invoiced today?** Via a vWork job, or directly in Xero? | Invoices reach the dashboard only via `vwork_jobs` | Manual Xero invoice, request closed by Financial Admin; no automated link yet | Phase 2 |
| Q5 | What should happen when a quote is declined or expires: chase, re-quote, or close? Who decides? How long is a quote valid in practice? | Rule R-CLOSE and `QUOTE_DECISION` | Request owner decides; no auto-close | Phase 3 |
| Q6 | When is a request "closed": invoice sent, or paid? Does a Financial Admin close it? | Step 12; existing work-item closure uses `PAID` | Close when invoice is **paid** in Xero, with manual override | Phase 3 |
| Q7 | Extra work found on site: separate quote and job, or added to the existing job and invoice? | GL-VJ-01 limits one quote per job | Separate quote and job | Phase 3 |
| Q8 | Can one customer enquiry span entities (for example Services and Commercial)? Who picks the entity at intake? | One request is one entity | Financial Admin picks; one entity per request | Phase 1 |
| Q9 | **Scheduling in vWork (step 9):** which option from the scheduling spike is acceptable: dashboard-owned scheduling with manual vWork dispatch, wait for a provider API, or a linked-job design? | Whether technicians see scheduled jobs in vWork | Keep local only; escalate to the human | Phase 5; whole step 9 |
| Q10 | Targets for "delayed": how many days at each status before a request is overdue? Per entity? | SR-FR-24 and Director panel | Reuse `late_threshold_working_days`; add per-status thresholds later | Phase 4 |
| Q11 | Should staff be emailed when assigned a request or visit? | FR-10 forbids scheduling emails today | No; My Work only | Phase 5 |
| Q12 | Do technicians need to attach photos to findings? | Needs storage and upload security | Out of scope; text findings only | Later |
| Q13 | Do existing open quotes and jobs need requests created for them? | Backfill risk | No backfill; link on demand | Phase 1 |
| Q14 | Does the Financial Admin want a **customer-facing** reference or confirmation (for example emailed acknowledgement)? | New outbound communication | No | Later |

---

## 12. Recommended phased implementation plan

Each phase is independently shippable, additive and reversible by leaving the tables in place. Sizes are relative (S/M/L), not time estimates.

### Phase 0: Decisions and spec pack (S)

- Resolve Q1, Q8, Q9 at least; confirm Q2, Q3, Q13 defaults.
- Human approves a spec pack (`docs/specs/SR-service-request.md`) per `spec-slice`. Requirement IDs must be confirmed; none are assigned in this document.
- Confirm the provider flags' state in Test (`XERO_QUOTE_WORKFLOW_ENABLED`, `VWORK_JOB_CREATION_ENABLED`) so Phase 3 expectations are honest.
- **Exit:** approved spec pack; open questions recorded.

### Phase 1: Front door and visibility (M)

- Migration: `service_requests`, `service_request_events`, `service_request_id` on `schedule_entries`, `work_items`, `vwork_jobs`; RLS and grants; no data rewrite.
- Backend: create/read/update/close/reopen, link/unlink, the pure derivation class, My Work "Assessments to arrange", requests list with filters, merged timeline read model.
- Frontend: Requests list, quick create, detail page with linked-record cards that deep-link to existing screens; "Link to request" chips on existing records.
- Permissions per Q1 outcome.
- **No provider writes.**
- **Exit:** a Financial Admin can log an enquiry, a Service Manager sees it in My Work, and an existing quote or job can be linked and shown on the request.

### Phase 2: Assessment (M)

- Migration: appointment `outcome`, `findings`, status constraint replacement.
- Backend: complete-visit with outcome; request pre-fill for the schedule drawer; inheritance of `service_request_id` on appointment, quote link and job.
- Frontend: Schedule assessment from the request; Complete visit dialog; technician "My visits" filter.
- **Exit:** steps 3 to 6 work end to end; Quote needed keeps today's single idempotent task.

### Phase 3: Quote and closure rules (M)

- `QUOTE_EXPIRED` attention code; `QUOTE_DECISION` status; declined/expired handling at request level.
- Propagate request through quote acceptance, job creation and draft invoice.
- Closure rule per Q6 and reopening.
- Several quotes/jobs per request displayed with "+N" summary.
- **Exit:** steps 7 to 12 are visible and closeable from the request, including declined and extra-work cases.

### Phase 4: Director visibility (S–M)

- Overview backlog panel, ageing, overdue per Q10, unassigned list, per-owner workload.
- Customer history on the request.
- **Exit:** Director answers "what is outstanding, late or unassigned" without opening records.

### Phase 5: Dependent and optional (L, each separately approved)

- vWork scheduling sync once Q9 is decided and the provider contract is verified (spike first).
- Assignment notifications if Q11 changes (reuse `schedule_events` and the SMTP sender).
- Quote creation from findings or Xero contact creation (needs spikes; **not recommended** yet).
- Photo attachments (Q12).

### Cross-cutting for every phase

- One task, one branch, one session (AGENTS.md §1). Branch names `feat/SR-…`.
- OpenAPI regeneration with the `api-contract` skill when controllers change.
- Failing tests first, naming requirement IDs; negative and security cases for entity isolation, role checks, idempotent create, and cross-entity link rejection.
- Migration checklist in each PR; CI is the only path to hosted databases; disposable PostgreSQL integration tests run in CI, not locally.
- UI work records lint, typecheck, test, build, accessibility and responsive evidence per AGENTS.md §14.
- Cross-review by Codex of Claude's diffs, per AGENTS.md §3.

---

## Appendix A: Requirement-to-existing-asset index

| Need | Existing asset to reuse |
|---|---|
| Customer picker | `frontend/src/scheduling/ScheduleContactPicker.tsx`, `backend/.../scheduling/ScheduleContactService.java`, table `schedule_xero_contacts` |
| Same-entity composite FK pattern | `schedule_entries`, `work_items`, `vwork_jobs` |
| Derivation class pattern | `workitems/StageMachine.java` |
| Attention flags | `work_items.attention_codes` and `MyWorkService.classify` |
| Idempotent create | `schedule_entries.request_hash`, client UUIDs |
| Event tables | `work_item_events`, `vwork_job_events`, `schedule_events` |
| Link-by-search dialog | `frontend/src/vworkjobs/LinkQuoteDialog.tsx`, `LinkInvoiceDialog.tsx`, `/scheduling/choices?type=QUOTES` |
| Service Manager designation | `green_line_entity_settings.service_manager_id`, `WorkItemPolicy.CREATE_JOB` |
| Late threshold | `green_line_entity_settings.late_threshold_working_days` |
| Email sender | `vworkjobs/EmailSender`, `SmtpEmailSender`, `JobNotificationService` |
| Director overview | `workitems/OverviewService`, `OverviewMetrics`, `frontend/src/workitems/DirectorOverview.tsx` |
| Deep linking between screens | `Workspace.tsx` `openTarget` |

## Appendix B: Known repository conflicts that touch this work

None of the three conflicts named in AGENTS.md §2 (FR-UC04 numbering, Product Scope v1.3 versus Use Case 1, UC4 hosting) affects this analysis. One local tension is worth recording: **scheduling spec FR-10 ("no new scheduling emails") versus any request notification** (Q11). Treat the spec as binding until a human amends it.
