# Scheduling dispatch and reference safety

31 December 2026. Partial. Reviewed provider documentation and local code, no customer account operations.

- [vWork Jobs](https://apidocs.vworkapp.com/v5-jobs/jobs-and-workers) and [Jobs schema](https://apidocs.vworkapp.com/_bundle/v5-jobs.json?download) document worker_id, planned_start_at, planned_duration and step locations. Use the existing job update and require confirmation of the worker and start. See [multiple periods](scheduling-vwork.md) for the limits on subworkers. Never broadcast a list as if it assigned everyone.
- [Xero idempotency](https://developer.xero.com/documentation/guides/idempotent-requests/idempotency/) has a short retention window. Retain durable operation reservations, legacy reference searches and confirmed invoice IDs. A shared request number cannot establish invoice identity. Hold unconfirmed writes for review when the unique legacy lookup is empty.
- Test acceptance needs a mapped worker, provider template catalogue and draft-only synthetic Xero organisation. Confirm the actual account returns worker ID and planned start, and accepts unpriced lines. Do not send or approve invoices.
