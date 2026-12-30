# Spec pack: FR-01 and FR-02 breakdown and maintenance work without a quote

- Status: approved
- Approved by / date: Pranay Narotam, 30 December 2026 (implementation plan approval)
- Source: client training on 29 and 30 December 2026, and the user's request of 30 December 2026

## Goal
- Book breakdown and maintenance work straight from a service request, without a quote, and get one vWork job and one draft Xero invoice.
- Show the job type wherever scheduled work appears.

## When things are created
| Job type | vWork job | Draft invoice |
|---|---|---|
| Breakdown, Maintenance | When the booking is saved | When the job is completed in vWork |
| Supply and installation | When the customer accepts the quote (unchanged) | When the job is completed in vWork (unchanged) |
| Quoting appointment | Never | When "Resolved on site" is recorded with chargeable ticked |

## Requirement IDs
- FR-01, FR-02. Also fixes BUG-02 and BUG-03.

## Acceptance criteria
- AC-1 (FR-01): a breakdown or maintenance booking needs a service request and no quote. Every other operational entry still needs an existing vWork job.
- AC-2 (FR-01): saving is refused, naming what is missing, when the request has no valid site address, phone number or current Xero contact.
- AC-3 (FR-01): a booking creates one vWork job with the customer, site, issue, scheduling notes and first planned time. Repeated saves, more days, timeouts and retries never create a second job.
- AC-4 (FR-01): if vWork or the template is unavailable, the booking is kept, shows the reason and can be retried. The default template is never substituted.
- AC-5 (FR-01): a booking can have several days that share one vWork job. A day can be added until the job is finished in vWork. After that, further work is a new booking with its own job and invoice on the same request.
- AC-6 (FR-02): completing the job creates one draft invoice with the issue, site and completion date, and no price, account, tax or internal notes. The existing per-entity automatic invoice setting applies. It is never approved or sent.
- AC-7 (BUG-02): "Resolved on site" with chargeable ticked creates one draft invoice. Not chargeable creates none.
- AC-8 (FR-02): a quote can be created from the same request after a breakdown or maintenance job. Its job follows the existing quote flow.
- AC-9 (FR-02): the calendar, preview, agenda, filter and request page use the same job type labels. Visit outcomes appear only on quoting appointments.
- AC-10 (security): entity, module and role checks are unchanged. A booking cannot use another entity's request, contact, template or Xero organisation. Invoice details need Invoices access.

## Confirmed decisions
- Technicians are assigned in vWork by hand (30 December 2026).
- A Director chooses one template per entity for breakdown and one for maintenance.
- The job type is fixed once the vWork job exists. Address changes and cancellation must also be made in vWork.
- Existing operational entries show "Operational job"; their type is not guessed.
- Customer, phone, site and issue come from the service request, so there is one place to correct them.

## Out of scope
- FR-03 (one vWork job per technician, and sending technicians to vWork), FR-04, FR-05, BUG-01 and BUG-04.

## External dependencies needing a spike
| Capability | Spike note | Status |
|---|---|---|
| Draft invoice with a description-only line | [fr-01-02-xero-unpriced-invoice-line.md](../spikes/fr-01-02-xero-unpriced-invoice-line.md) | partial; confirm on Test |
| vWork job creation | [gl-vwork-job-create.md](../spikes/gl-vwork-job-create.md) | existing capability |
| vWork planned start | [scheduling-vwork-planned-start.md](../spikes/scheduling-vwork-planned-start.md) | existing capability |

## Test plan
| Acceptance criterion | Named test | Level |
|---|---|---|
| AC-1, AC-2, AC-5, AC-10 | `ScheduleBookingTest` | unit |
| AC-3, AC-4 | `ScheduledJobCreatorTest` | unit with mock vWork |
| AC-6 | `VworkJobInvoiceServiceTest`, `XeroInvoiceWriteClientTest` | unit, HTTP |
| AC-7 | `VisitInvoiceProcessorTest`, `ScheduleAssessmentTest` | unit |
| AC-1, AC-3, AC-5, AC-7, AC-8 | `OperationalJobPersistenceTest` | PostgreSQL (CI) |
| AC-9 | frontend scheduling and service request tests | component |
