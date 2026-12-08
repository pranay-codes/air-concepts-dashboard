# Spec pack: GL-VJ-12 Automatic draft invoice on job completion

- Status: approved
- Approved by / date: Pranay Narotam (human), 8 December 2026, with the implementation plan
- Notion page URL: not used; requirements from the human instruction of 8 December 2026
- Notion last-edited date: n/a

## Goal
- When a vWork job is completed and its invoicing status becomes Ready to Invoice, the dashboard creates the Xero draft invoice automatically, exactly as if a Financial Admin had pressed Create draft invoice.

## Source pages and last-edited dates
| Page | URL | Last edited |
|---|---|---|
| Human instruction in session | n/a | 8 December 2026 |
| docs/specs/GL-VWORK-JOBS.md (GL-VJ-05 behaviour reused) | repository | 8 December 2026 |

## Requirement IDs
- GL-VJ-12 Automatic draft invoice creation (extends GL-VJ-05; supersedes "Draft invoice creation is never automatic").

## Acceptance criteria
- AC-1 (GL-VJ-12): Given an organisation with automatic draft invoices on, when a vWork webhook, sync or the scheduled check of unchecked completed jobs moves a job into Ready to Invoice after a complete Xero search found no invoice, then the dashboard runs the GL-VJ-05 create flow for that job: it builds the draft from the linked quote, searches Xero again, links a single existing invoice instead of creating one, and otherwise creates a draft (never approved or sent).
- AC-2 (GL-VJ-12, negative): No automatic creation for a job with no linked quote, a quote not Accepted or Invoiced, a historic (backfilled), manually invoiced, No invoice needed, deleted or already invoiced job, a job with any existing invoice operation, an organisation without a Xero connection or the invoice-write and quote-read scopes, or when invoice creation is unavailable. Such jobs stay Ready to Invoice for the manual button.
- AC-3 (GL-VJ-12, idempotency): One automatic attempt per job. A failed lookup, a validation or 4xx failure, or an unknown outcome leaves the job Ready to Invoice with the operation recorded FAILED or UNKNOWN and no requesting user; later syncs never retry automatically. The manual button can settle an unknown outcome (searching Xero first) or retry.
- AC-4 (GL-VJ-12, audit): Success records the same events as the button (INVOICE_REQUESTED, INVOICE_CREATED or INVOICE_LINKED) with source SYSTEM and no actor, moves the job to Invoice Created, queues one DRAFT_CREATED vWork note and the job sheet upload. The Ready to Invoice email is skipped because the job is no longer Ready to Invoice.
- AC-5 (GL-VJ-12, settings): Each organisation has an "Automatically create draft invoices" setting, on by default, readable and changeable only by Directors. When Green Line is disabled for the organisation, nothing is created automatically.
- AC-6 (GL-VJ-12, security): Automatic creation uses only the job's own organisation's Xero connection; one organisation's job is never invoiced in another organisation's Xero.

## Confirmed decisions
- Automatic creation is a per-organisation setting, on by default (human, 8 December 2026).
- Only jobs with a linked Xero quote are created automatically; jobs without a quote keep the manual button (human, 8 December 2026).
- One automatic attempt per job; failures are left for the manual button (human, 8 December 2026).
- Only the vWork completion transition triggers creation; invoice rechecks and manual refreshes do not (plan approved 8 December 2026).

## Out of scope
- Automatic creation for jobs without a quote (billing lines need a person).
- Automatic retries, approval or sending of invoices.

## Open questions
- None.

## External dependencies needing a spike
| Capability | Spike note (docs/spikes/) | Status |
|---|---|---|
| Xero draft invoice create and search | Reuses GL-VJ-05 gateway | Existing |

## Test plan
| Acceptance criterion | Named test | Level (unit, integration, e2e) |
|---|---|---|
| AC-1 | VworkJobInvoiceServiceTest automatic* tests; CompletedJobWorkflowTest becameReady* | unit |
| AC-2 | VworkJobInvoiceServiceTest automaticSkips* | unit |
| AC-3 | VworkJobInvoiceServiceTest automaticUnknownOutcome* | unit |
| AC-4 | VworkJobInvoiceServiceTest automaticCreatesDraft* | unit |
| AC-5 | AutomaticDraftInvoiceTest; GreenLineSettingsServiceTest; GreenLineSettingsEndpointTest; WorkflowSettings.test.tsx | unit |
| AC-6 | VworkJobInvoiceServiceTest automatic uses system access for the job entity | unit |
