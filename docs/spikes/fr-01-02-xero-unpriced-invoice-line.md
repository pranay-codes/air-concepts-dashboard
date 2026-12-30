# Spike: can a draft Xero invoice have a line with no price?

## Question
- FR-01/FR-02: can the dashboard create a draft sales invoice whose only line is a description, leaving finance to price it?

## Method
- Read Xero's official Accounting OpenAPI file. No demo or client account was accessed.

## Findings
- **Documented:** the `LineItem` schema says a line with just a description (no unit amount or quantity) can be created by sending only `Description`, with at least one character.
- **Documented:** `CurrencyCode` and `LineAmountTypes` are optional on an invoice. The dashboard omits both for these drafts rather than choosing them for the organisation.
- **Not confirmed:** that a client organisation accepts such a line on a `DRAFT` sales invoice. The same pattern is used for draft quotes ([DEF-003](def-003-xero-draft-quote.md)).

## Decision
- Partial. Send `Type`, `Status` `DRAFT`, `Contact`, `Date`, `Reference` and one line with only `Description`. No quantity, price, account or tax is invented.
- A rejected draft is recorded as failed and left for finance; nothing is retried blindly.
- A person must confirm acceptance on Test before Live use.

## Date
- 2026-12-30

## Evidence
- https://github.com/XeroAPI/Xero-OpenAPI/blob/master/xero_accounting.yaml (`LineItem`, read 2026-12-30)
