# Automated vWork job sheet attachments

Approved on 7 December 2026. Scope: a dashboard-initiated Xero draft for a completed vWork job, including a recovered creation attempt when the invoice ID from the creation response was saved. An existing invoice found on the initial lookup or linked manually does not automatically trigger a job sheet. On 8 December 2026 the human approved a manual create action for linked invoices and recreation of a previously attached dashboard job sheet.

## Prompt contract

- Confirm and persist the invoice before attachment delivery. Queue delivery in the confirmation transaction. Generation, upload and retries run on the existing API host outside the invoice request.
- Use a fresh vWork read, validate group ownership, and render recorded fields and media dynamically using the supplied job sheet for layout. Keep PDF and images in bounded memory and show a failure if recorded media cannot be read.
- Persist the entity, invoice, tenant, delivery outcome and safe diagnostics. Retry only delivery. Reconcile an uncertain write by deterministic filename before uploading again. Keep PDFs internal to Xero.
- Expose delivery state and retry to Finance Admins and Directors in the job panel. A reconnect with attachment-write permission may be needed for existing connections.

## Report layout

Use the supplied vWork print layout for the letterhead, boxed actual and planned timings, two-column Details grid, Steps and Proof of delivery. Render custom fields in template order, including empty fields. Keep recorded job information that has no corresponding slot in an additional information panel.

## Operations

The job panel reports queued delivery, confirmed attachment, failure, or an upload awaiting reconciliation. Finance staff can retry delivery without submitting another invoice. Retry honours a provider rate-limit delay. The worker checks the invoice's current link, Xero tenant, and vWork job group before sending any file. The worker retains file size and SHA-256 to reconcile a lost upload response. It checks the actual content before accepting a same-name file. Photo and PDF content stays in memory and is excluded from diagnostic bodies.

New Xero consent requests attachment-write access by default. Existing grants can require a Director to reconnect the affected organisation. The worker uses the dashboard's existing jobs scheduler configuration. Rollback leaves the additive queue table and already-uploaded files in place. No data migration or destructive SQL is required.

vWork's public API provides location text and coordinates, so the report includes those when recorded. A provider basemap and original vWork report PDF are unavailable through the documented API. An unsupported or unreadable recorded media file stops delivery with an error. Existing source jobs and invoices are never changed by delivery.

## Definition of done

A confirmed draft triggers one verified PDF on the same invoice and tenant. Partial failures preserve the invoice and allow attachment-only retry. Tests cover extraction, embedded images, missing values, size, failure and reconciliation. GitHub CI is green and Xero Demo verifies upload and readability. Provider acceptance follows controlled verification when credentials are available.

## Manual create and recreation

Finance Admins and Directors can queue a job sheet for a linked invoice with no delivery record, or recreate a confirmed dashboard attachment. The worker only replaces the recorded attachment ID using its provider-reported filename; an unrelated same-name attachment is a conflict. Duplicate requests do not interrupt an in-progress operation. Unknown uploads are reconciled by content before any retry. The existing status and rate-limit handling remain in force.

The additive `replacement_attachment_id` queue column retains the previously confirmed attachment while recreation is pending. Rollback leaves this nullable column in place.

The create/recreate API takes the intended action and the linked invoice ID the user saw. Create requires no existing delivery; recreate requires a confirmed attached delivery. Retry accepts only failed or unknown deliveries, so a stale retry cannot replace an attachment. Confirm replacement in the job panel. If an uncertain upload matches the new content, confirm it; if Xero still returns the recorded previous attachment, retry replacement only after checking its identity. An unrelated same-name file remains blocked.
