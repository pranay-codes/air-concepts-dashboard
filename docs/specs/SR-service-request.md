# Spec pack: SR — Service request workflow

DEF-003 amendment: for a service-request visit with outcome Quote needed, automatic draft creation supersedes the manual-creation rule SR-INT-03. See [DEF-003](DEF-003-auto-draft-quote.md); the user will verify provider behaviour during UAT.

- Status: approved (the human supplied the decisions and approved the implementation plan on 11 December 2026)
- Approved by / date: Pranay Narotam, 11 December 2026
- Notion page URL: not used (requirements supplied directly by the human in the session)
- Notion last-edited date: not applicable

## Goal
- One record per customer enquiry that shows its status, who holds it and what happens next, from first call to paid invoice.
- The Director can see who is assigned to which task, and what is outstanding, late or unassigned.

## Source documents
| Source | Location |
|---|---|
| Requirements and gap analysis, 11 December 2026 | [service-request-workflow-gap-analysis.md](../requirements/service-request-workflow-gap-analysis.md) |
| Build plan, 11 December 2026 | [SR-service-request-plan.md](../plans/SR-service-request-plan.md) |
| Scheduling requirements (amended below) | [scheduling-requirements.md](scheduling-requirements.md) |
| vWork Jobs | [GL-VWORK-JOBS.md](GL-VWORK-JOBS.md) |

Where this pack and the gap analysis differ, this pack wins.

## Requirement IDs

### Request record
- SR-FR-01 A Director or Financial Admin creates a request with entity, customer name, contact details, site address and reported issue. Contact details are separate email, phone and mobile fields, at least one of which is required, plus an optional contact name (human instruction, 11 December 2026). Requests recorded earlier keep their single block of text until the fields are filled in. Optional: same-entity Xero contact, source channel, equipment note, preferred date, notes.
- SR-FR-02 Selecting a Xero contact copies its name, details and STREET address into editable fields. The site address stays editable and independent.
- SR-FR-03 Each request has a reference unique within its entity (`SR-0001`).
- SR-FR-04 A new request is assigned to the entity's Service Manager unless the creator picks another active staff member. With no owner it is flagged unassigned, never blocked.
- SR-FR-05 A request can hold many appointments, quotes and vWork jobs. Invoices are reached through jobs.
- SR-FR-06 Existing appointments, quotes and jobs can be linked and unlinked, same entity only. Linking never changes the linked record's own status.
- SR-FR-07 Records created later inherit the request: an appointment created from it, a quote linked to one of its appointments, a job for one of its quotes, a work period for one of its jobs.
- SR-FR-08 A request has one derived status and one derived next action with a named person.
- SR-FR-09 A request can be closed with a reason and note, and reopened.
- SR-FR-10 Records without a request behave exactly as before. No backfill.
- SR-FR-11 Creating a request warns, without blocking, when an open request in the entity has the same Xero contact or site address.

### Assessment
- SR-FR-12 An assessment appointment can be scheduled from a request with customer, contact, site and description pre-filled.
- SR-FR-13 Completing a visit on a request requires an outcome: Quote needed, Resolved on site, No quote needed, Further visit needed, Customer declined.
- SR-FR-14 Completing a visit records findings as text. They are required for Quote needed and Resolved on site.
- SR-FR-15 Only Quote needed creates the quote preparation task, exactly once. Other outcomes create none.
- SR-FR-16 A visit can be marked chargeable, which flags the request. The charge is invoiced by hand in Xero.

### Quote, job, invoice and closure
- SR-FR-17 A request shows its quotes with Xero status, expiry, follow-up date and owner.
- SR-FR-18 A declined, deleted or expired quote raises "Quote decision needed" and keeps the request open. An expired quote is one that is Sent and past its expiry date.
- SR-FR-19 A request shows its vWork jobs with vWork status, local schedule state and invoice status.
- SR-FR-30 A request closes automatically only when its work is finished and a job's Xero invoice is paid. A Director or Financial Admin can close it by hand, and reopen it. A reopened request never closes automatically again.

### Visibility
- SR-FR-20 Next action and person are derived from the linked records and shown in the list, on the detail page and in My Work.
- SR-FR-21 The list filters by entity, status, needs me, unassigned and overdue, and searches customer, reference and site.
- SR-FR-22 The detail page shows one timeline merging request, appointment, quote and job events.
- SR-FR-23 The Director overview shows open requests by status, unassigned and overdue counts.
- SR-FR-24 A request is overdue after a per-entity number of working days (default 3) in its current status.
- SR-FR-25 A request lists the other requests for the same Xero contact in its entity.
- SR-FR-29 The Director overview shows workload by person across requests, quote follow-ups, jobs and invoices.

### Permissions and Xero
- SR-FR-26 FR-08 amendment: the entity's designated Service Manager may manage future schedule entries in that entity (below).
- SR-FR-27 A Director or Financial Admin can create a Xero contact from a request, on demand only, when the feature is enabled.
- SR-FR-28 A request with a linked contact offers "Open in Xero", using a per-entity organisation short code entered by a Director.

### Integration and safety
- SR-INT-01 Nothing writes to vWork. The only new Xero write is SR-FR-27.
- SR-INT-02 Every link checks the same entity and, for Xero records, the current organisation.
- SR-INT-03 Quotes are created and sent in Xero by hand.
- SR-INT-04 Viewing requests reads the database only; it makes no provider call.
- SR-INT-05 Contact creation searches Xero first, reserves an operation row, sends an idempotency key, is recorded in the provider audit, and never repeats an unknown outcome without searching again.
- SR-INT-06 The `accounting.contacts` scope is always requested (DEF-095 removed the `XERO_CONTACT_WRITE_ENABLED` switch). A connection without it is reported as "could not be checked" and the request is still saved.
- SR-FR-31 (DEF-095) After a request is created without a linked contact, the dashboard searches Xero by exact name. Same name with matching email and phones: link it. Same name with different details, or several: link nothing and let the user choose. No match: create the contact from the customer name, contact person name, email, phone, mobile and the site address (as the Street address; the request's site address stays editable and independent afterwards). A Xero failure never fails the request.
- SR-INT-07 Every endpoint checks role and entity server-side. Creates are idempotent; edits use an optimistic version.

## Status model

The status is a pure function of the request and its linked records. Users only close and reopen.

| Status | Derived when | Person | Next action |
|---|---|---|---|
| New | Nothing arranged, or the last visit asked for a further visit | Request owner | Arrange assessment / Book another visit |
| Assessment scheduled | An appointment is scheduled | Responsible employee | Complete visit |
| Awaiting quote | An appointment awaits its quote | Responsible employee | Prepare quote and link it |
| Quote out | A quote is draft or sent and in date | Quote owner | Follow up quote |
| Quote decision | Only declined, deleted or expired quotes remain | Request owner | Re-quote, reassess or close |
| Job to create | An accepted quote has no job | Service Manager | Create vWork job |
| Job to schedule | An active job has no work period | Service Manager | Schedule job |
| Job scheduled | A work period exists, or vWork shows Assigned, Started or Paused | Assigned worker | Complete job in vWork |
| Ready to invoice | A job is completed, or its invoice match needs review | Financial Admin | Create or review the invoice |
| Invoice draft | A draft invoice exists | Financial Admin | Send in Xero |
| Invoiced | The invoice is sent and unpaid | Financial Admin | Await payment |
| Closure to confirm | Visit resolved, no quote needed or declined; job cancelled or needs no invoice | Financial Admin | Confirm and close |
| Closed | Closed by hand, or automatically on payment | None | None |

With several live branches the status shows the one that most needs a person, in this order: Ready to invoice, Job to create, Job to schedule, Awaiting quote, Invoice draft, Quote out, Assessment scheduled, Job scheduled, Invoiced. The others are counted ("+1 quote").

Flags: Unassigned, Quote decision needed, Chargeable visit, Invoice needs review, vWork job cancelled, Overdue.

## Permissions

| Action | Director | Financial Admin | Entity Service Manager (Standard User) | Other Standard User |
|---|---|---|---|---|
| View requests | Yes | Yes | Yes | Yes |
| Create | Yes | Yes | No | No |
| Edit, reassign owner, link quotes and jobs | Yes | Yes | Yes | No |
| Link appointments and book an assessment | Yes | Yes | Yes | Yes |
| Unlink, close, reopen | Yes | Yes | No | No |
| Close while a job is unfinished | Yes, with confirmation | No | No | No |
| Create Xero contact | Yes | Yes | No | No |
| Overdue threshold, Xero short code, workload | Yes | No | No | No |

Standard Users do not receive money amounts on request records.

### FR-08 amendment (SR-FR-26), 11 December 2026
The entity's designated Service Manager (`green_line_entity_settings.service_manager_id`) may create, edit, reschedule, cancel, complete and link quotes on any entry in that entity that **has not started**. It must still not have started after the change. Entries that have started keep the FR-08 rules unchanged: only a Director or Financial Admin may edit them, and the responsible employee may still complete the visit and link the quote. The designation grants nothing in other entities.

## Acceptance criteria
- AC-SR-01 (SR-FR-01, 03, 04): A Financial Admin creates a request; it gets the next reference for its entity and the Service Manager as owner. Repeating the same create returns the same request. A Standard User is refused.
- AC-SR-02 (SR-FR-04): With no Service Manager the request is saved and flagged Unassigned.
- AC-SR-03 (SR-FR-06, SR-INT-02): Linking a record of another entity, or one already on another request, is rejected.
- AC-SR-04 (SR-FR-07): Linking a quote to a request's appointment puts the quote on the request; the quote's job follows. Unlinking the quote removes its job too.
- AC-SR-05 (SR-FR-08): Each row of the status table derives from its inputs; cancelling the only appointment returns the request to New.
- AC-SR-06 (SR-FR-13 to 15): Completing a request visit without an outcome is rejected. Quote needed creates one task, however often it is repeated. Resolved on site creates none and leads to Closure to confirm.
- AC-SR-07 (SR-FR-10): An appointment with no request completes exactly as before.
- AC-SR-08 (SR-FR-18): A sent quote past its expiry date, or a declined quote, shows Quote decision and the request stays open.
- AC-SR-09 (SR-FR-30): A paid invoice on finished work closes the request with reason Paid. A sent unpaid invoice, a manual invoiced mark or a reopened request does not close it.
- AC-SR-10 (SR-FR-09): Close needs a reason and note. A Standard User cannot close. A Financial Admin cannot close while a job is unfinished.
- AC-SR-11 (SR-FR-26): The Service Manager can reschedule another employee's future entry in their entity, and cannot do so for a started entry or in another entity.
- AC-SR-12 (SR-FR-27, SR-INT-05): With the flag off, creation is refused and no call is made. With it on, an existing contact name is offered instead of creating; a timeout leaves the operation unknown, and the next attempt searches first.
- AC-SR-13 (SR-INT-06): The consent URL contains `accounting.contacts` only when the flag is on.
- AC-SR-14 (SR-FR-28): The link is `https://go.xero.com/app/{shortcode}/contacts/contact/{contactId}`; it is absent without a valid short code or contact, and the short code is cleared when the entity is connected to a different Xero organisation.
- AC-SR-15 (SR-FR-29, 23): Only a Director can read the workload; it groups requests, quote follow-ups, jobs and invoices by person, with unassigned listed separately.
- AC-SR-16 (SR-FR-24): A request past its working-day threshold is Overdue.

## Confirmed decisions (human, 11 December 2026)
- One branch and one pull request; the 900-line guideline is waived for this task.
- Service Manager scheduling permissions as in the FR-08 amendment.
- A visit resolved on site, or needing no quote, closes after Financial Admin confirmation.
- Diagnostics are invoiced by hand in Xero; there is no automated link.
- A request closes automatically only when its job's Xero invoice is paid; Director and Financial Admin can close and reopen by hand.
- Extra work means a new quote and a new job. One entity per request. No backfill. Findings are text only. No emails.
- Xero contact creation is on demand, flagged off, and tested with mocks only; the human verifies against Xero.
- The Xero short code is typed in per entity; no new scope is requested to read it.
- Decisions taken in the approved plan: the outcome is required only for visits on a request; "Closure to confirm" is a status; a job follows its quote; open requests' unpaid invoices join the existing invoice refresh.

### Quote workflow amendment (human, 12 December 2026)

- A request is the root of its appointments, quotes, jobs and invoices. A directly linked quote with exactly one awaiting assessment is also linked to that assessment; if several await a quote, no appointment is chosen automatically. The recorded visit outcome and findings remain intact.
- A linked draft quote uses Awaiting quote / Prepare and send the quote, owned by the quote owner. A sent quote uses Quote out / Follow up quote; an accepted quote without a job uses Job to create; declined quotes retain the existing decision workflow. An awaiting appointment does not mask a linked quote.
- Removing a quote recalculates the request and restores quote preparation for an appointment that referred to it. Advanced jobs and invoices take priority over an additional draft or sent quote. These decisions supersede the corresponding status and priority rows above and the SR-FR-06 rule that linking never changes the linked appointment.

### Scheduling queue amendment (human, 12 December 2026)

- The scheduling page lists open service requests with no non-cancelled appointment, linked quote or linked vWork job (and therefore no invoice through a linked job), alongside unscheduled vWork jobs. Selecting a request opens a linked assessment appointment. Once assessed, the next step is a quote; after acceptance, create and schedule the vWork job.

## Out of scope
vWork scheduling sync, emails or any notification, Xero quote creation, photos or attachments, a customer table, backfill, any Live operation.

## Open questions
- None blocking. Provider behaviour still to be verified is listed in the spike notes.

## External dependencies needing a spike
| Capability | Spike note (docs/spikes/) | Status |
|---|---|---|
| Create a Xero contact | [sr-xero-contact-create.md](../spikes/sr-xero-contact-create.md) | partial (documentation only; disabled by flag) |
| Xero contact deep link and new-quote link | [sr-xero-contact-deeplink.md](../spikes/sr-xero-contact-deeplink.md) | partial (documentation only) |

## Test plan
| Acceptance criterion | Named test | Level |
|---|---|---|
| AC-SR-01, 02, 10 | `ServiceRequestServiceTest`, `ServiceRequestPolicyTest` | unit |
| AC-SR-03, 04 | `ServiceRequestServiceTest`, `ServiceRequestPersistenceTest` | unit; integration (CI only) |
| AC-SR-05, 08, 09, 16 | `ServiceRequestDerivationTest` | unit |
| AC-SR-06, 07 | `ScheduleAssessmentTest` | unit |
| AC-SR-11 | `ScheduleServiceManagerPolicyTest` | unit |
| AC-SR-12 | `ServiceRequestContactServiceTest`, `XeroContactWriteClientTest` | unit |
| AC-SR-13, 14 | `XeroContactScopeTest`, `XeroContactLinkTest` | unit |
| AC-SR-15 | `ServiceRequestWorkloadTest`, `ServiceRequestWorkload.test.tsx` | unit |
| Screens | `frontend/src/servicerequests/*.test.tsx`, `frontend/e2e/service-requests.spec.ts` | unit, e2e (synthetic API) |

### Dashboard follow-up (human approval, 12 December 2026)

- An assigned vWork job with no dashboard work period remains Job to schedule. Started or paused jobs remain Job scheduled.
- Multiple work periods remain dashboard-owned. Until independent vWork periods are verified, the interface says the saved period must also be scheduled manually in vWork; it must not claim that it was sent.
- New job-sheet PDF uploads request inclusion with the online Xero invoice. Existing attachments are not automatically changed.
- Automatic quote matching requires the actual Xero quote creation time to be later than the request and a unique same-entity reference match. A quote date or update time is not a substitute; unverified or ambiguous records remain unlinked.
- Keep existing vWork third-party ID behaviour for now (human decision, 12 December 2026). A service request can have multiple jobs, and vWork documents third-party job IDs as unique.
- PayPal is controlled by the Xero invoice branding/payment settings. Configure the relevant theme in Xero; do not silently change shared organisation settings from the dashboard.

### Automatic quote linking (human instruction, 12 December 2026)

- During quote sync, match one complete service request reference, with or without its hyphen, to an open request in the quote's current entity and Xero organisation. Require exactly one explicit quote-creation history event strictly later than the request's creation timestamp; missing, ambiguous or older evidence never links.
- Keep an explicitly unlinked quote unlinked. Recheck the connection and linked job before saving; do not move a job from another request or attach a deleted job. Link the sole awaiting assessment using a system audit event; never choose between several.
- A history read failure fails the sync so it can be retried without advancing the cursor. Xero quote history creation-event availability remains to be verified in Test.

Standard Users may link same-entity appointments to open requests and book linked assessments, subject to entity access and existing schedule rules (human clarification, 16 December 2026). Quote and job linking permissions remain unchanged. On phones, unscheduled work opens in a bottom sheet.
