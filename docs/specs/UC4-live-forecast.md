# UC4 addendum: always-current cash forecast

Requirement: FR-UC04-15. Decisions made by the user on 14 December 2026. Supersedes [UC4-month-end-overdue.md](UC4-month-end-overdue.md), the current-month rules in the [24 November grid design](../superpowers/specs/2026-11-24-forecast-grid-design.md) and, for the grid, AC-14 and the no-double-counting rule for overdue documents in [UC4.md](UC4.md).

## Rules

1. **Always current.** The current and future months are calculated from the latest synced Xero invoices and bills each time the grid is read. There is no Create forecast action.
2. **Once, in the expected month.** The forecast date is the dashboard override, Xero expected date, due date or invoice date, in that order. Split lines use their own dates.
3. **Overdue until paid.** An unpaid document past its forecast date (Pacific/Auckland) is listed in the current month and marked Overdue. The month it was due keeps its saved record. A carried-forward opening balance for the current month leaves out amounts that finished months listed but that did not move in them. An entered opening balance is used as is.
4. **Nothing drops off.** A payment stays in the month it was seen, marked Paid, and counts in that month's totals on top of anything still expected.
5. **Finished months are frozen.** Their saved lines and staffing figure are never rewritten. Each successful sync saves the current month, so its last save is the month's record.
6. **Your edits win.** Amount, date, split, exclusion and manual-line changes survive every sync. An amount edit on a document that is no longer open is not applied to the current or a future month.

## Payments

A payment is the rise in Xero's `amountPaid` between two syncs, stored in `forecast_grid_payments` in the same transaction as the document mirror. Excluded documents record none.

## Acceptance

- On any day of a month, an unpaid document appears in the month it is expected.
- An overdue document appears in its saved month and in the current month, and is counted once in the carried balance.
- A part payment and a full payment both remain visible with a Paid label.
- A finished month's amounts do not change when a document, payment or staffing line changes later.
- A scheduled sync saves the current month without a staff user; no other month is written.

## Known limits

- Xero sync stores no payment date: a payment belongs to the month of the sync that saw it.
- Payments made before the app first recorded a document, or before this change, do not appear.
- Voided and deleted documents leave the current and future months.
- A finished month reflects its last successful sync. A month with no successful sync has no saved record.
- Company amount edits replace the unpaid amount; payments are still added.
