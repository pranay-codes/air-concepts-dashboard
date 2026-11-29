# Forecast Excel export

Goal: export the selected entity's rolling forecast using the bundled grid-v2 workbook, matching the dashboard's stored figures.

Constraints: preserve entity authorisation and workbook formatting; do not expose other entities or write forecast values; keep unavailable months distinguishable. No workbook upload is required. The grid-v2 workbook contains no client data; the v1 fixture was approved for distribution on 28 November 2026.

1. Add focused tests for rolling-grid values, company and manual overrides, staffing, unavailable months, entity access, and the selected start month.
2. Implement workbook population and reconciliation from the entity-scoped grid, using the grid-v2 template and naming each output for its entity. Render dynamic rows without silent truncation.
3. Connect the grid's selected month to the export action, handle progress and errors, and prevent stale responses after an entity switch.
4. Update the OpenAPI snapshot, generated frontend types and UC4 traceability. Run focused backend and frontend tests, contract checks, and applicable broader checks. Record omitted checks and independent review status.
5. Open a PR against main after required verification.

Done: each output reconciles with the selected entity's grid for the represented period, respects access checks and template limits, and has a reviewable PR with evidence.
