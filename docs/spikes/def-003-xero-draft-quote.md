# DEF-003: Xero draft quote creation

Status: partial, documentation and synthetic tests only; provider-account behaviour remains for human UAT.

The [Xero Accounting OpenAPI specification](https://raw.githubusercontent.com/XeroAPI/Xero-OpenAPI/master/xero_accounting.yaml) documents `PUT /Quotes`, a quote contact and reference, draft status, line items, and an idempotency-key parameter. It does not establish that Xero accepts a draft with an empty line-item array. The requested empty draft therefore remains unverified against Xero.

Xero's [idempotency guidance](https://developer.xero.com/documentation/guides/idempotent-requests/idempotency/) describes cached responses and a six-minute key lifetime. The implementation records one operation before the write, sends its stable key, never automatically retries an uncertain creation, and retains a confirmed ID before retrying reads or local linking. A delayed retry after the provider's key expiry must not create another quote.

No provider account was accessed. The user instructed implementation with synthetic tests and will test the provider behaviour in UAT. Failure and unknown results remain visible and use the manual quote-linking path; an unknown outcome must first be checked in Xero.
