# Spec pack: SCHED-CAL — scheduling calendar redesign

- Status: approved
- Approved by / date: human (project owner), 16 December 2026. The supplied calendar redesign brief was designated the approved spec.
- Notion page URL: not applicable (brief supplied directly in the Claude Code session)
- Notion last-edited date: not applicable

## Goal
- Give Financial Administrators, Directors and employees a compact, Google Calendar/Outlook-style scheduling calendar that works on desktop, tablet and mobile.
- Preserve every existing scheduling capability and business rule ([scheduling-requirements.md](scheduling-requirements.md), SR and DEF amendments).

## Source pages and last-edited dates
| Page | URL | Last edited |
|---|---|---|
| Calendar redesign brief (session) | — | 16 December 2026 |
| Scheduling requirements | docs/specs/scheduling-requirements.md | 13 December 2026 amendment |

## Requirement IDs
- SCHED-CAL-01 to SCHED-CAL-15 (below). FR-01 (views/defaults) of scheduling-requirements.md is amended by this pack; FR-02 to FR-10 are unchanged.

## Acceptance criteria
- AC-01 (SCHED-CAL-01 layout): The toolbar has the following, in a single compact row on desktop: Today, Previous/Next, a date picker, a range label, a view selector, an employee filter, an entity filter, Create, and collapsible extra filters. The calendar takes the remaining space.
- AC-02 (SCHED-CAL-02 views): Day, Work week (Mon–Fri), Week, Month, Agenda and Team (employee columns) views are available.
  - The default view is Week on desktop (changed from Work week, human decision 19 December 2026) and Day below 48 rem.
  - The chosen view is remembered per user.
  - Week, Work week and Day are combined timelines for all selected employees.
- AC-03 (SCHED-CAL-03 colours, changed 2 January 2027): Commitments are coloured by entity, not by employee. The colour is the same in every view, date and device.
  - The Director can choose each entity's colour under Settings > Entities, from preset swatches or a custom picker; it is saved with the entity (added 2 January 2027). Pale choices are darkened so text stays readable.
  - Without a saved colour, Services is blue, Commercial purple and HotAS orange, matched on the entity name; other entities take a stable colour from an accessible palette.
  - Text contrast is at least 4.5:1.
  - Cards and labels name the entity, so colour is never the only cue. Employee initials and filter chips are neutral.
  - A legend lists the entities.
- AC-04 (SCHED-CAL-04 employee filter): Employees can be shown in three modes: My schedule, All employees or Selected employees. Each can be toggled individually, and Select all and Clear all are offered. The selection persists.
  - The entity filter works independently of the employee filter.
  - Filtering never changes conflict checking. Filtered-out commitments by entity or activity remain neutral Busy blocks (FR-01).
- AC-05 (SCHED-CAL-05 grid): The time grid has:
  - a compact gutter and hourly labels with 30-minute subdivisions, at about 60 px per hour;
  - sticky date headers and a sticky gutter;
  - shading outside working hours, a highlighted today and a current-time line.
  - It scrolls initially to the working-day start, or to the current time when today is shown. Hours outside working hours stay reachable.
- AC-06 (SCHED-CAL-06 working hours): Working hours are configurable by the user and default to 07:00–19:00. Every day of the week is open. Working hours affect only shading and scroll; they do not affect validation.
- AC-07 (SCHED-CAL-07 events): Cards show the title, type (changed 2 January 2027: the activity name, shown under the title), customer, entity, time, assignees and status, progressively according to space. One-row cards (30 minutes, Month) show the type icon.
  - Cards have rounded corners, an entity colour accent, truncation, and hover, focus and selected states.
  - Conflicts are highlighted.
- AC-08 (SCHED-CAL-08 overlaps): Overlapping commitments sit side by side and are positioned by start time and duration.
  - Too many overlaps collapse into a "+N more" control that lists them all.
  - Multi-employee commitments appear once in combined views and once per assignee column in Team view, without duplicating the record.
- AC-09 (SCHED-CAL-09 desktop interactions):
  - Clicking an empty slot creates a schedule.
  - Dragging across slots selects a duration.
  - Dragging a card reschedules it, and dragging its bottom edge resizes it. A move or resize opens the existing form, prefilled, for confirmation (FR-07).
  - Clicking a card opens a lightweight preview popover with Open/Edit. Hover shows a preview.
  - The view, date, filters and scroll position are preserved throughout.
- AC-10 (SCHED-CAL-10 mobile):
  - Below 48 rem the calendar has a compact toolbar, a horizontal date strip, swipe navigation between days, and a combined full-width Day timeline.
  - Commitment details open in a bottom sheet, and a floating Create button is always reachable.
  - Targets are about 44 × 44 px. No information depends on hover.
  - Drag is disabled for touch, so scrolling cannot change a schedule, and every action is possible without drag.
  - There is no page-level horizontal scroll in portrait or landscape.
- AC-11 (SCHED-CAL-11 agenda): The Agenda view lists commitments chronologically, grouped by date, starting from the selected date, for 14 days. Each item shows the time, title or customer, assignees, type and status.
- AC-12 (SCHED-CAL-12 business rules): Permissions (`canEdit`, Service Manager rule, past-schedule rule), conflict acknowledgement, the unscheduled jobs and requests queue, request booking, vWork sync status, cancelled history and the truncation warning are unchanged. Changed 2 January 2027: calendar cards no longer show a "vWork synced" note; pending and failed still show.
  - A Standard User cannot drag or resize entries they may not edit.
- AC-13 (SCHED-CAL-13 performance): Data is loaded once per date range; switching between Week and Work week does not refetch. Derived layouts are memoised.
  - Loading, empty, error and refresh states are shown.
- AC-14 (SCHED-CAL-14 accessibility): Slots, cards and controls are keyboard operable, with arrow-key slot navigation.
  - Cards have full `aria-label` text, and regions and headings are labelled.
  - The calendar renders Pacific/Auckland correctly across DST transitions (AC-22 retained).
- AC-15 (SCHED-CAL-15 responsive): There is no page-level horizontal scroll at 320, 375, 390, 430, 768, 1024, 1280, 1440 and 1920 px. The calendar handles single, multiple and 10+ employees, empty ranges, 15- and 30-minute, multi-day and out-of-hours commitments, and long names.

## Confirmed decisions
- The brief is the approved spec (human, 16 December 2026).
- The brief supersedes FR-01 view defaults and the per-employee Day timeline. A Team view retains employee columns (human, 16 December 2026).
- Working hours are configurable with a default of 07:00–19:00, and weekends are open. They are implemented as a per-user calendar preference with no backend change (human, 16 December 2026; storage choice by Claude).
- Entity colours are derived in the frontend from the entity name and ID, replacing employee colours; no colour is stored (human, 2 January 2027).
- The custom calendar is kept; no third-party calendar library is added (Claude: no new dependency or licence, and DST and permission logic is already in the model).
- Moves, resizes and drag-selections open the existing schedule form for confirmation, so FR-07 conflict acknowledgement and permission checks run unchanged.
- Preferences are stored in browser localStorage per signed-in subject. They contain no customer data.

## Out of scope
- Backend, API, database or vWork/Xero changes.
- Server-stored colours or preferences.
- Leave or availability modelling (scheduling-requirements.md out of scope).
- Real-device testing; Firefox and WebKit execution.

## Open questions
- None blocking.

## External dependencies needing a spike
| Capability | Spike note (docs/spikes/) | Status |
|---|---|---|
| None (frontend only) | — | — |

## Test plan
| Acceptance criterion | Named test | Level |
|---|---|---|
| AC-02, AC-13 | calendarModel.test.ts "SCHED-CAL-02 …" | unit |
| AC-03 | calendarColours.test.ts; EntityColourDialog.test.tsx; EntityEndpointTest "schedCal03 …" | unit/component |
| AC-04, AC-06 | calendarPreferences.test.ts; Scheduling.test.tsx "SCHED-CAL-04 …" | unit/component |
| AC-05, AC-08 | calendarLayout.test.ts | unit |
| AC-02, AC-07, AC-09, AC-12 | Scheduling.test.tsx | component |
| AC-11 | Scheduling.test.tsx "SCHED-CAL-11 …" | component |
| AC-09, AC-10, AC-12, AC-14, AC-15 | e2e/scheduling.spec.ts, e2e/scheduling-calendar.spec.ts | e2e (Chromium) |

Screenshots: `docs/ui/scheduling-calendar/before-*.png` (main) and `after-*.png` (this branch), captured with
`SCHEDULING_SHOTS=<label> SCHEDULING_VIEWS=1 npx playwright test e2e/scheduling-screenshots.spec.ts`.

## Known limitations
- Entity colours are fixed per entity; employees are told apart by initials and names.
- In Week and Work week, the autumn repeated hour shares its wall-clock rows; Day and Team show both occurrences.
- Working hours, the view and the employee filter are per-user preferences stored in this browser, not on the server.
- Agenda omits commitments hidden by a filter rather than showing a Busy row.
- Touch behaviour (swipe, bottom sheet, no drag) is verified in Chromium device emulation only; no real-device test.
- Drag, resize and drag-to-select still confirm through the schedule form; there is no one-step save.
