# Spec pack: GL-VWORK-JOBS — Service Jobs, vWork Jobs, Invoices and My Work separation

- Status: approved (the human supplied the requirements and approved the implementation plan on 2 December 2026)
- Approved by / date: Pranay Narotam, 2 December 2026
- Notion page URL: not used (requirements supplied directly by the human in the session)
- Notion last-edited date: not applicable

## Goal
- Service Jobs manages the quote lifecycle until a vWork job exists ("Job Created").
- vWork Jobs shows every vWork job with its latest vWork status and runs the completed-job invoicing workflow.
- Invoices stays the Xero view and shows linked job and quote references. My Work stays the one place for assigned work.

## Source documents
| Source | Location |
|---|---|
| Human requirements, 2 December 2026 | session request (sections 1 to 10) |
| vWork webhooks | https://apidocs.vworkapp.com/v5-templated-jobs/section/webhooks |
| vWork job notes and update | https://apidocs.vworkapp.com/v5-jobs/jobs-and-notes, https://apidocs.vworkapp.com/v5-jobs/job-basics/update-a-specific-job |
| Xero invoices, quotes | https://developer.xero.com/documentation/api/accounting/invoices, .../quotes (pages are JavaScript-rendered; the official OpenAPI file XeroAPI/Xero-OpenAPI `xero_accounting.yaml` 20.1.0 was used) |

## Requirement IDs
- GL-VJ-01 Relationships: a vWork job has at most one Xero quote and at most one Xero invoice; a quote is optional; records created outside the dashboard are handled; duplicates are prevented.
- GL-VJ-02 Service Jobs ends at "Job Created" once vWork confirms the job; the Xero quote status and the dashboard workflow status stay separate; Service Jobs links to the vWork Jobs record; invoicing responsibilities leave Service Jobs.
- GL-VJ-03 vWork Jobs page: all jobs, latest vWork status, invoicing status kept separate from vWork status, tabs, single and multiple selection.
- GL-VJ-04 Completed job workflow: sync, look for an existing invoice, assign to the Financial Admin, "Ready to Invoice", My Work, one email, no duplicates, quote optional, historical jobs included without generating invoices.
- GL-VJ-05 Draft invoice creation is user-initiated, checks Xero first, supports manual link, never approves or sends, records the draft note once.
- GL-VJ-05 manual link (human clarification, 8 December 2026): search by Xero invoice number or browse sales invoices not linked to a job, displaying customer details for selection. Retain entity, contact and duplicate-link checks when linking.
- GL-VJ-05 manual link update (human instruction, 8 December 2026): use an accessible autocomplete with a 300 ms debounce across all matching pages; show invoice number, customer, status, date and amount, and require a selection before linking.
- GL-VJ-13 (human instruction, 9 December 2026): Finance users may link an existing unlinked Xero quote to a vWork job with no quote. Use the invoice-linking autocomplete experience, searching synchronised quotes by number or customer and showing quote details. Enforce entity isolation, duplicate and stale-version checks and retain an audit event. Linking does not itself create an invoice.
- GL-VJ-06 Individual and bulk "Mark as Invoiced" with independent processing, duplicate-safe notes, audit and summary.
- GL-VJ-07 Invoices page shows linked job and quote; Xero is the source of truth; sent, void, delete and wrong link update the linked job without changing the vWork status.
- GL-VJ-08 My Work actions: Follow Up Quote, Create vWork Job, Ready to Invoice, Review and Send Invoice, Review Invoice Match.
- GL-VJ-09 vWork webhook authentication, duplicate, out-of-order and retry handling, with reconciliation as the backstop.
- GL-VJ-10 For dashboard-created vWork jobs, use the linked Xero quote number (for example `QU-0023`) as `third_party_id`; use the supplied reference only when the quote number is unavailable.

## Acceptance criteria
- AC-1 (GL-VJ-01): The database rejects a second job with the same Xero invoice in the same entity, and a second vWork job row for the same vWork job ID.
- AC-2 (GL-VJ-02): Creating a job from an accepted quote moves the work item to Job Created only after vWork confirms; the Xero quote status column is unchanged by any workflow transition; a quote that Xero later marks Invoiced does not change the workflow stage.
- AC-3 (GL-VJ-02): Service Jobs offers no Prepare invoice, Mark invoice sent or No invoice needed action and shows no invoice card; it links to the vWork job.
- AC-4 (GL-VJ-03): A job created directly in vWork, with or without a quote, appears on vWork Jobs after a webhook or reconciliation, with the vWork status copied unchanged.
- AC-5 (GL-VJ-04): Completing a job with no invoice assigns it to the entity's Financial admin with the action Ready to Invoice and queues one email; repeating the event queues nothing new.
- AC-6 (GL-VJ-04): A completed job with a unique matching Xero invoice is linked and its action follows the invoice status (draft or unsent: Review and Send Invoice; sent: Invoiced; void or ambiguous: Review Invoice Match).
- AC-7 (GL-VJ-04): Historical completed jobs found by reconciliation appear as Ready to Invoice, are assigned, send no email, and create no invoice.
- AC-8 (GL-VJ-05): Create draft invoice requires a user with role Director or Financial Admin, searches Xero first, links a single existing invoice instead of creating one, and refuses when the search is incomplete or ambiguous.
- AC-9 (GL-VJ-05): A job without a quote needs a user-supplied Xero contact and every line field; nothing is defaulted.
- AC-10 (GL-VJ-05): After creation the invoice ID is stored, the job is Invoice Created, one `invoice - INV-…` note is queued and written to the vWork job, and the action becomes Review and Send Invoice.
- AC-11 (GL-VJ-05): An unknown outcome (timeout) marks the operation unknown and never retries blindly; the next attempt searches Xero first.
- AC-12 (GL-VJ-06, changed 8 December 2026): Mark as Invoiced processes each selected job independently and marks every completed job Invoiced. Xero is read first: a sent invoice is linked and noted as before. A job with no invoice, a draft, an ambiguous match, or that Xero cannot check is marked Invoiced manually: any linked invoice is kept, the mark is audited with user and time, and later automatic checks leave the job alone until a person unlinks, links or reopens it. The vWork note names a linked live invoice, or otherwise reads "invoiced - marked as invoiced in the dashboard". A job that is not completed, deleted or No invoice needed is not marked. A repeat adds no second note.
- AC-13 (GL-VJ-06): The summary reports selected, updated, already invoiced, needs review and failed (with reasons); every result is audited with user, time and result.
- AC-14 (GL-VJ-06): A failed note update can be retried and never recreates or re-links the invoice.
- AC-15 (GL-VJ-07): The Invoices list and detail show the linked job and quote with navigation; unrelated invoices are unchanged.
- AC-16 (GL-VJ-07): A voided, deleted or wrongly linked invoice flags the job Needs Review and leaves the vWork status unchanged.
- AC-17 (GL-VJ-09): A webhook without a valid signature is rejected and nothing is stored; a valid duplicate returns 200 and is processed once; an older event never overwrites a newer read.
- AC-18 (security): Every vWork Jobs endpoint checks role and entity; a user cannot read or act on another entity's job or invoice; Standard users cannot invoice.
- AC-19 (GL-VJ-10): When a linked Xero quote number exists, job reservation, duplicate lookup and vWork creation use that number as the vWork reference/`third_party_id`; when the quote number is unavailable, they use the supplied reference.

## Confirmed decisions
- One quote and one invoice per job for this scope (human, 2 December 2026).
- Draft invoice creation is never automatic (human, 2 December 2026). Superseded by GL-VJ-12 (human, 8 December 2026): quote-linked jobs are created automatically when the organisation setting is on; see docs/specs/GL-VJ-12-auto-draft-invoice.md.
- Note updates use a supported vWork API mechanism and are off by default until verified on Test (plan approved 2 December 2026).
- Mark as Invoiced always marks a completed job Invoiced, whatever Xero shows, and posts a generic vWork note when no invoice can be named (human, 8 December 2026; supersedes the original AC-12).
- Removing the invoice stages from work items also removes the Chase payment and Await payment work-item actions and the Director Overview invoice cycle-time metrics that depended on them (plan approved 2 December 2026).

## Out of scope
- Attaching the vWork job report to the Xero invoice (vWork documents no job-report API).
- Xero webhooks, invoice approval or sending, quote status writes, and payment chasing.
- Multiple quotes or invoices per job.

## Open questions
- None blocking. Provider behaviour that needs verification on Test is listed in the spike notes.

## External dependencies needing a spike
| Capability | Spike note (docs/spikes/) | Status |
|---|---|---|
| vWork webhooks and signature | [gl-vwork-webhooks.md](../spikes/gl-vwork-webhooks.md) | partial (documentation only) |
| vWork job note update and read-back | [gl-vwork-job-notes.md](../spikes/gl-vwork-job-notes.md) | partial (documentation only) |
| Xero draft invoice write, quote status after invoicing, contact search | [gl-xero-invoice-write.md](../spikes/gl-xero-invoice-write.md) | partial (documentation only) |

## Test plan
| Acceptance criterion | Named test | Level |
|---|---|---|
| AC-1 | `VworkJobsSchemaTest` | integration (CI only) |
| AC-2 | `StageMachineTest.glvj02_*`, `VworkOperationCompletionTest` | unit |
| AC-3 | `JobDetail.test.tsx` GL-VJ-02 | unit |
| AC-4, AC-5, AC-6, AC-7 | `CompletedJobWorkflowTest`, `VworkJobIngestTest` | unit |
| AC-8 to AC-11 | `VworkJobInvoiceServiceTest`, `XeroInvoiceGatewayTest` | unit |
| AC-12 to AC-14 | `MarkInvoicedServiceTest`, `VworkJobNoteServiceTest`, `VworkJobs.test.tsx` | unit |
| AC-15 | `InvoiceServiceLinkedJobTest`, `InvoiceList.test.tsx` | unit |
| AC-16 | `CompletedJobWorkflowTest.glvj07_*` | unit |
| AC-17 | `VworkWebhookVerifierTest`, `VworkWebhookControllerTest`, `VworkWebhookProcessorTest` | unit |
| AC-18 | `VworkJobsEndpointTest` | unit |
| AC-19 | `CreateJobServiceTest.glVj10_*` | unit |
