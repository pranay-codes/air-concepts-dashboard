# GL-VJ-CONTACT: Xero contact details on vWork job creation

Source: human request and instruction to implement and open a PR against main, 10 December 2026.

## Prompt contract
- Goal: carry the Xero contact's names, emails, phone numbers and addresses into vWork before creating a templated job; make the creation screen compact and clear.
- Constraints: preserve phone values as text, including leading zeroes, spaces and prefixes. Keep name-first customer resolution, quote-number job reference, server-side entity checks, and uncertain-write holds. No provider account writes during development; no database changes.
- Failure modes: omitted emails or secondary details, numerical phone conversion, duplicate customer creation, job submission after an unconfirmed customer write, cross-entity reads, and a form stretched across the workspace.

## Requirements and acceptance
- GL-VJ-CONTACT-01: include primary and additional people/email addresses, every populated phone type, and STREET/POBOX addresses. Map supported fields and preserve additional detail as readable notes without truncation.
- GL-VJ-CONTACT-02: resolve customers by name, create a missing customer before the job, and send its numeric ID on the job. Refresh populated contact fields for a unique existing match before job creation. Do not erase existing fields with blanks.
- GL-VJ-CONTACT-03: phone/fax values remain strings across Xero parsing, draft, browser submission and escaped vWork XML; use the general phone field for unmodified mobile text when vWork mobile formatting is incompatible.
- GL-VJ-CONTACT-04: use a bounded-width form with white grouped sections, paired fields on wider screens, one column on small screens, clear entity/quote context, and accessible native controls. Review the site address separately from billing details.

## Plan and definition of done
1. Extend draft/request contracts with optional contact details; regenerate OpenAPI and TypeScript together.
2. Extend Xero draft mapping and vWork customer create/update payloads and job notes; preserve reservation and reconciliation behaviour.
3. Group the existing template-first form into Job details and Customer/contact sections with additional details disclosed progressively.
4. Add regression tests first for complete mapping, text phones, XML escaping, customer-before-job ordering, update failure, and form submission. Run focused backend tests, frontend checks, contract checks and responsive browser checks where supported.
5. Review the scoped diff and open a PR targeting main. Record CI, independent review and provider/Test acceptance evidence separately; never claim unrun checks passed.

Done means the mapping and sequencing tests pass, the form uses the shared UI standard, generated contracts agree, and the PR is open with any remaining verification limitations recorded.

## Verification and review, 10 December 2026
- Backend: `mvn -o -q -B "-Dmaven.repo.local=C:/Users/Lenovo Thinkbook/.m2/repository" -Dtest=VworkJobDraftServiceTest,CreateJobServiceTest,VworkCustomerClientTest,VworkClientTest,VworkJobEndpointTest,VworkJobDraftContextTest test` passed 65 tests, zero failures/errors/skips. Includes contact mapping, existing/new customer order, update timeout, invalid nested text before reservation, endpoint validation and existing access checks.
- Contract: `mvn ... -DforkCount=0 -Dtest=OpenApiSnapshotTest -Dopenapi.update=true test` generated the snapshot; only optional contact details and their schema changed. `node scripts/api-types.mjs` regenerated types; `node scripts/api-types.mjs --check` passed.
- Frontend: `node node_modules/vitest/vitest.mjs run src/workitems/CreateJobForm.test.tsx --reporter=dot` passed 10 tests; the new email/text-phone test first failed on the old interface, then passed after implementation. ESLint, Prettier, both TypeScript projects and API type checks passed.
- Browser/build: `node node_modules/@playwright/test/cli.js test e2e/green-line-main-flow.spec.ts --project=chromium` passed five synthetic quote-to-job-to-invoice journeys at 320/390/768/1024/1440px. Verifies submitted contact values and no page overflow; desktop/mobile screenshots inspected. Production build passed, retaining the existing >500kB main-chunk warning.
- Independent Codex review found three issues (existing notes, site/customer address separation, pre-reservation nested validation). All fixed; focused re-review reported no remaining actionable findings. Claude review and human Test acceptance remain external gates.
- Full frontend suite: initial default parallel run interrupted under local resource pressure; serial run in progress at PR preparation. Full backend/container suite not run locally; CI owns disposable PostgreSQL checks.
- Not verified: real vWork API field acceptance, account/template display, concurrent customer-note updates, real-device/browser baseline, screen reader/zoom and field performance. No provider account writes, hosted database access, migration, release or deployment performed. See the contact investigation in `docs/spikes/gl-vwork-job-create.md`.
