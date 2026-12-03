# Spike: can Xero return only the invoices and quotes changed since a time?

## Question
- Do GET Invoices and GET Quotes accept a "modified since" filter that routine syncs can rely on?

## Method
- Xero's official OpenAPI specification, read 4 December 2026. No Xero calls were made for this note.
- Test provider audit records, read-only aggregates, 4 December 2026, to find why requests were refused.

## Findings
Confirmed in the specification:
- `getInvoices` and `getQuotes` both accept the `If-Modified-Since` header: "Only records created or modified since this timestamp will be returned".
- `getQuotes` has an optional `Status` query parameter and returns up to 100 quotes per page. It has no `where`, `IDs` or search parameter.
- `getInvoices` accepts `where`, `IDs`, `page` (up to 100 invoices per call) and `searchTerm`.

Not confirmed:
- Whether marking an invoice as sent changes its modified time.
- Whether an unfiltered quote list includes DELETED quotes.
- Whether the invoice list returns `SentToContact`, and whether a page with fewer than 100 rows is always the last.
- Neither filter has been observed on this account.

Observed on Test (4 December 2026):
- Requests were refused (429) with only 1 to 8 calls in the previous 60 seconds, so the minute limit was not the cause.
- About 1,360 calls were made in the previous 24 hours across all organisations. The daily limit (1,000 on the Starter tier) is the likely cause; the audit did not record the limit headers.

## Decision
- Partial.
- Allows incremental reads, provided that linked invoices awaiting sending are also read by ID, a missing sent flag falls back to a single read, and quotes are read in full at least every 24 hours.
- Account behaviour stays unverified until observed on Test.

## Date
- 2026-12-04

## Evidence
- https://raw.githubusercontent.com/XeroAPI/Xero-OpenAPI/master/xero_accounting.yaml (version 21.0.0), read 4 December 2026.
- https://developer.xero.com/documentation/guides/oauth2/limits/ (see `uc4-xero-rate-limits.md`).
