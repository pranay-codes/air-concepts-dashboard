# Service Request workflow: build plan (one branch, one session, one PR)

## Context
The Financial Admin → Service Manager → technician → quote → job → invoice process has no front door and no shared parent record. Quotes, appointments, vWork jobs and invoices are linked in pairs only, so nothing gives one status, owner or next action per customer request. The gap analysis is `docs/requirements/service-request-workflow-gap-analysis.md` (read it first; this plan implements its Phases 1–4 plus Xero contact creation and a Xero contact link).

## Decisions already made by the human (this session)
- **Packaging:** one branch, one session, stacked conventional commits, one large PR. Human waives the ~900-line PR guideline for this task. Branch `feat/SR-service-request`, cut from `main` (confirm `feat/FR-SCHED-form-redesign` is merged first, or branch from it; this work edits scheduling code).
- **Service Manager (Q1):** amend scheduling policy so the entity's designated Service Manager (`green_line_entity_settings.service_manager_id`) may create, edit, reschedule, cancel and complete/link-quote on any **future** entry in that entity. Past-entry edits stay Director/Financial Admin only. Needs an FR-08 amendment note in the spec.
- **Defaults for open business questions** (to be written into the spec): visit resolved on site / no quote needed → Financial Admin confirms then closes; diagnostics invoiced manually in Xero (no automated link); request auto-closes only when its job's Xero invoice is **paid**, with manual close/reopen for Director and Financial Admin; extra work = new quote and new job; one entity per request; no backfill of existing records; text-only findings; no emails.
- **Scope:** Phases 1–4 of the analysis. Director overview must show **who is assigned to which task**. Add Xero **contact creation** and a **link to the customer's Xero contact page**. Out: vWork scheduling sync, emails, Xero quote creation, photos.
- **Quote link:** documented contact deep link `https://go.xero.com/app/{shortcode}/contacts/contact/{contactId}`. Xero documents no new-quote URL (checked 11 Dec 2026), so the spike tries once to verify one; failing that the contact link ships. Short code is a manually entered per-entity setting (avoids a new Xero scope); read-from-Organisation is deferred to the spike.
- **Contact creation:** on-demand "Create in Xero" button only, off by default behind a flag (`XERO_CONTACT_WRITE_ENABLED`, pattern of `quote-workflow-enabled`), new scope `accounting.contacts` requested only when the flag is on (entities re-consent), search-before-create, idempotency key, reservation row, audit, mock-tested. Enabling on Test requires human verification. Documentation-only evidence: POST /Contacts creates or updates; Idempotency-Key cache lasts 6 minutes, so a reservation row (not the header alone) provides retry safety.

## Process gates still honoured
Spec pack first (human approves it in the PR's first commit), spike notes written by me, contract (migrations + OpenAPI) in an early commit for review, failing tests before each slice's implementation, requirement IDs in test names, cross-review by Codex, CI green. Hosted DB is never touched; CI runs migrations. Docker/PostgreSQL tests are **not run locally** and reported as such.

## Commit sequence (each commit = tests + code for one slice)
1. **docs(SR):** `docs/specs/SR-service-request.md` (IDs SR-FR-01…, SR-INT-01…, acceptance criteria AC-SR-xx, confirmed decisions above), `docs/spikes/sr-xero-contact-create.md`, `docs/spikes/sr-xero-contact-deeplink.md` (documentation-based; account behaviour marked unverified).
2. **feat(SR) contract:** three forward-only migrations + OpenAPI skeleton (below).
3. **S1 core:** derivation, service, repository, API for requests.
4. **S2 scheduling:** SM policy, outcomes/findings, request pre-fill and inheritance.
5. **S3 rules:** expiry/decision/closure, propagation through quote→job→invoice.
6. **S4 Xero contact:** write client + mock, operation reservation, deep link, settings.
7. **S5 frontend:** requests UI, My Work, schedule drawer changes, chips.
8. **S6 director:** overview workload panel, customer history, thresholds.
9. **docs:** `docs/service-requests.md`, update `docs/scheduling.md`, `docs/configuration.md`, `docs/specs/README.md`, traceability.

## Data model (additive, forward-only, RLS on, explicit service_role grants, `set lock_timeout`)
Migration `20261211010000_service_requests.sql`
- `service_requests`: id, entity_id, reference (per-entity, unique), customer_name, contact_details, site_address, issue_description, notes, xero_contact_id + contact_tenant_id (composite FK to `schedule_xero_contacts`, pair check like `schedule_contact_pair`), source, owner_id, status, next_action, attention_codes text[], status_entered_at, close_reason, closing_note, closed_at, created_by, request_hash, created_at, updated_at, version; `unique(entity_id,id)`; `(status='CLOSED')=(close_reason is not null)`.
- `service_request_counters(entity_id pk, last_number)` for references (updated under the existing advisory-lock discipline).
- `service_request_events` (append-only, shape of `schedule_events`).
- `service_request_operations` for Xero contact creation (shape of `vwork_job_operations`: PENDING/SUCCEEDED/UNKNOWN/FAILED, one active, one success, fingerprint, no payloads).
- Nullable `service_request_id` + composite `(entity_id, service_request_id)` FK on `schedule_entries`, `work_items`, `vwork_jobs`, with partial indexes.

Migration `20261211020000_service_request_assessment.sql`
- `schedule_entries.outcome` (QUOTE_NEEDED, RESOLVED_ON_SITE, NO_QUOTE_NEEDED, FURTHER_VISIT, CUSTOMER_DECLINED), `findings text ≤ 4000`, `chargeable boolean`.
- Add status `COMPLETED` for non-quote outcomes; replace the status check and the `(status='QUOTED')=(quote_item_id is not null)` check (find unnamed constraints via a `DO` block on `pg_get_constraintdef`; precedent: stage-check replacement in `20261124010000`). Operational entries keep SCHEDULED/CANCELLED only.
- Replace `work_items_attention_codes` to add `QUOTE_EXPIRED`.
- `green_line_entity_settings.request_overdue_working_days` (default 3).

Migration `20261211030000_service_request_xero_settings.sql`
- `xero_entity_connections.xero_short_code text` (nullable, format-checked).

No DROP/TRUNCATE/DELETE of data; only the three constraint replacements, flagged for human approval in the PR checklist.

## Backend (package `com.airconcepts.dashboard.servicerequests`, controller in `web/`)
- `ServiceRequestDerivation` (pure, like `workitems/StageMachine.java`): inputs = request state + appointments + quotes + jobs; output = status, next_action, owner, attention. Exhaustive unit tests; this is the core risk.
- `ServiceRequestPolicy`, `ServiceRequestRepository` (JDBC, bound args, composite-FK entity checks, reuse `ScheduleRepository.lock()`/`lockContext()` pattern), `ServiceRequestService` (idempotent create via client UUID + `request_hash`, optimistic `version`, `EntityService.get` access check, `TenantProvenance` checks), `ServiceRequestViews`, `ServiceRequestController` (`/api/v1/service-requests…`: create, list+filters, get, patch, close, reopen, link/unlink quote|job|appointment, timeline, customer-history, contact create, workload).
- **Status freshness:** recompute in the same transaction as user actions (`ScheduleService.save/complete/linkQuote/cancel`, quote/job link and create paths) and at the end of existing sync cycles (workitems sync, `VworkJobRefresh`/`VworkJobRecorder`, invoice recheck), no new poller. Detail view recomputes on read and corrects drift.
- `ScheduleService`/`ScheduleRepository`/`SchedulePolicy`: SM rule (`repo.isServiceManager(entity, actor)` passed into policy), optional `serviceRequestId` on draft, `complete(outcome, findings, chargeable)` (only QUOTE_NEEDED creates the preparation task; idempotent), request inheritance on quote link.
- `workitems/operations/CreateJobService.java`: copy `service_request_id` from the quote to the new vWork job. `MyWorkService`: add "Assessments to arrange" and request context.
- Xero: `XeroContactWriteClient` (+ mock; modelled on `XeroQuoteWriteClient`, `XeroContactClient`), `XeroScopes` gains `CONTACTS_WRITE = "accounting.contacts"` requested only when the flag is on, `ServiceRequestContactService` (search existing via `XeroContactClient` first, reserve, call, confirm, link, audit via the provider audit table; unknown outcome never blindly retried).
- Director workload: `OverviewService`/`WorkItemOverviewController` extension returning open requests grouped by owner with next action, status, age, overdue; include owners of open quote follow-ups, jobs and invoices so "who has which task" spans the whole pipeline.

## Frontend (`frontend/src/servicerequests/`, follows `docs/ui-ux-design-specification.md`; read it before any component work)
- `ServiceRequests.tsx` (list + filters: Needs me, Unassigned, Overdue, status), `CreateRequestDrawer.tsx` (reuse `scheduling/ScheduleContactPicker.tsx`, drawer pattern of `ScheduleForm.tsx`), `ServiceRequestDetail.tsx` (header, one Next-action button, cards for appointments/quotes/jobs/invoices that deep-link via `openTarget` in `workspace/Workspace.tsx`, merged timeline reusing `workitems/ActivityTimeline.tsx`, "Open in Xero" contact link, "Create in Xero" button when flag on), `LinkRecordDialog.tsx` (pattern of `vworkjobs/LinkQuoteDialog.tsx`), `contracts.ts` guards, model tests.
- `Workspace.tsx`: new route `requests`. `api/dashboard.ts`: new methods. `scheduling/ScheduleForm.tsx`: "Schedule assessment" pre-fill, Complete-visit dialog with outcome/findings, "My visits" filter. `workitems/MyWork.tsx` and Service Job / vWork Job / schedule detail: request chip + "Link to request". `workitems/DirectorOverview.tsx` + `overviewModel.ts`: Workload panel (owner → tasks).
- Accessibility, responsive, keyboard, no status by colour alone; record lint/typecheck/test/build evidence.

## Tests (names cite requirement IDs; negative and security cases included)
- Unit: derivation matrix, policy (including SM allowed/denied, past entries, other entity), outcome handling, closure rule, deep-link builder (rejects missing/invalid short code), contact-write idempotency/unknown outcome, scope gating by flag.
- Mock-based service tests: entity isolation, cross-entity link rejection, role checks, idempotent create/complete/link, inherited request id.
- Persistence tests (`SchedulingPersistenceTest` style, Testcontainers): constraints, composite FKs, constraint replacements, one-active-operation index. **Not run locally (no Docker); CI only.**
- Frontend Vitest + RTL for each new component; contract guards; Director workload panel.
- Existing scheduling, work item, vWork job and My Work tests must stay green unchanged; never weaken a test.

## Verification
- Backend (`/backend`): `./mvnw -q -B test`, then `./mvnw -q -B verify`.
- Contract: `./mvnw -q test -Dopenapi.update=true`, then in `/frontend` `npm run api:generate` and `npm run api:check`.
- Frontend (`/frontend`): `npm run lint --silent`, `npm run typecheck --silent`, `npm test --silent`, `npm run build --silent`.
- Everything: `./scripts/check-all.sh`; quote commands and results in the PR; list unrun checks (Docker tests, e2e, live provider, browser a11y) explicitly.
- UI: run `npm run dev` against Test with synthetic data and exercise create → schedule → complete → link quote → job → invoice path and the Director workload panel.

## Risks to watch
- Derived status drift (mitigated by recompute hooks and read-time correction; test each hook point).
- Replacing unnamed `schedule_entries` check constraints (verify in CI; lock timeout).
- Standard-User SM rule is security-critical; keep it tiny, test denials.
- Xero contact write unverified on a real org; ships off, mock-tested, human enables on Test.
- Large PR: commits stay atomic and ordered so review can go commit by commit.

## Approval requested
Approve this plan, the PR-size waiver, the FR-08 Service Manager amendment, and the defaults above. Migrations and OpenAPI appear in commit 2 for review before slices S1–S6 build on them.
