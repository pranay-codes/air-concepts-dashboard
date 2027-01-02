# Air Concepts Financial Admin Dashboard: Agent Rules

## Learned Rules
- Retain legacy Standard User and Financial Admin role values for account compatibility, but do not use them to determine permissions (human clarification, 2 January 2027).
- Users with write access to service requests or forecasting may run Sync Workflows across the entire app (human clarification, 2 January 2027).
- Breakdown and maintenance work is booked from a service request without a quote. Saving the booking creates one vWork job, and completing that job creates one unpriced draft invoice. Quoting appointments never create a vWork job, and supply and installation stays quote-first (human decision, 30 December 2026).
- A booking may span several days with one vWork job and one invoice. After the job is completed in vWork, further work is a new booking (human clarification, 30 December 2026).
- A quoting visit recorded as Resolved on site starts with chargeable ticked; when chargeable, it creates one draft invoice (human decision, 30 December 2026).
- UI-001 (19 December 2026). For every interactive change, follow the [interaction standard](docs/ui-ux-design-specification.md#ui-001-interaction-standard). Reuse Button and Link from frontend/src/ui/Action.tsx. Check behaviour, permissions, keyboard focus, action hierarchy and narrow screens. Extend the shared pattern before adding a local style.
- Keep one global New Request action in the header across pages, including Requests; do not add a duplicate page-level action (human instruction, 18 December 2026).
- DEF-087 screen permissions are independent; read-only Forecast and Scheduling with no access to other screens is an example, not a fixed user profile (human clarification, 17 December 2026).
- For DEF-087, the supplied named permissions matrix is illustrative; Directors configure permissions per individual and names must not determine access (human clarification, 17 December 2026).
- When asked to review UAT defects, check the local UAT workbook defect register for their records (human correction, 17 December 2026).
- Standard Users may link appointments to service requests with the same linking capability as the entity Service Manager (human clarification, 16 December 2026).
- On phones, the opened scheduling jobs panel below the calendar is not a good experience (human correction, 16 December 2026).
- Scheduling calendar: offer Day, Work week, Week, Month, Agenda and Team views; default to Week on desktop and Day on mobile; combined views colour-code entities, not employees (changed by human instruction, 2 January 2027; human decision, 16 December 2026; desktop default changed from Work week, 19 December 2026).
- Scheduling working hours are configurable, default 07:00–19:00, with every day open; they shade the grid and set the initial scroll only (human decision, 16 December 2026).
- Colour calendar commitments by entity. The Director chooses each entity's colour in Settings; without one it is derived in the frontend; show the job type on each card and no "vWork synced" note (human instruction, 2 January 2027).
- For DEF-081 mobile follow-up, compact the account, connection and page heading areas further so primary content appears sooner (human correction, 16 December 2026).
- For DEF-081, use the user's detailed request as the approved spec and proceed through implementation and PR creation (human instruction, 16 December 2026).
- For DEF-021 service request progress, show Closed and Paid separately (human clarification, 16 December 2026).
- For a service-request quoting appointment marked Quote needed, show all available vWork templates and let the user select the template for the job automatically created after quote acceptance (human clarification, 13 December 2026).
- Standard users see Xero quote numbers without a clickable Xero link (human decision, 13 December 2026).
- When scheduling a vWork job, send only the planned start and duration of the job's first work period to vWork; workers are assigned in vWork by hand (human decision, 13 December 2026).
- Create the vWork job automatically after a sync sees a service-request quote accepted. Use the job type chosen at "Quote needed", else the entity default template; with neither, leave it for the manual button (human decision, 13 December 2026).
- Operational job work periods have independent worker assignments; each period may have multiple workers (human clarification, 13 December 2026).
- For automatic quote-to-request linking, implement directly using documented Xero behaviour and mocks without a separate routine spike approval pause (human instruction, 12 December 2026).
- Keep the existing vWork job third-party ID behaviour for now; a service request may have multiple jobs (human decision, 12 December 2026).
- On Scheduling, show service requests awaiting their first appointment only when they have no linked quote, vWork job or invoice; once scheduled, prepare a quote, then create and schedule the vWork job after acceptance (human clarification, 12 December 2026).
- A service request is the root for multiple appointments, quotes, vWork jobs and invoices. When linking a quote directly to a request with exactly one appointment awaiting a quote, link it to that appointment; with several awaiting appointments, leave them unchanged until identified (human clarification, 12 December 2026).
- For the service request PR review, use best judgement for remaining workflow decisions and add the reviewed changes to the existing PR (human instruction, 11 December 2026).
- Scheduled items can optionally link a same-entity Xero contact to populate the address and contact details; keep the appointment site address editable (human instruction and clarification, 10 December 2026).
- For scheduling, assign one worker per operational job and keep the same worker for every work period (human scope change and clarification, 10 December 2026).
- For the scheduling implementation, use best judgement for remaining decisions and continue through completed implementation and PR creation without further routine approval pauses (human instruction, 10 December 2026).
- Do not show a Fax field in the vWork job creation form (human correction, 10 December 2026).
- When creating a vWork job, copy all Xero contact names, emails, text phone numbers and addresses; resolve or create the customer before the job, and keep the form compact and grouped (human instruction, 10 December 2026).
- When a quote-linked vWork job becomes Ready to Invoice, create its Xero draft invoice automatically through the Create draft invoice flow, governed by a per-organisation setting that defaults to on; make one attempt and leave jobs without a quote, or a failed attempt, for the manual button (human instruction, 8 December 2026).
- For manual invoice linking, use a compact, accessible invoice autocomplete that searches all matching unlinked invoices after 300 ms and shows customer and invoice details (human instruction, 8 December 2026).
- For manual invoice linking, let users search by the Xero invoice number and browse unlinked invoices with customer details (human correction, 8 December 2026).
- Mark as Invoiced marks every selected completed job as Invoiced whatever Xero shows; when no invoice can be named, post a generic vWork note (human instruction, 8 December 2026).
- Match the supplied vWork print layout for generated job sheets. Keep the letterhead, boxed timings and two-column detail grid, including empty custom fields in template order.
- Confirm the linked Xero draft before showing invoice creation success. Run vWork job sheet retrieval, PDF generation and upload in the background, and show “Job sheet attached” beside the linked invoice after upload is confirmed.
- A Xero refresh retrieves only the quotes and invoices created or modified since the last refresh, not one call per job (human instruction, 4 December 2026).
- The Xero invoice recheck interval is a per-organisation dashboard setting, not an environment variable (human instruction, 4 December 2026).
- For vWork invoice-note delivery, rely on automatic retries and surface note status separately from the invoice; do not expose a manual “Retry vWork note” button (human instruction, 3 December 2026).
- For vWork job creation, populate `third_party_id` with the Xero quote number (for example `QU-0023`), not the Xero quote UUID (human correction, 3 December 2026).
- Keep vWork customer resolution simple and focused on successfully creating the job (human clarification, 2 December 2026).
- Do not perform price checks during vWork job creation (human correction, 2 December 2026).
- For vWork job creation, search for an existing customer by customer name as the primary match before creating a customer (human clarification, 1 December 2026).
- Store full provider API request and response payloads in the audit table, excluding credentials and tokens (human instruction, 1 December 2026).
- For vWork job creation, use the minimum customer, contact details, address and job description copied from the quote; omit latitude and longitude for now (human clarification, 1 December 2026).
- For vWork job creation, select a template first, let the user populate standard job fields, submit them to vWork, and display an error when the API call is unsuccessful (human clarification, 1 December 2026).
- Retain Xero and vWork API audit records for 30 days by default, with configurable retention (human correction, 1 December 2026).
- Forecast Excel export must use the bundled template and must not require a user-uploaded workbook (human clarification, 28 November 2026).
- Remove the legacy forecast workbook upload endpoint; the grid workbook export is the supported endpoint (human instruction, 28 November 2026).
- Keep forecast month navigation controls subtle, compact and visually aligned while preserving accessible, usable targets (human correction, 28 November 2026).
- Do not display the financial-year selector on the per-entity forecast page; retain the rolling grid month navigation (human instruction, 28 November 2026).
- Forecast displays the per-entity rolling grid and retains Forecast, Xero items, Manual items, Staffing and History tabs; do not display combined forecasts or separate monthly forecast actions (human clarification, 28 November 2026).
- Manual forecast row edit and remove actions should be visually subtle while remaining visible and accessible (human correction, 28 November 2026).
- The forecast manual-line form should stand out from the grid while retaining a compact, consistent layout (human correction, 28 November 2026).
- Forecast cell editing should use compact controls and support Enter to save and Escape to cancel (human correction, 28 November 2026).
- Forecast grid values and blank dashes are the edit targets; do not show separate Edit buttons beside amounts (human correction, 28 November 2026).
- Forecast amounts, including blanks, are editable for current and future months; past months are read-only. Company overrides are independent of individual rows and determine the company contribution to totals (human clarification, 27 November 2026).
- Forecast document and expanded sub-row labels should match company group rows in font weight and compact spacing (human correction, 27 November 2026).
- Forecast manual-line changes apply to the current and future forecast; never modify previous months' forecasts (human instruction, 27 November 2026).
- Service Jobs automatic sync must accept a minimum interval of one minute (human correction, 26 November 2026).
- Treat fewer than 100 Xero quotes as a normal result, not an error in itself (human correction, 26 November 2026).
- Forecast grid totals and closing balance must have a clearly distinct row background from ordinary entries (human correction, 25 November 2026).
- For the November 2026 forecast grid change, focus on customer invoices and supplier bills; defer employee wages (human instruction, 24 November 2026).
- For out-of-order job tracking, proceed without a vWork Test account and use official vWork documentation; record account-specific behaviour as unverified (human instruction, 23 November 2026).
- For out-of-order job tracking, use official Xero documentation to guide testing; distinguish documentation-based tests from account-specific verification (human instruction, 23 November 2026).
- For Quote-to-Invoice, do not set up or run PostgreSQL locally; use CI for database verification (human instruction, 19 November 2026).
- For the Phase 1 client-delivery release, create only the requested tag and release notes; do not use Superpowers (human instruction, 12 November 2026).
- For UC4, work without Docker: run no Docker commands or container-backed tests locally; use unit/mock/HTTP tests and report disposable-PostgreSQL coverage as not run (human reiterated 10 November 2026).
- For UC4, complete development locally before committing (human instruction, 10 November 2026); do not block implementation on per-slice commits or PR publication. Record slice plans and test evidence locally, then commit after development is complete.
- For UC4, Docker is not running locally (human confirmed 10 November 2026); report Docker-backed tests as not run and leave Docker startup to the human.
- For UC4, read all supplied repository sources and resolve open choices with best judgement as instructed on 10 November 2026; record decisions and proceed through sensitive slices without approval pauses. Live operations, hosted database connections, deployment and Xero accounting writes remain prohibited; retain the human fixture-scrub confirmation gate.
- For UC5 browser acceptance, use Chrome/Chromium testing as requested by the human on 8 November; Firefox and WebKit execution are outside this task's acceptance scope.
- For the current UC5 green lane, finish Director/Entities/Xero/Users settings, sales assignment, application integration, workspace layout and invoice checks. Defer the attachment panel/viewer to a project-linked Notion task; retain existing secure attachment backend work.
- For UC5, the human will create the commit. Stop retrying Git writes; finish the implementation, verification and worktree handoff without treating commit creation as a blocker.
- For UC5, the human authorises reading linked Notion sources, documenting requirements and the plan, making implementation decisions with best judgement, and implementing backend functionality before UI/UX without additional approval pauses. This does not authorise Live operations.
- For UI/UX work, enforce the existing design specification; treat Services, Commercial and HotAS as the client's current organisation configuration, with generic support for many organisations.
- Write UI/UX specifications as standalone instructions for the intended interface, with concrete design standards and behaviour rather than PDF observations or analysis framing.
- Keep infrastructure deployment guidance direct and reusable. Separate identity-management prerequisites from CloudFormation deployment steps; do not turn deployment help into an extended IAM Identity Center setup walkthrough unless the human requests it.
- For this INF-002 session, read the linked Notion task directly and waive the local spec-pack gate as instructed by the human. Build one reusable Test/Live CloudFormation blueprint with environment configuration; this does not authorise Live deployment or access.
- For Quote-to-Invoice, work through the implementation plan from top to bottom, continuing past checks that must run in CI or need later external verification (human instruction, 20 November 2026).
- For Quote-to-Invoice, prioritise getting the main end-to-end flow working and defer broader edge-case coverage for now (human instruction, 20 November 2026).
- For Quote-to-Invoice, the human considers the goal complete when the main flow is working; document deferred edge cases and external verification (human instruction, 20 November 2026).
- For this task, focus on completing the Green Line quote-to-invoice use case and avoid unrelated dashboard work (human reminder, 21 November 2026).
- For the Green Line main flow, defer edge-case work unless it is needed for safe invoice handling (human reminder, 21 November 2026).
- In deployed profiles, user-initiated draft invoice creation must use Xero without a mode or write-enable flag; retain the draft-only and explicit-action safeguards (human instruction, 2 December 2026).
- Finish the Green Line invoice review and mock submission, link the created invoice, and verify the synthetic quote-to-job-to-invoice journey before marking the goal complete; document CI and provider verification as follow-up (human instruction, 21 November 2026).
- BUG-02: Lock a chargeable visit to its request once invoicing is queued. Allow relinking only after confirmed failure with no invoice. Timeouts and uncertain lookups keep the link locked (human decision, 30 December 2026).

- On 31 December 2026 the requester superseded manual-only worker dispatch and duplicate scheduling inputs. Assign the sole mapped employee for the first operational period. Never infer a primary worker. Inherit linked site and contact details, and separate customer-facing invoice references from technical keys.

## 1. Core rules
- Change one task at a time. One branch and one session per task. — Raise unrelated findings as a new task; do not fix them here.
- Make a small plan before coding. List files and tests, and wait for human approval when auth, Xero, migrations or entity isolation are involved. — Edit nothing until the plan exists.
- Run tests before claiming success. Quote the command and its result. — Report anything not run as not run.
- Create a PR rather than deploying to Live. Stop at an open PR and let humans merge. — Never merge, release or approve your own PR.

## 2. Source of truth and conflicts
- Apply precedence for the Notion project "Air Concepts - Financial Admin Dashboard": use case pages, then Infrastructure Architecture page dated 3 November 2026, then everything else.
- Work only from the human-created or human-approved spec pack at docs/specs/<task>.md; never read Notion directly, including the delivery process page "Implementation Plan — Agentic Development & Delivery".
- Stop and ask when no spec pack exists, when requirements conflict, or when anything is ambiguous.
- Known conflict, never resolve silently: FR-UC04-01 to 07 is used by both the supplier bill use case and the forecast use case.
- Known conflict, never resolve silently: Product Scope v1.3 describes app-sent invoices, bank-file payments, Akahu, Google Calendar read and automatic email intake; Use Case 1 (30 October) supersedes it.
- Known conflict, never resolve silently: the UC4 architecture page shows Next.js on Vercel; the 3 November infrastructure decision supersedes it.
- Treat no vWork or Xero capability as implemented until a spike note confirms it.
- Write the spike note yourself; never guess.

## 3. Roles
- Claude Code: spec packs, plans, API and database contracts, security-critical code, review of Codex's work.
- Codex: failing tests and implementation from an approved spec, review of Claude's diffs.
- Have the tool that did not write the code review it.

## 4. Stack, layout and commands
- Stack: Java 25, Spring Boot and Maven Wrapper; React, Vite and TypeScript; Supabase PostgreSQL and Auth; GitHub Actions on the Free plan; AWS Sydney (EC2 API, S3 and CloudFront frontend).
- Domain: the client currently has three entities (Services, Commercial, HotAS), each with its own Xero organisation; the application supports a variable number of authorised organisations. Xero is the ledger and source of truth for invoices; vWork stays the field-work tool.
- Layout: /backend, /frontend, /supabase, /infra, /docs, /scripts.
- Backend (/backend): build `./mvnw -q -B -DskipTests package`; test `./mvnw -q -B test`; verify `./mvnw -q -B verify`; run `./mvnw -q spring-boot:run` with SPRING_PROFILES_ACTIVE=local. Lint: none chosen; Enforcer runs in verify.
- Frontend (/frontend): build `npm run build --silent`; test `npm test --silent`; lint `npm run lint --silent`; typecheck `npm run typecheck --silent`; run `npm run dev`; e2e `npm run e2e` (not in check-all).
- API contract: regenerate the snapshot with `./mvnw -q test -Dopenapi.update=true` (/backend), then `npm run api:generate` (/frontend). Check with `npm run api:check`.
- Check all: `./scripts/check-all.sh` (backend verify, frontend checks, api:check).
- Prefer quiet output modes; remove a TODO only after the command has run successfully.

## 5. Workflow
1. Get the spec pack approved by a human.
2. Spike any unverified external capability.
3. Get the small plan approved.
4. Get the contract (OpenAPI and any migration file) reviewed by a human.
5. Write failing tests from the acceptance criteria, each naming its requirement ID.
6. Implement until tests pass.
7. Get cross-review from the other agent.
8. Get CI green.
9. Get human acceptance on Test.

## 6. Testing
- Use JUnit and Mockito, Spring Boot Test, Vitest with React Testing Library, and Playwright for key journeys.
- Run integration tests on a disposable PostgreSQL. Integration tests may also run against the Supabase Test project after deploy, but only read-only (supabase/tests/). Destructive tests never touch hosted Supabase (ADR-003).
- Cover negative and security cases.
- Fix the code; never delete or weaken a test to get green.

## 7. Security and data
- Verify the Supabase JWT in Spring Security.
- Check role and entity on every backend request.
- Never write one entity's data to another entity's Xero organisation.
- Keep Xero and OAuth tokens server-side and encrypted; they never reach the browser, logs, git or prompts.
- Rate limit passcode login, make passcodes single use, and expire them.
- Make retries of external writes idempotent.
- Never read, print or commit secrets, .env files or production values.

## 8. Database migrations
- Treat CI as the only path to hosted databases. CI applies migrations to the Supabase Test project on merge to main, then runs read-only integration tests against it (ADR-003).
- Write migration files; never connect to a hosted Supabase project, except where CLAUDE.md allows read-only MCP on Test.
- Never run supabase db push, supabase link, supabase db reset against a linked project or supabase migration repair; never use Supabase MCP write tools.
- Keep migrations forward-only and immutable; make changes as new migrations.
- Follow expand and contract, enable RLS on new tables, set explicit grants and set lock timeouts on risky statements.
- Flag any DROP, TRUNCATE or unscoped DELETE for human approval.
- Roll forward with a compensating migration; keep one migration history; do not use Flyway.

## 9. Git and PRs
- Name branches feat/<requirement-id>-<short-name> or chore/<name>.
- Use conventional commits that include requirement IDs.
- Keep PRs under about 900 lines of diff.
- List in each PR: requirement IDs, test evidence, security checklist, reviewing agent, rough note of usage consumed.
- Add a migration checklist to the PR when relevant.

## 10. Environments and deployment
- Use hosted Supabase Test for local work with synthetic data only.
- CI deploys to Test after merge; a human releases Live through a manually triggered workflow.
- Never run deploy commands, hold Live credentials or touch Live resources.

## 11. Review checklist
- Check the diff against the spec pack for entity isolation, token handling, backend role checks, passcode limits, idempotency of external writes, weakened or removed tests, migration safety and secrets.
- Report findings only, grouped by severity.

## 12. Context and tokens
- Keep one task per session; use plan mode before implementing and compact at task boundaries.
- Read only the files named in the spec pack and files found by targeted search.
- Keep test output quiet; use subagents only to isolate large reads.

## 13. Definition of done
- Requirement and acceptance criteria linked; failing tests written first; tests passing including negative and security cases; CI green.
- Docs and traceability updated; other agent reviewed; Test acceptance passed where relevant; rollback impact recorded for deployment changes.

## 14. UI/UX and frontend standards
- Before planning, implementing or reviewing frontend components, layouts, navigation, forms, tables, charts or UI states, read and follow [UI/UX Design Specification](docs/ui-ux-design-specification.md). It is the shared UI/UX standard; approved task specifications govern business capabilities and permissions. Raise conflicts before implementation.
- Show notifications only as the [Notification Standard](docs/notification-standard.md) describes: `toast` or `<Announce>` for routine outcomes, `Notice`/`Failure` for persistent context, field errors beside their fields. Do not add new ad-hoc alert cards.
- Preserve the wireframes' light-only visual direction and shared design tokens. Apply the specification's responsive, WCAG 2.2 AA, financial-data, feedback and recovery standards across all relevant states.
- Use the approved React/Vite/strict TypeScript architecture and the specification's component, state, API and cache boundaries. Select optional libraries only for demonstrated needs; recommendations do not authorise dependency or architecture changes.
- Populate organisation selection from authorised server data and isolate organisation-specific requests, state and caches using stable IDs. Verify switching, stale responses and permission changes; backend authorisation remains mandatory.
- Before claiming UI work complete, apply the specification's Definition of Done and record relevant lint, typecheck, test, build, accessibility, responsive/browser and performance evidence. Report checks not run and measurement gaps explicitly.
