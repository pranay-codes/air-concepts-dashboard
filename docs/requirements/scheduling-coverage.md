# Scheduling acceptance and verification

Baseline: [requirements](../specs/scheduling-requirements.md), including the 10 December amendment: one worker per operational job, unchanged across all its periods. Technical decisions and provider gates: [architecture](../scheduling.md), [vWork spike](../spikes/scheduling-vwork.md), [implementation plan](../plans/scheduling-implementation.md).

| Criterion | Implementation / verification | Boundary |
| --- | --- | --- |
| AC-01 | Local bounded calendar API, Week default, hourly Day and Month; component and five responsive Chromium scenarios | Synthetic browser boundary; hosted Test acceptance separate |
| AC-02 | Entity/employee/type filters; neutral filtered commitments; backend ignores filters for overlaps | Existing EntityService grants active roles access to all active entities; archived/disconnected conflicts mask details |
| AC-03 | One appointment and distinct staff associations; two-employee browser save; persistence test checks two assignments | No vWork code called |
| AC-04 | Transactional completion and one unique preparation task; service and persistence duplicate-completion tests | Real database proof runs in CI |
| AC-05 | Current-tenant, same-entity local quote check; atomic quote/task completion; wrong-entity tests | Xero quote creation stays in existing business workflow |
| AC-06 | Three periods reference one existing job and the same single worker; persistence test | External multi-period representation blocked by FR-09; multi-worker expectation superseded |
| AC-07 | Existing active job lookup and composite foreign key; service rejects missing/wrong-entity/terminal job | Existing history may be edited by authorised management |
| AC-08 | Existence-derived Scheduled/Unscheduled choices; persistence test | Historical non-cancelled periods count |
| AC-09 | Soft cancellation, no operational/billing write; task closure and audit retained | Cancelling last period makes an active job Unscheduled |
| AC-10 | Half-open overlaps, all employee allocations and all entities, exact conflict fingerprint, transaction lock; concurrent persistence test and interval unit tests | Archived/disconnected details masked |
| AC-11 | Drag opens explicit form, preserves all assignments, checks permission before opening, no optimistic mutation; browser cancellation test | Day duration dragging and form-based duration equivalent |
| AC-12 | Future creation policy allows employees other than actor; policy test | Existing role and entity checks remain mandatory |
| AC-13 | Persisted sole-assignee, actor identity, old/new start and unchanged assignment checks; pure/service/database tests | Both already-started and historical entries restricted |
| AC-14 | Director/Financial Admin policy permits shared/past edits; transactional lifecycle audit | Terminal appointment reopening/relinking deliberately rejected |
| AC-15 | Responsible-employee workflow policy independent of historical edit policy; persistence lifecycle test | Does not grant time/assignment edit permission |
| AC-16 | Local operational persistence and explicit failed capability status | **Blocked:** immediate supported outbound API representation not established |
| AC-17 | Local entries survive independently of providers; capability error is durable/visible; zero unsupported provider calls | **Blocked:** provider timeout/retry/outcome reconciliation requires a verified adapter |
| AC-18 | Existing vWork/manual/webhook processes preserved | **Blocked:** independent-period import, IDs and deletion semantics not established; no new schedule polling |
| AC-19 | Local concurrent writes use optimistic versions and revalidated conflicts | **Blocked:** bidirectional provider schedule version/conflict handling requires supported representation |
| AC-20 | No schedule service dependency on job creation, invoice or operational completion; persistence test checks no billing operations | **Blocked:** provider child-job completion semantics unverified; no child jobs created |
| AC-21 | Append-only lifecycle hooks, no scheduling email/SMS/push consumer; existing notifications untouched | Code review and local architecture boundary |
| AC-22 | UTC instants, Auckland range boundaries, 23/25-hour days, explicit repeated-hour selection and missing-time rejection | Unit tests for both transitions; real-device/browser baseline broader than local Chromium remains unverified |
| AC-23 | Additive schema, deferred integrity constraints, service-role grants, request hashes and unique task identity; persistence test | **Blocked:** legacy import cannot infer stable workers/visits from names/current start; no automatic import or provider writes on deployment |

## Evidence ledger

- RED: new policy/service/frontend tests initially failed because their modules did not exist; endpoint inactive-role test exposed the missing controller guard, then the guard was added.
- Initial focused backend policy/service suite: 9 passed. Initial frontend scheduling unit/component suite: 5 passed.
- Initial Chromium scheduling suite: 7 passed, including widths 320, 390, 768, 1024 and 1440, two-employee form save and aborted shared-entry drag. Synthetic API fixtures; not real provider/database proof.
- Initial broad frontend run: 326 passed, 26 timed out under concurrent local test load. Reduced-worker rerun is required before completion; no timeouts/assertions weakened.
- Stable final frontend rerun: `npx vitest run --maxWorkers=1 --reporter=dot` — **354/354 passed across 47 files**, including the dirty-workflow regression and conflict-highlighting sweep. Earlier timing failures did not reproduce. No timeouts/assertions changed.
- Full local backend: `./mvnw -q -B verify` — exit 0; 1,092 executed tests, no failures/errors. Docker unavailable: database suites (including SchedulingPersistenceTest) did not execute locally; their zero-test reports are not database proof.
- Latest focused backend: `./mvnw -q -B -Dtest=OpenApiSnapshotTest,SchedulePolicyTest,ScheduleServiceTest,SchedulingEndpointTest,SchedulingPersistenceTest -Dopenapi.update=true test` — exit 0; policy/service/controller/OpenAPI passed; disposable-PostgreSQL test unavailable locally.
- `npm run lint --silent`, `npm run typecheck --silent`, `npm run api:check --silent` — passed. `npm audit --audit-level=high` — zero vulnerabilities.
- Latest `npx playwright test scheduling.spec.ts` — **7/7 passed** against a fresh production build, including all five viewport widths. The screenshot in `docs/images/scheduling-month.png` uses synthetic data. Vite reports an existing main-chunk size warning; the scheduling route is lazy loaded (~7 KB gzip).
- Independent review completed; its dirty-form workflow data-loss finding was reproduced with a failing test and fixed. Reviewer found no remaining actionable findings on read-through. This is an independent agent review, not a separate Claude-tool review.
- Final cache-isolation check: a new failing test reproduced a quote-preparation task remaining visible after its entity was removed from authorised scope. PreparationWork now keys reads by the authorised entity set, masks removed entities immediately and propagates access failures. `npx vitest run src/scheduling --maxWorkers=1 --reporter=dot` — **8/8 passed across 4 files**; typecheck passed after the fix.
- Initial full Linux browser CI: 87/88 passed; the shared-entry drag gesture failed to open its form. The native test now asserts that both rows are in the viewport and makes two pointer moves over the target, following Playwright's dragover guidance. No DOM event simulation, retries, timeout increases or weaker assertions were introduced. The updated local scheduling browser suite passed **7/7**; final full Linux results are tracked by the PR.
- PR #146 tracks final CI results for the exact pushed commit. Its frontend job and clean-database migration/seed/schema validation have already passed; full backend disposable-PostgreSQL and browser results are mandatory before handoff. Hosted Test acceptance and provider verification remain separate gates.

## Decisions and deployment constraints

- Preserve the agreed local multi-period model. No sequential overwrites of the remote job's single schedule and no new child/billable jobs. Provider-gated functionality remains explicitly blocked.
- A cancelled preparation task is closed, never deleted. No unusual reopening/relinking is introduced. Existing Xero quotes remain untouched.
- No new calendar dependency: semantic tables/native controls, keyboard form equivalents and responsive containment reuse the existing stack.
- No production/provider/hosted-database mutations or deployments were performed. Database tests target disposable PostgreSQL in CI when local Docker is unavailable.
- Migration is additive with no destructive statements. Application rollback leaves scheduling/task/audit tables intact. Wider PR size is necessary for the requested end-to-end feature and generated API contracts; no unrelated work is included.
- Manual screen-reader, real-device browser compatibility, field performance and human Test acceptance are not claimed by automated synthetic checks. Provider account configuration remains unverified.

## Final specification audit

A fresh independent read-only audit compared all FR-01–10 and AC-01–23 to source at `5f131a6`, rather than accepting the green tests or this ledger as proof. It identified four local P2 defects, now corrected with regression coverage:

1. Notes-only edits reconstructed timestamps to minute precision. Unchanged endpoints now retain their original seconds/milliseconds, and the correct second occurrence at the autumn transition remains selected. Explicit time edits still use the user's selected Auckland offset.
2. The active-staff rule rejected unchanged inactive assignees on historical management edits. Existing inactive allocations may now be retained on historical management edits; new inactive assignments and moving those allocations into the future are rejected.
3. Operational details omitted available job customer, description and execution status. The DTO/form now display those mirror values separately from commitment status. The later contact-link amendment adds manual/Xero-assisted site/contact fields independently of the job mirror.
4. The context-lock query ignored an empty result after a concurrent archive/disconnect. Every mutation now requires a successfully locked connected context; a deterministic disposable-PostgreSQL test archives the entity on an independent connection between access validation and lock acquisition and verifies that no entry is saved.

Focused backend policy/service/controller/OpenAPI tests pass locally. The additional database tests run in CI, since local Docker is unavailable. Updated frontend scheduling tests pass **11/11**, covering timestamp precision, autumn offset preservation and operational metadata. Expanded Chromium scheduling journeys pass **13/13**, including visit completion → My Work → quote link, operational add/edit/cancel, explicit conflict acknowledgement, successful shared-entry drag, native duration resize and Standard User shared-entry restrictions/future creation. No assertions or timeouts were weakened.

The only OpenAPI change in this audit is the additive `ScheduleEntry.jobStatus` response property; generated types were regenerated. No migration or billing/integration mutation was introduced by these corrections. Exact-head full CI evidence is maintained in PR #146.

**Full specification compliance is not claimed:** FR-09 and the external parts of AC-06/16–20/23 remain blocked by the documented provider/account representation gate. In particular, additive/RLS tests do not prove historical import idempotency, and local no-billing tests do not prove provider child-job completion behaviour. The one-worker amendment is enforced; it does not resolve independent-period API support. Hosted Test acceptance and broader manual/device/accessibility/performance verification remain outstanding.

## Optional Xero contact amendment

Both kinds of scheduled item support an optional current-entity Xero contact link for address/contact details. Typed STREET/POBOX handling, manual address edits, saved snapshots and unlink-with-retained-values are documented in the architecture. New `ScheduleContactServiceTest` cases cover missing physical address, connection remap during reads and denied/inactive users; endpoint tests cover authentication, role, no-store and safe response fields. `SchedulingPersistenceTest.scheduleContact_linksAreEntityTenantScopedAndDoNotOverwriteScheduleSnapshots` checks composite provenance, tenant remaps, copied snapshot retention, unlink and browser grants. Picker component tests cover selection and ignored stale entity responses. Chromium verifies contact selection, copied physical/contact values, editable site, save/reopen and unlink. The previous provider-period blocker is unchanged. Exact-head validation results follow in the PR.

Local amendment validation: focused backend policy/service/contact/endpoint/OpenAPI checks **17/17 passed**, scheduling frontend tests **13/13 passed**, full scheduling Chromium suite **14/14 passed**, lint/typecheck/API check passed. The contact journey additionally checks 390px form containment and operational contact linking preserves the existing job customer/identity. Contact resolution disables conflicting edits/workflow actions until it finishes or the form closes. The synthetic [contact form screenshot](../images/scheduling-contact.png) shows copied contact details and an edited visit address. Independent review found no remaining actionable findings. Disposable-database tests are compiled locally and must execute in CI because local Docker is unavailable; no hosted database or provider account was used.

Full local backend `./mvnw -q -B verify` passed after the amendment: **1,097 executed tests, zero failures/errors**. Container-backed suites do not execute locally; the final pushed head must also pass database/migration and full frontend/browser CI before handoff.
