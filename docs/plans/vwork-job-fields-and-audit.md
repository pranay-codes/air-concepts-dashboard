# vWork job creation and audit diagnostics

## Prompt contract

Goal: select a saved template, populate the standard job fields, create the job through vWork, and show actionable errors. Improve audit diagnostics so the information captured explains requests and provider failures without exposing credentials or customer data.

Constraints: retain server-side entity and group checks, template validation, price controls, and reconciliation of uncertain writes. Do not call a real provider or hosted database during development. Audit only bounded, explicitly safe metadata; do not retain arbitrary provider messages, personally identifying information or financial values.

Failure modes: a failed request must not appear successful; a timeout or uncertain provider outcome must not lead to an automatic duplicate. A missing or malformed audit body must not affect the provider call. Do not infer the address step or overwrite template workflow without a confirmed mapping.

## Evidence and decisions needed

The existing picker precedes the quote-derived form. The current request sends the template and customer identifiers and puts the entered description, contact, phone, address and scope in a note. The vWork templated API creates from a saved template via `POST /v5/jobs/clone.xml`; a 404 in the supplied screenshot does not establish its cause. The provider documents a site address on a named or numbered step and says latitude and longitude should accompany it: https://apidocs.vworkapp.com/v5-templated-jobs/jobs-and-steps. Templates can have different steps, and neither the correct step nor a geocoding source is established by the current specification.

The current audit sanitizer stores XML root type and a limited status, intentionally omitting free text and sensitive values. GET requests have no request body. Omitted, invalid and oversized bodies currently share a null representation.

## Proposed implementation

1. Use the human-approved minimum: customer, contact name and phone, address, and quote-derived description; omit coordinates. The contact street address is offered for user review because the quote model does not provide a distinct job site. Keep template steps inherited; carry the address in the job note until a step mapping is established.
2. Add focused provider adapter, reservation and entity-isolation tests for the supported fields; change `VworkLiveClient`, the creation service and contract only as required. Retain the selected-template picker and preserve input on failure.
3. Extend `ProviderBodySanitizer` and `VworkAuditTransport` to record bounded safe structure and field presence, pagination and known error attributes where safe, with tests for secrets, malformed XML, gzip and size limits.
4. Improve provider error presentation and tests for rejected requests and uncertain outcomes without permitting an unsafe retry. Update generated contracts if changed.
5. Run targeted backend and frontend checks, API contract checks if applicable, and request independent review. Open a PR against main with the exact verification and outstanding provider-account evidence.

## Full payload follow-up requested 1 December 2026

The human requested full request and response payloads. The current database contract rejects bodies over 100,000 characters, and the interceptors omit larger bodies and OAuth bodies. Full capture therefore requires a reviewed forward-only database migration to replace the two size constraints, changes to both capture paths and bounded streaming, and a clear exception for credentials, tokens, OAuth and binary data. Tests must cover complete large XML/JSON payloads, malformed and compressed responses, credential removal, database permissions and audit failures. These payloads will include customer and financial data, unlike the original approved audit spec; access remains restricted and the 30-day default retention remains. A human must approve the migration plan and database contract before implementation under AGENTS.md sections 1 and 5.

Proposed database contract: retain the existing `request_body` and `response_body` text columns and their existing access controls; remove the `provider_api_audit_request_body_check` and `provider_api_audit_response_body_check` length constraints in a new forward-only migration using a short lock timeout. No rows or columns are removed. Provider responses remain subject to the provider client's existing maximum response size; OAuth and binary bodies remain omitted, and secrets are redacted. A bounded audit queue and explicit handling of bodies above the client limit prevent audit capture from exhausting memory or changing provider behaviour. A down migration is not planned; use a compensating migration if a new limit is needed.

## Definition of done

Synthetic tests show the selected template and supported standard fields reaching the documented provider payload, safe diagnostics on both success and failure, clear accessible failure states, retained entity isolation, and no automatic retry after an uncertain result. Backend and frontend checks pass; independent review and CI/Test acceptance are recorded or explicitly identified as outstanding. Actual vWork account behaviour remains unverified until a separately authorised Test-account check.
