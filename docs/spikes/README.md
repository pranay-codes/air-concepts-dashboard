# Spikes

- Nothing counts as implemented or available until its note confirms it (AGENTS.md §2).
- Copy [TEMPLATE.md](TEMPLATE.md), or use the `spike` skill.
- Name notes `docs/spikes/<short-question>.md` and link them below.
- Status: not started | in progress | confirmed | not confirmed | partial.

## Open spikes

- Xero quote creation history: [sr-xero-quote-history.md](sr-xero-quote-history.md) ? partial (documentation only).
Scheduling dispatch and invoice identity: [evidence](scheduling-dispatch-and-reference.md) (partial).

Scheduling worker/period API feasibility: [scheduling-vwork.md](scheduling-vwork.md) — partial (published API inspected; independent periods/account configuration unverified).
| Question | Status | Note |
|---|---|---|
| Create a Xero contact from a service request (`PUT /Contacts`) | partial (documentation only; implemented, disabled by flag) | [sr-xero-contact-create.md](sr-xero-contact-create.md) |
| Xero contact deep link and new-quote link | partial (documentation only; contact link only, no new-quote URL found) | [sr-xero-contact-deeplink.md](sr-xero-contact-deeplink.md) |
| Green-line vWork API and template identity | partial (documentation only) | [gl-vwork-api.md](gl-vwork-api.md) |
| Green-line vWork template listing and group on creation | partial (documentation only) | [gl-vwork-template-list.md](gl-vwork-template-list.md) |
| Green-line vWork job creation from accepted quotes, price-free templates and third-party ID | partial (implemented, disabled by flag; documentation only) | [gl-vwork-job-create.md](gl-vwork-job-create.md) |
| Green-line Xero quote and contact reads | partial (documentation only) | [gl-xero-quotes-contacts.md](gl-xero-quotes-contacts.md) |
| Green-line Xero invoice writes and attachments | partial (documentation only) | [gl-xero-invoice-write.md](gl-xero-invoice-write.md) |
| vWork webhooks: signature, events and delivery guarantees | partial (documentation only) | [gl-vwork-webhooks.md](gl-vwork-webhooks.md) |
| vWork job note append (`PUT /v5/jobs/{id}.xml` with a `notes` array) | partial (documentation only; implemented, disabled by flag) | [gl-vwork-job-notes.md](gl-vwork-job-notes.md) |
| Xero changed-since reads of invoices and quotes | partial (documentation only) | [gl-xero-incremental-reads.md](gl-xero-incremental-reads.md) |
| vWork job sheet data, binary media and Xero invoice attachments | partial (documentation only) | [gl-vwork-job-sheet.md](gl-vwork-job-sheet.md) |
| Xero quote send and invoice recipient override | not started | |
| Xero API tier and limits for three organisations | not started | |
| Supabase email passcode login with a 6-digit code, single use and 10-minute expiry | not started | |
| Java 25 on ARM64 with 2 GiB memory | not started | |
| springdoc-openapi compatibility with the chosen Spring Boot version | not started | |
| CI-002: arm64 build on GitHub-hosted runner in private repo | partial | [ci-002-arm64-runner.md](ci-002-arm64-runner.md) |
| CI-002: SSM Run Command reaches Test host with the approved template | partial | [ci-002-ssm-run-command.md](ci-002-ssm-run-command.md) |
| CI-002: official Temurin 25 arm64 image and digest | confirmed | [ci-002-temurin-25-arm64.md](ci-002-temurin-25-arm64.md) |
| CI-002: official Caddy image arm64 manifest and digest | confirmed | [ci-002-caddy-arm64.md](ci-002-caddy-arm64.md) |
| UC4 S1: `ExpectedPaymentDate` / `PlannedPaymentDate` in `GET /Invoices` list responses with `summaryOnly` | partial | [uc4-xero-forecast-fields.md](uc4-xero-forecast-fields.md) |
| UC4 S2: `If-Modified-Since` sees payments, credits and PAID/VOIDED transitions | not confirmed (settlement re-read is mandatory) | [uc4-xero-forecast-fields.md](uc4-xero-forecast-fields.md) |
| UC4 S3: statuses that can be outstanding (`AUTHORISED and AmountDue > 0`) | confirmed (docs) | [uc4-xero-forecast-fields.md](uc4-xero-forecast-fields.md) |
| UC4 S4: writing `ExpectedPaymentDate` back to Xero — scope, endpoint, idempotency | partial (deferred, not in first delivery) | [uc4-xero-expected-date-writeback.md](uc4-xero-expected-date-writeback.md) |
| UC4 S5: Apache POI populates, preserves and evaluates the client's forecast template | confirmed | [uc4-poi-template.md](uc4-poi-template.md) |
| UC4 S6: Xero rate limits for a daily full-outstanding sync across N organisations | partial | [uc4-xero-rate-limits.md](uc4-xero-rate-limits.md) |
| DEF-003: create a draft quote with no line items | partial (empty draft rejected by Xero on Test; corrected payload awaits UAT) | [def-003-xero-draft-quote.md](def-003-xero-draft-quote.md) |
| FR-01/02: draft Xero invoice with a description-only line | partial (documentation only; confirm on Test) | [fr-01-02-xero-unpriced-invoice-line.md](fr-01-02-xero-unpriced-invoice-line.md) |
| DEF-006: list the vWork workers a job can be assigned to | partial (documentation only; confirm on Test) | [vwork-worker-list.md](vwork-worker-list.md) |
