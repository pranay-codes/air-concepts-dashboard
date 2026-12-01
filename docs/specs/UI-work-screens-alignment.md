# Spec pack: align My Work, Service jobs and Job detail with the Forecast screen

- Status: approved
- Approved by / date: the human, 1 Dec 2026 (approval of the implementation plan in the Claude Code session)
- Notion page URL: none; the requirement was given directly by the human
- Notion last-edited date: not applicable

## Goal

My Work, Service jobs and Job detail look and behave like the Forecast screen, so that moving between them
needs no relearning. Frontend only: no API, backend, migration, authentication or Xero change.

## Source

| Source | Reference |
|---|---|
| Human request and answers, 1 Dec 2026 | This session |
| Reference screen | `frontend/src/forecast/` at `925e30e` |
| Shared UI standard | [UI/UX Design Specification](../ui-ux-design-specification.md) |

## Forecast patterns carried across

| Forecast feature or behaviour | Applied as |
|---|---|
| Title, entity and context, data-as-at line, actions grouped on the right | UI-ALIGN-01 |
| Sync now, busy state, warning when the latest sync failed | UI-ALIGN-02 |
| Compact toolbar and compact previous/next controls | UI-ALIGN-03 |
| Grid table: caption, cell borders, column tint, sticky header and first column, scroll region | UI-ALIGN-04 |
| Bold row labels, compact badges, subtle row actions | UI-ALIGN-05 |
| Save feedback, errors beside the control, focus return, keyboard save | UI-ALIGN-06 |
| Tinted summary band, compact cards and forms | UI-ALIGN-07 |
| Busy and status announcements, retry, entity-keyed state, unsaved-change guard, responsive reflow | UI-ALIGN-08 |

## Requirement IDs

- UI-ALIGN-01 to UI-ALIGN-08 (local to this change; no Notion requirement exists)

## Acceptance criteria

- AC-1 (UI-ALIGN-01): Given any of the three screens, then the heading, entity and context are on the left,
  page actions are grouped in the header, and on narrow screens the actions wrap below the heading.
- AC-2 (UI-ALIGN-02): Given a selected entity, then each of Xero and vWork shows "data as at" with the last
  successful sync time, or "sync time unknown". A badge appears only when that system is syncing, failed or
  not synced. When the latest sync failed, a warning says which system failed, why, and that the last
  recorded data is shown. "Sync now" refreshes the selected entity only and shows "Syncing…" while busy.
- AC-3 (UI-ALIGN-03): Given My Work or Service jobs, then filters sit in one compact toolbar with inline
  labels, and Service jobs pagination uses compact controls named "Previous page" and "Next page".
- AC-4 (UI-ALIGN-04): Given a width of 48rem or more, then each list is a captioned table inside a labelled,
  focusable scroll region, with the header and first column staying visible. Below 48rem it is cards, and the
  page does not scroll sideways at 320, 390, 768, 1024 or 1440 CSS px.
- AC-5 (UI-ALIGN-05): Row actions are text-style, visible, keyboard reachable and at least 24 CSS px
  (44 px on touch). Xero quote statuses use readable labels.
- AC-6 (UI-ALIGN-06): Given an inline Owner or Follow-up change, then it saves on change, shows "Saving…" then
  "Saved" beside the control, and on failure shows an error linked to the control and returns focus to it. In
  Job detail, Ctrl or Cmd with Enter saves the notes form.
- AC-7 (UI-ALIGN-07): Job detail shows its status values in a tinted summary band, uses compact cards and
  forms, and shows invoice amounts to two decimal places without changing their value.
- AC-8 (UI-ALIGN-08, negative and security): Requests stay scoped to the authorised entity; records for
  another entity are rejected; late responses from a previous entity are ignored; Standard users get no owner
  assignment control and no assignment-choice request; closed jobs are read-only; a partly typed date is not
  saved; unsaved Job detail changes are still guarded.

## Confirmed decisions

- Service jobs keeps auto-save for Owner and Follow-up; no click-to-edit popover. Human, 1 Dec 2026.
- No section tabs on My Work or Service jobs; My Work keeps its count tiles. Human, 1 Dec 2026.
- Job detail is included. Human, 1 Dec 2026.
- Accepted deviations from the UI/UX specification: row controls are 28 px with a mouse (44 px on touch), and
  tables use Forecast's cell borders and column tint. Human, 1 Dec 2026 (plan approval).

## Out of scope

- Export to Excel, forecast creation, month navigation, totals or balances, company grouping, per-row notes and
  manual lines.
- `CreateJobForm`, `InvoiceReviewDialog`, Director Overview, Invoices and the Forecast screen itself.

## Open questions

- None.

## External dependencies needing a spike

| Capability | Spike note (docs/spikes/) | Status |
|---|---|---|
| None |  |  |

## Test plan

| Acceptance criterion | Named test | Level (unit, integration, e2e) |
|---|---|---|
| AC-1 | `UI-ALIGN-01` tests in `MyWork.test.tsx`, `JobsList.test.tsx`, `JobDetail.layout.test.tsx` | unit |
| AC-2 | `UI-ALIGN-02` tests in `SyncFreshness.test.tsx` | unit |
| AC-3 | `UI-ALIGN-03` tests in `JobsList.test.tsx` | unit |
| AC-4 | `UI-ALIGN-04` tests in the unit files and `e2e/work-screens-alignment.spec.ts` | unit, e2e |
| AC-5 | `UI-ALIGN-05` tests in `JobsList.test.tsx` and the e2e spec | unit, e2e |
| AC-6 | `UI-ALIGN-06` tests in `JobsList.test.tsx`, `JobDetail.layout.test.tsx` | unit |
| AC-7 | `UI-ALIGN-07` tests in `JobDetail.layout.test.tsx` | unit |
| AC-8 | Existing GL tests, kept, plus the above | unit, e2e |
