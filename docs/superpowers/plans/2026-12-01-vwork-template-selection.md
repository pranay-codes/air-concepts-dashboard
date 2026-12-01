# vWork template selection implementation plan

**Goal:** Select a saved vWork template before entering job details and create the job with the entity's group.

**Spec:** `docs/specs/GL-vwork-template-selection.md` (approved 1 December 2026).

**Constraints:** No live provider writes or deployment. Preserve entity isolation, price controls and uncertain-outcome handling. The connection and group mapping must be rechecked around external operations. No local PostgreSQL for the quote-to-invoice flow.

1. **Provider adapter:** Extend `VworkClient`, `VworkLiveClient` and `MockVworkClient` with paged template listing and group-aware creation. Test pagination, duplicates, malformed responses, rate limits, XML escaping and group payload with synthetic transports.
2. **Authorised picker API:** Add a work-item scoped controller/service using `VworkJobDraftContext` and `VworkConnectionService`; recheck role, entity, item and connection after reading. Cover denied access, stale connections, empty lists and provider failures. Regenerate the OpenAPI snapshot and frontend types.
3. **Safe creation:** Update `CreateJobService`, `VworkJobReservation`, `VworkOperationCompletion` and supporting repositories to validate the selected provider ID, resolve one entity group server-side, and verify returned group ownership before linking. Test cross-entity groups, mapping changes, duplicate references and unknown outcomes.
4. **Template-first UI:** Update `CreateJobForm` and API adapters to load the picker first, require a selection before details, and show recoverable loading, empty and error states. Test selection, retry, entity changes and preserving edits.
5. **Verification:** Run focused backend and frontend tests, lint, typecheck, build and contract checks; record results and remaining CI/provider acceptance. Request independent review and open a PR against main only after the applicable checks.

## Evidence and follow-up

- The human approved the specification and API contract on 1 December 2026.
- `VworkClientTest`, `VworkJobTemplatesServiceTest`, `VworkJobReservationTest`, `VworkOperationCompletionTest`, `CreateJobServiceTest`, `GreenLineMainJourneyTest` and `VworkJobEndpointTest` passed using mocks or synthetic transports.
- Chromium synthetic create-job journeys passed at 390 and 1440 CSS pixels. The initial full frontend suite had two unrelated timeouts; both affected test files passed on an isolated rerun.
- Claude Code independently reviewed the change. It reported no critical or high findings; the template re-selection gap and additional group, payload and rate-limit test gaps were addressed. The review identified provider response format and account-specific template pricing as still unverified.
- No provider account was contacted. Live creation remains gated, PostgreSQL integration runs in CI, and accessibility, performance and Test-environment acceptance remain outstanding.
- The first backend CI run failed because the existing PostgreSQL creation fixture still used template ownership. Its setup now maps a group and exercises group-based reservation and completion; the corrected database test must run in CI.
- The first full Playwright CI run found that the quote-to-invoice synthetic journey still skipped template selection. Its API fixture and steps now include the picker; the updated journey passed locally at 390 and 1440 CSS pixels.
