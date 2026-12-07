# GL-VJ job sheet recreation plan

Goal: Finance users can queue a job sheet for a linked invoice and recreate a previously attached dashboard job sheet. Preserve tenant, group, invoice and role checks and reconcile uncertain writes before any further upload.

1. Extend delivery tests for replacement, uncertain results and unrelated same-name attachments; run them red. Extend repository tests for queueing missing and attached records, concurrency and entity isolation.
2. Adapt JobSheetRepository and JobSheetDelivery, using the existing retry endpoint and queue, preserving the stored attachment identity and upload fingerprint. Never overwrite an unknown attachment.
3. Add the create and recreate actions to VworkJobPanel with busy and progress states; test both and role restrictions.
4. Amend GL-VJ-job-sheet spec. Run targeted backend/frontend tests, contract checks, lint, typecheck and builds. Record unavailable integration, browser and provider verification. Review diff and open PR against main.

Review focus: cross-entity requests, replaced invoice link, duplicate clicks and worker races, uncertain uploads, conflicting filenames, rate limiting and no new invoice creation.

## Additional database contract for human review

The existing constraint requires `attachment_id` to be null unless status is ATTACHED. To preserve the confirmed identity while a replacement is queued, add nullable UUID `replacement_attachment_id` to `public.vwork_job_sheets` in a new forward-only migration. Copy the confirmed ID into this column when an attached row is queued, set `attachment_id` to null, and use the new column to verify the replacement target. Clear the replacement ID when the new attachment is confirmed. Keep the existing constraint, RLS and grants; do not drop or rewrite existing data. Exercise the transition and rollback on disposable PostgreSQL in CI. Reverting the application leaves the unused additive column in place.

## Approved API contract update

Use a separate `POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/job-sheet` with `{invoiceId, action}` where action is CREATE or RECREATE. CREATE requires no existing delivery; RECREATE requires an attached delivery for the same linked invoice. The existing retry endpoint remains restricted to FAILED and UNKNOWN. Recreate requires a confirmation in the panel. A reconciliation that cannot identify the new bytes remains UNKNOWN, tells staff to check Xero, and never blindly overwrites.
