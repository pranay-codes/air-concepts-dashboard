# vWork Creation Recovery Implementation Plan

> **For agentic workers:** Use superpowers:executing-plans for inline execution. Steps use checkbox syntax for tracking.

**Goal:** Give users a clear, safe result and recovery path for vWork job creation.

**Architecture:** Keep the existing persisted operation and group-scoped linking. Distinguish evidence-backed rejection from uncertain writes and reconcile by the saved reference without enabling an unverified negative lookup. Refresh the detail view when an attempt changes state.

**Tech Stack:** Java 25, Spring Boot, PostgreSQL, React, TypeScript, JUnit, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-01-vwork-creation-recovery-design.md`; existing `docs/specs/GL-status-tracking.md` and `docs/specs/GL-vwork-template-selection.md`.

## Global constraints

- No live provider writes or hosted database access; synthetic provider tests only.
- Keep uncertain writes pending; do not enable negative live reconciliation without provider evidence.
- Preserve entity ownership, role, connection revision, price and template checks; do not expose credentials or raw provider payloads.
- Do not classify a response as confirmed no-write without evidence that the specific response proves it.

## Review focus

- Lost write response: remain pending and never send a second write automatically.
- Created job followed by local failure: recover a verified positive match without duplicating it.
- A negative or ambiguous unverified lookup: remain pending.
- Cross-entity or connection changes: do not link a job.
- Error or late refresh while editing: retain user inputs and avoid stale entity data.

### Task 1: Provider evidence and outcome classification

**Files:** `docs/spikes/gl-vwork-job-create.md`, `backend/src/main/java/com/airconcepts/dashboard/vwork/VworkLiveClient.java`, `backend/src/main/java/com/airconcepts/dashboard/workitems/operations/CreateJobService.java`, corresponding adapter and `CreateJobServiceTest` tests.

- [ ] Investigate official creation and read contracts and document exactly which outcomes prove no write; record account-specific unknowns and sanitised Test evidence if available.
- [ ] Add focused failing tests for each evidence-backed rejection and for timeouts, malformed success responses and local completion errors remaining unknown.
- [ ] Implement only classifications supported by evidence, preserve safe diagnostic codes, and run targeted backend tests.

### Task 2: Safe reconciliation

**Files:** `VworkOperationReconciler.java`, `VworkOperationLookupCommit.java`, `VworkOperationReconcilerTest.java`, `VworkOperationLookupCommitTest.java`, `VworkOperationCompletionTest.java`.

- [ ] Write failing tests for verified positive matches, wrong entity, changed connection, ambiguous matches and unverified negatives.
- [ ] Implement evidence-backed positive reconciliation; retain a hold for negative results until negative semantics are verified. Recheck roles, connection revision, operation and group ownership at commit.
- [ ] Run targeted backend tests and verify no additional write occurs during reconciliation.

### Task 3: Detail and form recovery

**Files:** `frontend/src/workitems/JobDetail.tsx`, `CreateJobForm.tsx`, `stageText.ts`, relevant tests and API error mappings if needed.

- [ ] Write failing component tests for actionable outcome messages, duplicate reference explanation, refreshed state after an attempt, preserved form data and entity changes.
- [ ] Implement accessible feedback and refresh without discarding editable fields or exposing provider responses.
- [ ] Run component tests, frontend lint, typecheck and build.

### Task 4: Verification and PR

- [ ] Run backend tests and frontend tests; regenerate the contract if the public API changes and run `npm run api:check`.
- [ ] Review diff for provider write safety, entity isolation, secrets and weakened tests; document checks and account-specific limitations.
- [ ] Commit scoped changes, push the branch and open a PR against `main`; report CI and independent review status.
