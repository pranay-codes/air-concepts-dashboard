# FR-01 and FR-02 scheduling integration fixes

Approved by the requester on 31 December 2026. The six numbered requirements in the implementation prompt expand the [tracker](https://app.notion.com/p/4465eb9488648081b2bbd58f80e61bcc). The tracker uses page IDs rather than issue numbers.

## Goal and sources
Keep operational scheduling, dispatch and chargeable draft creation consistent with the source records.
- 1. [unable to choose default templated](https://app.notion.com/p/4465eb94886480b894c1e91fc6a650ff) edited 2026-12-30T21:33:02.235Z
- 2. [Address needs to be shown on the schedule screen](https://app.notion.com/p/4465eb94886480639c6de491b900bcae) edited 2026-12-30T21:50:03.512Z
- 3. [Remove customer details when scheduling a job](https://app.notion.com/p/4465eb94886480cca28fd73e4dd3f223) edited 2026-12-30T21:51:36.535Z
- 4. [Clean up vwork Job Note](https://app.notion.com/p/4465eb9488648014bc3dd570b502168a) edited 2026-12-30T21:54:40.045Z
- 5. [Automatically assign vwork worker when scheduling a job to a workfrom a dashboard](https://app.notion.com/p/4465eb9488648020884cdf0881ba54fb) edited 2026-12-30T22:08:58.175Z
- 6. [Remove characters from invoice reference](https://app.notion.com/p/4465eb9488648022b871e1863a64229f) edited 2026-12-30T22:10:57.395Z

## Acceptance criteria and tests
1. FR-01/02. Directors choose named provider templates for the entity, including the first selection. Keep other entities isolated and failed bookings retryable. VworkTemplatesSection tests and OperationalJobPersistenceTest.
2. FR-01. Schedule choices and details show the job site or linked request, never a billing fallback. ScheduleBooking and OperationalJobPersistenceTest.
3. FR-01. Inherit linked details, retain notes, and preserve standalone entry. ScheduleForm and ScheduleBooking.
4. FR-02. One job note formatter preserves distinct contacts, work, quantities and Test warning. VworkPlannedTimeClientTest and VworkEnvironmentClientTest.
5. DEF-006. Send the sole mapped employee and first period together. Reject false success, never select an arbitrary worker or create a second job. VworkSchedulePushTest and VworkPlannedTimeClientTest.
6. BUG-02. New visit and booking drafts use business references. Preserve internal operation identity, never match on a shared reference alone or repeat uncertain writes. VisitInvoiceProcessorTest and VworkJobInvoiceServiceTest.

## Decisions and limits
The new request supersedes manual-only dispatch and editing inherited contact details. No automatic primary worker rule exists. Until the business selects one, retain local multi-worker scheduling and flag incomplete dispatch. Do not change old invoices, quote references, invoice numbers, dashboard-only activities or production data.

## Plan and definition of done
Update settings, ScheduleForm, scheduling repositories and vWork client, invoice preparation, migration and generated API. Run regression tests, lint, builds, browser checks and CI. Record provider gaps in the PR. See [integration evidence](../spikes/scheduling-dispatch-and-reference.md).

## Causes and changes
1. Settings listed only manually entered references. Directors can select from the provider catalogue and claim unassigned templates on save. Existing ownership is rechecked within the transaction. A missing default leaves the original booking available to retry.
2. The job mirror discarded site data. Provider step locations now feed the job picker, summary and details with the linked request as fallback.
3. The generic scheduling form offered a second contact and address. Linked records now supply these details. Independent entries retain their inputs and all entries keep notes.
4. Separate note sections appended overlapping Xero and job details. The shared formatter normalises duplicate contact details, preserves work quantities and retains environment marking.
5. Time-only dispatch was intentional. Entity-specific mappings now support verified single-worker dispatch on the earliest active period. Later periods and ambiguous assignments require manual dispatch.
6. The integration key doubled as the invoice reference. Generated drafts now display the business reference. Recovery uses operation IDs, saved Xero receipts and legacy unique keys. Never match solely on a shared request number. If no receipt survives a timeout, inspect Xero manually and keep the operation locked.

## Release and Test acceptance
Apply 20261231010000_scheduling_dispatch.sql through CI before the API and UI. The changes are additive, with no backfill. For rollback retain the schema and outstanding receipts, suspend affected automatic operations and roll forward with a fix. No new environment variables. Have a Director check templates and map worker IDs per entity.
On synthetic Test organisations verify both booking types, missing-template retry, accepted quotes, dashboard-only visits, provider notes and warning, group membership, reassignment, mobile detail display, an uncertain invoice response and two visits sharing one request. Compare actual Xero draft IDs and references. Never repeat an uncertain write. Confirm entity switching and permission loss. Provider acceptance remains pending.
