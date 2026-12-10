# Scheduling form redesign

Source: human brief and screenshot, 10 December 2026; `docs/specs/scheduling-requirements.md` (including both amendments); `docs/ui-ux-design-specification.md`.

## Scope

Frontend only. No API, schema, permission, vWork or Xero behaviour changes, and no new dependencies.

## Decisions

- Right-hand drawer on the existing `Modal`: keeps the calendar visible, one scrolling body, actions in a fixed footer. Full screen on small screens.
- Order: Activity (entity, type, job or customer) → Schedule (work periods, workers) → Details (description, contact, site, notes). Operational contact/site and notes are disclosed on demand.
- One accessible combobox for jobs, Xero contacts and quotes. Workers stay as native checkboxes/radios with a filter for long lists.
- Work periods: date, start and end; moving the start keeps the duration. New operational schedules can hold several periods. Each is saved through the existing `PUT` with its own client UUID, in order. A conflict or failure stops the sequence; saved periods are locked and only the rest are resubmitted. Quoting appointments stay single-period, because each appointment drives its own quote-preparation task.
- Overlap preview reads the existing calendar endpoint. It is advisory; the server check and explicit acknowledgement at save remain authoritative, and no result is presented as confirmed availability.

## Files

`ScheduleForm.tsx`, new `ScheduleCombobox.tsx`, `ScheduleLookup.tsx`, `SchedulePeriods.tsx`, `ScheduleWorkers.tsx`, `scheduleFormModel.ts`, `scheduleForm.css`; `ScheduleContactPicker.tsx`, `Scheduling.tsx`, `scheduling.css`.

## Tests

`ScheduleForm.test.tsx`, `scheduleFormModel.test.ts`, `ScheduleContactPicker.test.tsx`, `e2e/scheduling.spec.ts` (320, 390, 768, 1024, 1440 px). FR-04, FR-05, FR-07, FR-08, AC-22.

## Rollback

Revert the frontend change. No data migration.
