# INV-NAV: Invoice navigation

Source: human-supplied brief, 18 December 2026 (treated as the approved spec for this task).

## Requirements
- INV-NAV-01 Service Request "Jobs and invoices": the invoice number is a link to the dashboard invoice details page, with a status badge; "Edit in Xero" is retained; styling matches linked quotes and vWork jobs.
- INV-NAV-02 Invoice details page links to the Service Request, Quote and vWork job where available, and offers Back to the originating page.
- INV-NAV-03 Invoice details page stays read-only; Edit in Xero is offered where the role allows (Director, Financial Admin); Xero remains the source of truth.
- INV-NAV-04 Invoice references on Service Requests, vWork jobs and Overview link to the invoice page. Links resolve by entity and unique invoice ID, never by number. Missing, deleted or unavailable invoices are handled gracefully (plain text, or a clear message with Back).
- INV-NAV-05 Respect permissions and entity restrictions; work on desktop and mobile; preserve invoice synchronisation and workflows.

## Notes
- Quotes and My Work show no invoice number references today; nothing to link there.
- vWork jobs page already linked its invoice by ID; left unchanged.
