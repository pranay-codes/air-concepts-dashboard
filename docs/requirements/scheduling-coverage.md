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
- Final build, lint, typecheck, API, broad regression and CI results will be recorded below after completion.

## Decisions and deployment constraints

- Preserve the agreed local multi-period model. No sequential overwrites of the remote job's single schedule and no new child/billable jobs. Provider-gated functionality remains explicitly blocked.
- A cancelled preparation task is closed, never deleted. No unusual reopening/relinking is introduced. Existing Xero quotes remain untouched.
- No new calendar dependency: semantic tables/native controls, keyboard form equivalents and responsive containment reuse the existing stack.
- No production/provider/hosted-database mutations or deployments were performed. Database tests target disposable PostgreSQL in CI when local Docker is unavailable.
- Migration is additive with no destructive statements. Application rollback leaves scheduling/task/audit tables intact. Wider PR size is necessary for the requested end-to-end feature and generated API contracts; no unrelated work is included.
- Manual screen-reader, real-device browser compatibility, field performance and human Test acceptance are not claimed by automated synthetic checks. Provider account configuration remains unverified.
