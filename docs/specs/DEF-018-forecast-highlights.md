# DEF-018: Highlight forecast numbers

Source: Defect Register row DEF-018 (test case FC-001), supplied by the human on 15 December 2026 with an instruction
to implement and open a PR without stopping at planning. The rules under "Decisions" were chosen during
implementation and need confirmation at review.

## Requirements

- A user can highlight a number in the forecast grid red, yellow or green.
- The colour is easy to change. The default is no colour, and there are no other colours.

## Decisions

- **Which numbers:** every amount in the grid (company, invoice, bill and manual amounts, staffing, section totals,
  opening and closing balance). A dash with no saved highlight has no control.
- **Attached to:** the organisation, the row and the month. It stays when the amount changes or is recalculated.
  If an invoice moves to another month, the highlight stays on the month where it was set.
- **Past months** can be highlighted, because no forecast amount changes.
- **Shared:** everyone with forecast access to the organisation sees the same highlight. Director and Financial
  Admin only, the same as other forecast edits.
- A highlight never changes amounts, totals or balances, is not sent to Xero and is not included in the Excel export.
- Colour is not the only cue: the control shows the colour's initial and its accessible name states the colour.

## API

- `GET /api/v1/entities/{entityId}/forecast/grid` adds `highlights`: row key to month to colour.
- `PUT /api/v1/entities/{entityId}/forecast/grid/highlight` takes `month`, `rowKey`, `colour`
  (`NONE`, `RED`, `YELLOW`, `GREEN`). Repeating a request changes nothing.
- Row keys: `OPENING`, `CLOSING`, `STAFFING`, `TOTAL:IN|OUT`, `COMPANY:IN|OUT:<name>`,
  `DOCUMENT:IN|OUT:<document id>`, `MANUAL:IN|OUT:<item id>`.
