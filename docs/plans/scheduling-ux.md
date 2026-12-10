# Scheduling UX improvement

Source: human brief and mock-up, 10 December 2026; `docs/specs/scheduling-requirements.md`, including the one-worker amendment; `docs/ui-ux-design-specification.md`.

## Prompt contract

Goal: answer who, what, when and what remains unscheduled from one practical workspace. Reuse React, native controls, existing modal, searches, mutation APIs and permission policy. Preserve shared cross-entity reads, multiple employees on quoting appointments, one worker across operational work periods, multiple entries per job, history, conflict acknowledgement, and existing vWork behaviour. No dependencies, backend/API/schema changes, provider writes or deployment.

Failure modes: lost calendar context or drafts; accidental writes from dragging; shared-entry reassignment; hidden filtered commitments; duplicate Day cards; stale queue after save/cancel; inaccessible dragging; misleading vWork success; page overflow and focus loss.

## Review and approach

Existing issues: per-cell Add buttons dominate; Day repeats each entry in every occupied hour and requires a 3,400px table; editing replaces the workspace; queue sits below the calendar; filters and integration warning overwhelm primary controls; queue lacks entity identity in an aggregate view. Keep the custom calendar rather than adding a dependency with licensing, styling and integration cost. Use employee rows for Week, employee columns on a vertical Day timeline, and a compact Month overview. Blank slots are keyboard-operable buttons with accessible names and no visible Add label. Empty means no recorded commitment, never availability.

## Files and sequence

1. Add failing scheduling component/browser regressions for retained calendar context, slot defaults, one Day activity per employee, refreshed jobs, modal focus/unsaved protection and failed mutations.
2. Extract `ScheduleCalendar.tsx` from `Scheduling.tsx`; implement appropriate views, today/weekend treatment, compact activity cards and drop targets. Preserve duration adjustment and form alternative.
3. Consolidate toolbar/filters; place searchable paginated job cards beside the calendar with entity labels. Revalidate queue after every successful mutation.
4. Reuse `ui/Modal.tsx` for `ScheduleForm.tsx`, with a scoped class, protected closing while saving, sticky actions, quick close and progressive job selection.
5. Apply responsive styling in `scheduling.css`; run frontend suite, lint, typecheck, build and API check; run synthetic Chromium workflow at 320/390/768/1024/1440px. Review, fix findings, commit scoped files, create PR against main and verify CI.

## Definition of Done

Slot/queue/card interactions retain the calendar behind an accessible editor; dates/employees/entity default from context. Quoting multi-assignee and operational multi-period flows remain intact. Drag move/resize preserves shared assignees, cancellation restores state, and form actions provide the same capability. Permission/history/conflict checks remain enforced. Local mutations refresh both calendar and queue. Loading/failure/empty states and vWork failures remain explicit. Keyboard focus, unsaved edits and mobile containment have browser evidence. Relevant checks pass and an independent reviewer has checked the diff; open PR and report any CI, provider or hosted acceptance gaps. Rollback is reverting frontend changes; no data migration.
