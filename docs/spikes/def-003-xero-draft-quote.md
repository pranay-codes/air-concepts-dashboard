# DEF-003: Xero draft quote creation

Status: partial. Rejection behaviour was verified on the Test organisation; acceptance of the corrected payload is still awaiting human UAT.

The [Xero Accounting OpenAPI specification](https://raw.githubusercontent.com/XeroAPI/Xero-OpenAPI/master/xero_accounting.yaml) documents `PUT /Quotes`, a quote contact and reference, draft status, line items, and an idempotency-key parameter.

## Observed on the Test organisation (13 December 2026)

The first UAT attempt sent `Contact`, `Reference`, `Status: DRAFT` and `LineItems: []` with no `Date`. Xero returned HTTP 400 `ValidationException` with:

- `Date cannot be empty`
- `Description for line items cannot be empty`

These came from the `provider_api_audit` record for that call, read through read-only access to Supabase Test. So Xero requires a quote date and does not accept a quote with no line items. The operation was correctly recorded as `FAILED / XERO_QUOTE_REJECTED`; no quote was created.

## Corrected payload

The OpenAPI spec says an omitted `Date` defaults to today, but the organisation rejected it, so the draft now sends every validated value explicitly:

| Field | Value | Basis |
|---|---|---|
| `Contact.ContactID` | the request's linked Xero contact | required |
| `Date` | today on the Pacific/Auckland business calendar | rejected when absent |
| `Status` | `DRAFT` | |
| `Reference` | service-request reference, e.g. `SR-0011` | defect requirement |
| `Title` | `Service request <reference>` (max 100) | makes the draft easy to find in Xero |
| `LineItems` | one line with only `Description: Service request <reference>` | rejected when empty; the spec documents a line with just a description and no quantity or unit amount |

`CurrencyCode` and `LineAmountTypes` are omitted so the organisation's defaults apply; a guessed value could itself be rejected. No quantity, price, account or tax type is sent, so account and tax validation do not apply and the draft stays unpriced for the Financial Admin to complete. This is the closest valid form of "leave the line items empty". Acceptance of this payload is still unverified until the human retests in UAT.

## Idempotency

Xero's [idempotency guidance](https://developer.xero.com/documentation/guides/idempotent-requests/idempotency/) describes cached responses and a six-minute key lifetime. The implementation records one operation before the write, sends its stable key, never automatically retries an uncertain creation, and retains a confirmed ID before retrying reads or local linking. A delayed retry after the provider's key expiry must not create another quote.

Failure and unknown results remain visible and use the manual quote-linking path; an unknown outcome must first be checked in Xero.
