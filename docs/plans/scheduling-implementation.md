# Scheduling implementation plan

Source: `docs/specs/scheduling-requirements.md` (FR-01–10, AC-01–23).

## Prompt contract and Definition of Done

Implement a unified, local-first employee calendar and quote preparation workflow using Spring/JDBC, React and the existing authenticated workspace. Preserve existing jobs, quotes, invoices, entity access and unrelated work. No hosted database access, production provider mutations, deployment, email delivery or billing side effects. Success means traceable acceptance evidence, passing relevant checks, reviewed changes and an open PR against main. Explicitly identify provider-dependent acceptance criteria that cannot be met safely; never report a local save as vWork confirmation.

## Evidence and integration boundary

Current main is `b9bb88a`. Staff users are global employee identities; EntityService authorises all active roles for all unarchived entities (there is currently no per-user entity ACL). Reuse that service and connected-entity mappings rather than inventing a second ACL. My Work currently contains quote follow-up and invoicing queues, not a generic task engine. Add a separate quote-preparation queue to that page; do not fabricate commercial work items.

vWork's published API documents one current worker/start/duration and explicitly says API creation of additional workers is unsupported. Multiple visits and safe child-job billing semantics are unverified. Keep operational entries locally with a durable Failed capability exception. Do not implement unsupported outbound writes or pretend periodic reconciliation can represent multiple entries. See `docs/spikes/scheduling-vwork.md`. This is the FR-09 feasibility exception, not a replacement requirement.

## Implementation sequence

1. Add domain tests first: interval boundaries, concurrent conflict acknowledgement, role/assignment/past restrictions, Auckland DST and workflow authorisation. Implement `scheduling/SchedulePolicy`, DTOs and validation.
2. Add forward-only migration for entries, global staff assignments, quote preparation tasks and append-only lifecycle audit events. Composite entity/job/quote references, RLS and service-role-only grants. No deployment-time imports or external writes.
3. Implement transactional `ScheduleRepository` / `ScheduleService` and `web/SchedulingController`. Serialise scheduling mutations with a transaction advisory lock, use optimistic versions, persist request UUIDs, and require acknowledgement of the exact current conflict fingerprint. Bounded range/calendar and paginated local job/quote/customer searches; reuse EntityService and Xero tenant provenance.
4. Implement quote completion/link/cancellation in the same transaction as My Work task changes. Separate workflow permissions from historic editing. Retain terminal history; reject reopening/relinking.
5. Implement lazy scheduling route, Day workforce timeline, Week and Month calendars, filters, local job queue, form and drag/drop with shared-entry movement and explicit confirmation. Use the existing tokens, feedback, request cancellation and dirty-navigation protection. Use native controls, no new calendar dependency.
6. Add quote preparation section to My Work with scheduling detail navigation. Generate OpenAPI snapshot and frontend types together using existing scripts.
7. Add service/API/component/Chromium and disposable-PostgreSQL tests. Run relevant regression suites, lint, typecheck, build, API check and CI. Document acceptance evidence, unverified provider capabilities, deployment and rollback. Review the complete diff, commit only scoped files, push and open PR; monitor final CI results.

## Review focus

- Concurrent overlap changes require a new acknowledgement; no stale conflict approvals.
- Standard users cannot change shared entries, historical schedules or assign others through an edit.
- Quote/task completion is transactional and idempotent, and tenant remaps cannot link an old quote.
- An operation entry cannot mutate the operational job or billing lifecycle.
- Ambiguous/nonexistent Auckland wall times require an explicit valid offset; calendar days use business-zone boundaries.

## Validation commands

Backend: `./mvnw -q -B verify` in CI; focused policy/service/controller tests locally. Disposable PostgreSQL coverage belongs in integration tests. Frontend: `npm run lint --silent`, `npm run typecheck --silent`, `npm test --silent`, `npm run build --silent`, `npm run api:check`, targeted `npm run e2e`. Record actual results in `docs/requirements/scheduling-coverage.md`.

## Final spec audit contract

The user requested a fresh final specification audit after the initial green PR. Recheck every FR/AC against actual code, with the one-worker amendment and explicit provider gate. Done means confirmed local defects have regression coverage, fixes and a green exact-head CI run; remaining provider/account and manual acceptance gaps are reported honestly. No provider/hosted database access or billing changes.

Confirmed audit fixes: preserve unchanged endpoint precision in `frontend/src/scheduling/ScheduleForm.tsx` / calendar helpers; allow retained inactive assignees on management historical edits while rejecting newly assigned inactive staff in `ScheduleService` / `ScheduleRepository`; expose existing operational job metadata in the schedule detail DTO and form; reject a mutation if its context locking query discovers a concurrent archive/disconnection. Tests: form save and operational detail component tests, policy/service and disposable-PostgreSQL allocation/race tests. Regenerate the API snapshot/types for the metadata addition. Continue independent review of remaining requirements and record its results in the acceptance ledger.

## Optional Xero contact link contract

Goal: optional same-entity Xero contact links populate scheduling address/contact fields, as requested by the human on 10 December. Reuse XeroContactClient.search/detail, existing server-side OAuth entity routing and contact-read scope checks. Keep calendar/detail reads local, preserve editable copied values, use physical/postal labels, and keep operational job/billing identity intact. No provider mutations, hosted database access or new dependencies. Failure modes: stale contact searches/entity changes, wrong-entity references, tenant remaps during provider reads/save, lost provider responses and missing physical addresses.

Files: add `ScheduleContactService`/`ScheduleContactRepository` and small typed DTOs; new additive migration `20261210020000_scheduling_xero_contacts.sql` for verified contact snapshots and optional composite links from schedule_entries; extend SchedulingController, ScheduleDraft/Entry and ScheduleRepository/Service; add a debounced accessible contact picker and populate editable schedule details in ScheduleForm; regenerate OpenAPI/types; update architecture and coverage. Contact search is explicit, limited to 20 matching results with a narrow-search message; resolving a selection reads its current typed addresses and caches it transactionally after rechecking the connection. Save accepts only a contact ID and validates it against verified current-tenant local data; tenant IDs never come from the client.

Definition of Done: regression/unit/database/browser coverage for copy/edit/reopen/unlink, missing STREET address, stale/entity-switched responses and cross-entity/tenant rejection; existing role/history/conflict/billing tests remain green; local checks and all exact-head PR CI pass. Independent review and PR #146 description/acceptance evidence updated. The existing vWork independent-period blocker is unchanged.
