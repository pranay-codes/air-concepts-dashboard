# Scheduling UX acceptance evidence

Source: human brief/mock-up, 10 December 2026; [plan and prompt contract](../plans/scheduling-ux.md); existing [scheduling requirements](../specs/scheduling-requirements.md), including the one-worker amendment. This is a frontend interaction change; the backend, API, schema, permissions and provider adapter are unchanged.

## Review findings and outcomes

- FR-01: toolbar, progressive filters, today/weekend treatment, employee Week rows, vertical Day columns with duration/overlap lanes, compact Month overview and drill-through into Day.
- FR-02/04/05/07: empty slots, activity cards and queue jobs open the shared modal, retaining calendar context. Slot defaults include employee/date/time/entity. Quoting supports multiple assignees; operational entries retain one worker across multiple periods of one existing job. Dragging moves the whole entry and preserves duration, assignments and Week/Month time of day. Time fields provide the accessible alternative to move/resize.
- FR-06: searchable, entity-labelled, paginated unscheduled cards alongside the desktop calendar; collapsible panel and small-screen containment. Refresh calendar, sync revisions and successful local mutations refresh the queue. Pagination controls appear when another page is reachable.
- FR-07/08: rejected or aborted changes do not mutate the calendar. Occupied-card drops reach conflict acknowledgement. Saving blocks closing; errors/conflicts receive focus; successful mutations focus a stable successor. Dirty Escape requires discard confirmation. Search alone does not dirty the form and Enter never saves from contact/job/quote search. Shared/historical permissions still use the existing policy and backend checks.
- FR-09: saved-local and vWork states remain distinct, with failure detail/recovery guidance. Unsupported independent-period mapping remains an existing provider gate. No new adapter, provider mutation, polling, retry or billing behaviour is claimed.
- AC-22: Day exposes both autumn 02:00 occurrences with distinct offset labels; selecting the second retains its offset. A Week move into the nonexistent spring hour is rejected with an explanation and no mutation. Hour navigation uses one tab stop per employee and Up/Down/Home/End.

## Verification

- RED: new component tests failed for missing modal/filter/panel interactions and repeated Day cards before implementation. A new Enter-in-search browser regression reproduced accidental submission before its fix.
- `npx vitest run --maxWorkers=2 --reporter=dot`: full frontend suite, **49 files / 363 tests passed**. An earlier unrestricted parallel run had a `DeepLinks.test.tsx` My Work lazy-load lookup timeout (362 passed, one failed); the full bounded-concurrency rerun passed without changing that test or timeout. The initial full suite had also passed 363/363.
- `npx vitest run src/scheduling --maxWorkers=2 --reporter=dot`: **5 files / 16 tests passed** after the interaction fixes.
- `npx playwright test e2e/scheduling.spec.ts e2e/accessibility.spec.ts`: final combined run **27 passed**. Synthetic Chromium checks cover 320/390/768/1024/1440px views/modal containment, keyboard focus/trapping/return, unsaved changes, blocked close during saves, failed saves, queue drag and refresh, occupied drops/conflicts, shared moves, resizing, contact links, quote preparation, role restrictions, multiple operational periods, overlapping Day geometry and DST.
- Frontend lint, typecheck, API snapshot check and production build passed locally. Vite retains the existing >500 kB application-shell warning; no new dependency was introduced. Final exact-head CI must pass before merge.
- Independent review: three read-only Claude Code passes. Confirmed interaction/focus/drop/search issues were fixed and received browser regression checks. The last focused review found no remaining High/Medium defects in its Enter-search and DST tab-stop fixes. Earlier follow-up found no single-worker, shared-move, permission or billing regression. Reviews were static, separate from executed tests.

## Evidence boundaries and rollback

Screenshots use synthetic fixtures: [Week](../images/scheduling-week-ux.png), [Day overlaps](../images/scheduling-day-ux.png), [contextual editor](../images/scheduling-editor-ux.png). They are layout evidence, not real employee/provider data.

Local browser checks do not establish manual screen-reader, touch-device, all-browser, 200% scheduling text-zoom or field-performance acceptance. Large real-data performance and hosted Test/human acceptance remain unverified. No hosted database or provider account was used. Backend/database suites execute in CI; no local PostgreSQL or Docker was started. Revert the frontend commit to roll back; no data migration or deployment is involved. The cohesive calendar/editor/queue change exceeds the approximate PR size guideline to keep its interactions and regressions reviewable together.
