# Service requests

A service request is one record per customer enquiry. It shows the status, who holds it and what happens next, from first call to paid invoice. Requirements and the status table are in [the spec pack](specs/SR-service-request.md).

## How it fits together

A request is the parent of any number of appointments, Xero quotes and vWork jobs in the same entity. Invoices are reached through jobs. Each of those records keeps its own workflow; the request only reads them. Records without a request behave as before, and nothing is backfilled.

Links are made by hand (**Link a record**) or inherited:

- an appointment booked from the request;
- a quote linked to one of those appointments, and that quote's job;
- a work period for one of the request's jobs.

Removing a quote from a request also removes its job and that job's work periods.

## Status

The status, next action and person are derived from the linked records (`ServiceRequestDerivation`). Nobody sets them. People only close and reopen.

They are recalculated after a linked record changes, after a workflow sync, and before a request is read. Recalculation reads the database only and calls no provider.

A request closes itself only when no live work remains and a job's Xero invoice is paid. To see payment, entities with an unpaid invoice on an open request are included in the existing changed-since invoice refresh; there is no new poller and no per-job Xero call. A job marked invoiced by hand, with no linked invoice, is closed by a person. A reopened request never closes itself again.

A request is overdue after a number of working days (Monday to Friday, default 3) in its current status. Public holidays count as working days.

## Screens

| Where | What |
|---|---|
| Requests | List with filters (open, needs me, unassigned, overdue, closed), search and status; create, edit, link, close, reopen and delete |
| Request detail | Next action and person, appointments with outcome and findings, quotes, jobs and invoices, timeline, the customer's other requests |
| My Work | Requests waiting on the signed-in user |
| Scheduling | Visit outcome, findings and "chargeable" when completing a visit on a request; a link back to the request |
| Quote and vWork job panels | A link to the request that holds the record |
| Overview (Director) | Open requests by status, and open requests, quote follow-ups, jobs and invoices by person |
| Settings, Requests tab (Director) | Overdue threshold and Xero short code per entity |

The person shown for each kind of task in the workload is: a request's next-action holder; a quote's owner; an unfinished job's scheduled worker, or the Service Manager if it has none; an invoice's job owner. The view is capped at 1000 tasks and says so when it is cut.

## Permissions

The backend checks role and entity on every call. The full table is in the spec pack. In short: everyone can view; Director and Financial Admin create; they and the entity's Service Manager edit and link; only Director and Financial Admin unlink, close, reopen, delete or create a Xero contact; closing with unfinished work needs a Director to confirm; settings and workload are Director only. Standard Users do not receive money amounts.

## Deleting a request

DEF-010: a Director or Financial Admin can delete a request from the list or its page. The confirmation dialog first asks the server whether it can be deleted.

It cannot be deleted while it has an appointment or work period that is not cancelled, a Xero quote, a vWork job or a Xero invoice, or while a draft quote or Xero contact creation is unconfirmed. The dialog lists the reasons; close the request instead, or remove the links first.

Deletion is soft: `deleted_at` and `deleted_by` are set and a `DELETED` event is recorded. The request leaves lists, counts, search, the workload view and its pages; cancelled appointments stop showing its reference. No linked record, Xero data or vWork data changes. Its reference number is not reused, and there is no restore screen.

## Xero

**Open in Xero** links to `https://go.xero.com/app/{shortcode}/contacts/contact/{contactId}`. It appears when the request has a linked contact and a Director has entered the entity's short code. The short code is cleared if the entity is connected to a different Xero organisation. The link format comes from Xero's documentation and has not been tried against the client's organisations.

A draft quote can be created from the request (below). Quotes are always sent from Xero.

### Creating a draft quote (DEF-096)

**Quote details (QP).** Completing a visit as "Quote needed" shows **Quote details**: lines with a description, quantity and unit price excluding GST. Quantity and price may be left blank. It needs Scheduling write and the right to complete that visit, not Quotes write (a visit with no request still needs Quotes write).

- Each visit keeps its own lines. They show on the request and on the visit, and people with Requests write (request page) or Scheduling write (visit) can edit them. Editing never writes to Xero.
- Completion queues the automatic draft, which carries that visit's lines. A missing quantity or price is left out, to be finished in Xero. With no lines, the draft has the single "Service request SR-xxxx" line.
- There is one quote per request: a later visit saves its lines but queues no second draft.
- **Create draft quote** prefills every visit's lines in visit order. Visits whose lines are on the quote are marked quoted. The vWork job created later takes its findings from one of them.

**Create draft quote** appears on an open request with no live quote, whether or not it has an appointment. It needs write access to Quotes and a linked contact from the connected Xero organisation. Declined, deleted and dashboard-removed quotes do not count as live.

- Each line has a description, quantity and unit price excluding GST. Xero adds GST (`dashboard.xero.quote-sales-tax-type`, default `OUTPUT2`).
- The expiry date defaults to 14 days ahead. A Director sets the number per organisation in Settings, Service requests. The automatic draft after an assessment uses the same number.
- The quote is mirrored, linked to the request and assigned to the Financial Admin. It is linked to an appointment only when exactly one is waiting for a quote.
- The write happens once. A reservation in `service_request_quote_operations` is committed first, and a repeated submit returns the first result. If only the local linking fails, linking alone is retried.
- If the outcome is unknown, the user must check Xero and confirm that no quote exists before another attempt.
- While a hand-made quote is being written or is still an unsent draft, completing an assessment does not create a second one.

The priced payload has not been verified against a Xero organisation; see [the spike note](spikes/def-096-xero-priced-draft-quote.md).

DEF-005 (13 December 2026): a visit completed as "Quote needed" records a vWork job type selected from all available vWork templates. After the linked quote is accepted, automatic creation uses that choice; older visits with no recorded choice retain the entity-default fallback.

After each sync, an accepted quote that meets all of these conditions gets its vWork job automatically:
- it is linked to a request;
- it has no job;
- it has had no job attempt.

The job is built as follows:
- It uses the visit's job type, or the entity default.
- Its details come from the Xero quote and contact. Missing contact name and phone are filled from the request, and the site is the visit's. With no contact name in either place, the customer name is used as the contact person.
- Its notes carry the visit's findings and appointment notes, cut to the job's note limit.

The system makes one attempt per quote. Any item it cannot create stays with the manual Create vWork job action. This includes a quote with no template or incomplete details, a disabled creation switch, or a failed attempt.

DEF-004: Standard Users see a quote's number but no "Edit in Xero" link, because they have no Xero quote access.

DEF-011, DEF-012: a request's quotes and invoices show **Edit in Xero** to a Director or Financial Admin. The edit address is unverified; see [the spike note](spikes/def-011-012-xero-edit-deeplinks.md).

### Creating a contact (off by default)

**Address suggestions (SR-ADDR-01).** Typing a street number and name in **Site address**, or in **Billing address** for a customer with no Xero contact, lists matching addresses from the public LINZ NZ Addresses layer. The API makes the call, sends only the address text, and needs no key or setting. An address that is not listed can still be saved, and an outage only removes the suggestions. LINZ records no postcodes. See [the spec](specs/SR-ADDR-01-address-picker-and-record-columns.md).

**Xero contact on creation (DEF-095).** Right after **Create request** saves, the dashboard looks the customer up in Xero by exact name. A contact with the same name and matching email and phones is linked; one with the same name but different details, or several, are left for the user to choose through **Create in Xero**; no match creates a new contact from the customer name, the contact person (first and last name, with the email, included in emails), email, phone, mobile and the site address as the Xero Street address. A Xero problem never fails the request: the user is told and can retry with **Create in Xero**. The `accounting.contacts` scope is always requested, so a Director must reconnect Xero once to grant it; without it the request is saved and the user is told the contact could not be checked.

Creation happens only when a user asks for it:

1. Xero is searched first. An exact name match is offered for linking and is never duplicated; similar names need confirmation.
2. A reservation row allows one unresolved creation per request and per name.
3. The contact is created with an idempotency key and recorded in the provider audit.
4. If the outcome is unknown (timeout or server error), nothing is retried for 10 minutes, and the next attempt searches before creating.

This path is tested with mocks only. Verify it on a Xero demo organisation before enabling it; see [the spike note](spikes/sr-xero-contact-create.md).

## API

All paths are under `/api/v1/service-requests`, authenticated, and return `Cache-Control: no-store`.

| Endpoint | Behaviour |
|---|---|
| `GET /` | List, 50 per page |
| `GET /needs-me` | Requests waiting on the current user |
| `GET /{id}`, `PUT /{id}` | Read; create with `version=-1` and a client UUID, or edit with the current version |
| `GET /{id}/timeline` | Merged history |
| `POST /{id}/close`, `POST /{id}/reopen` | Manual closure and reopening |
| `GET /{id}/deletion`, `DELETE /{id}?version=N` | Whether a request can be deleted and why not; soft delete (204) |
| `POST /{id}/assignee` | Change who the request is with (the Assignee). Any role that can see the request may do this; the choice holds until the request moves to its next step, then the workflow holder applies again |
| `POST /{id}/links`, `POST /{id}/unlink` | Link or remove an appointment, quote or job |
| `POST /{id}/xero-contact` | Create the Xero contact (flagged) |
| `POST /{id}/draft-quote` | Create a draft Xero quote; needs Quotes write and sight of the request |
| `GET /choices`, `GET /duplicates`, `GET /record-link` | Linkable records, likely duplicates, the request holding a record |
| `GET /settings`, `PUT /settings` | Entity settings; saving is Director only |
| `GET /workload` | Director only |

## Data

| Migration | Change |
|---|---|
| `20261211010000_service_requests.sql` | New request, event and operation tables with RLS and service-role grants; nullable request links on existing tables |
| `20261211020000_service_request_assessment.sql` | Visit outcome, findings and chargeable; overdue threshold; replaces two check constraints with wider ones (`COMPLETED` visit status, `QUOTE_EXPIRED` attention code) |
| `20261211030000_service_request_xero_settings.sql` | Xero short code per entity connection |
| `20261212010000_service_request_assignee.sql` | Nullable assignee override and the step it was set on; additive |
| `20261214010000_service_request_soft_delete.sql` | Nullable `deleted_at` and `deleted_by`; additive |
| `20261218010000_service_request_quote_operations.sql` | DEF-096: quote reservation table with RLS and service-role grants; quote expiry days (default 14); additive |

All are forward-only. The constraint replacements need human approval before they run; see [the Live runbook](live-environment-runbook.md).

## Rollback

Redeploy the previous API and frontend and leave the schema in place; the new columns are nullable or defaulted. One caveat: once a visit has been completed without needing a quote, its status is `COMPLETED`, which the previous release does not know. Check for such rows before rolling back the application, and fix forward if any exist. Never delete request or event history. A release from before DEF-010 ignores `deleted_at`, so deleted requests reappear if the application is rolled back.

## Not verified

- Migrations and database tests have not run outside CI.
- Nothing has been tried against the Test environment, a real Xero organisation or vWork.
- That a payment shows up in Xero's changed-since invoice read, which automatic closure relies on.

## Traceability

| Requirement | Tests |
|---|---|
| DEF-096 draft quote from a request | `ServiceRequestQuoteServiceTest`, `XeroDraftQuoteClientTest`, `RequestAccessPolicyTest`, `ServiceRequestPersistenceTest`, `DraftQuote.test.tsx`, `service-requests.spec.ts` |
| SR-FR-01, 03, 04 record, reference, owner | `ServiceRequestServiceTest`, `ServiceRequestPolicyTest`, `ServiceRequests.test.tsx` |
| SR-ADDR-01 to 04 address suggestions | `AddressLookupTest`, `AddressEndpointTest`, `AddressPicker.test.tsx`, `ServiceRequests.test.tsx`, `service-requests.spec.ts` |
| SR-COLS-01 records side by side | `ServiceRequestDetail.test.tsx`, `service-requests.spec.ts` |
| SR-FR-02 contact copy | `ServiceRequests.test.tsx` |
| SR-FR-05, 06, 07 linking and inheritance | `ServiceRequestServiceTest`, `ServiceRequestScheduleHooksTest`, `ServiceRequestPersistenceTest` (CI) |
| SR-FR-08, 20 derived status and next action | `ServiceRequestDerivationTest`, `ServiceRequestRefresherTest`, `ServiceRequestWork.test.tsx` |
| SR-FR-09 close and reopen | `ServiceRequestServiceTest`, `ServiceRequestDetail.test.tsx` |
| DEF-010 delete | `ServiceRequestServiceTest`, `ServiceRequestDeletionEndpointTest`, `ServiceRequestPersistenceTest` (CI), `ServiceRequestDetail.test.tsx`, `ServiceRequests.test.tsx`, `service-requests.spec.ts` |
| SR-FR-10 unlinked records unchanged | `ScheduleAssessmentTest` and the existing suites |
| SR-FR-11 duplicate warning | `ServiceRequests.test.tsx` |
| SR-FR-12 to 16 assessment | `ScheduleAssessmentTest`, `ScheduleForm.request.test.tsx` |
| SR-FR-17 to 19 quotes and jobs | `ServiceRequestDerivationTest`, `ServiceRequestDetail.test.tsx` |
| SR-FR-21 list filters | `ServiceRequestServiceTest`, `ServiceRequests.test.tsx` |
| SR-FR-22, 25 timeline and customer history | `ServiceRequestDetail.test.tsx` |
| SR-FR-23, 29 Director overview | `ServiceRequestWorkloadTest`, `ServiceRequestWorkload.test.tsx` |
| SR-FR-24 overdue | `ServiceRequestRefresherTest`, `ServiceRequestWorkload.test.tsx` |
| SR-FR-26 Service Manager | `ScheduleServiceManagerPolicyTest`, `ScheduleForm.request.test.tsx` |
| SR-FR-27, SR-INT-05, 06 contact creation | `ServiceRequestContactServiceTest`, `XeroContactWriteClientTest`, `XeroContactScopeTest` |
| SR-FR-28 Xero link | `XeroContactLinkTest`, `ServiceRequestDetail.test.tsx` |
| SR-FR-30 automatic closure | `ServiceRequestDerivationTest`, `ServiceRequestPaymentWatchTest`, `VworkInvoicePaymentWatchTest` |
| SR-INT-01 no vWork writes, superseded by DEF-005 (automatic job for an accepted quote); SR-INT-03 quotes by hand | `AutomaticVworkJobTest`, `OperationReservationServiceTest` |
| DEF-004 no Xero quote link for Standard Users | `ServiceRequestServiceTest`, `ScheduleJobTypeTest`, `ScheduleForm.request.test.tsx` |
| SR-INT-02, 07 entity, role, idempotency | `ServiceRequestServiceTest`, `ServiceRequestPolicyTest`, `ServiceRequestPersistenceTest` (CI) |
| SR-INT-04 local reads | `ServiceRequestRefresherTest` |
| Whole flow, reflow, keyboard | `frontend/e2e/service-requests.spec.ts` (Chromium, synthetic API) |
