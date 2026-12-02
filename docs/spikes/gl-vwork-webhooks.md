# Spike: vWork webhooks, signature and delivery behaviour

## Question
- Can the dashboard receive vWork job events securely, and what must it assume about delivery?

## Method
- Read https://apidocs.vworkapp.com/v5-templated-jobs/section/webhooks on 2 December 2026. No vWork Test account was available, so nothing was observed against a live account.

## Findings
Confirmed by documentation:
- Webhooks are configured in the vWork admin section (`https://go.vworkapp.com/html_client/admin/webhooks`), not by API. The endpoint URL, JSON or XML format and the events are chosen there. The endpoint needs TLS.
- Events: Job Created, Assigned, Unassigned, Reassigned, Declined, Accepted, Rescheduled, Started, Completed, Deleted, Paused, Unpaused; Step Completed, Step Uncompleted; Custom Field Updated; Invoice Updated; User Created, Updated, Deleted; Proof of Delivery Created, Deleted.
- Envelope fields: `transaction_id`, `event_type`, `event_time`, `resource`, `resource_id`, `account_id`. Optional: `resource_third_party_id`, `request_user_*`, `data_*`. For Step, Custom Field and POD events the job ID is `data_job_id` (JSON examples nest it as `data.job_id`).
- Signature: header `X-Vwork-Webhook-Signature-Hmac-Sha-256`, HMAC-SHA-256, hex digest, keyed with the vWork API key, over the request body with line breaks and whitespace removed (body should be ASCII). Test vector from the docs: key `123`, body `<job><name>test</name></job>`, digest `7643b9dbcab60ae6ae32e5683e1fae1db105bd31f1f0b5d51e5b773235359ff0`. Checking the header is optional for vWork; it is mandatory for this dashboard.
- vWork expects HTTP 200. A non-200 response or an unreachable endpoint discards the event. No retry is documented. Delivery is not guaranteed and vWork recommends an hourly or daily poll to backfill.
- Callbacks are sent in creation order, but events produced by one action can arrive in any order.

Not confirmed (account-specific, recorded as unverified):
- The exact `event_type` strings other than `job_created` and `step_completed`.
- Whether the body is signed raw or whitespace-stripped (the verifier accepts either).
- Content-Type, timeouts, source IP ranges, and the flat versus nested field naming in real payloads (the parser accepts both).
- Whether enabling the new webhooks also leaves legacy webhooks running (support must disable legacy ones).

## Decision
- Partial. Implemented: signature check on raw and stripped body, idempotent inbox, payload used only to find the job ID, then a fresh read (payloads are never trusted). Reconciliation polling stays as the backstop for missed events.
- Verify on Test: event strings, signing form, and that a Job Completed event produces a row on the vWork Jobs page.

## Date
- 2026-12-02

## Evidence
- https://apidocs.vworkapp.com/v5-templated-jobs/section/webhooks (read 2026-12-02).
