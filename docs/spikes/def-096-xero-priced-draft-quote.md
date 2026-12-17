# DEF-096: priced draft quote in Xero

Status: unverified. Documentation-based only; awaiting human UAT on the Test organisation.

The [Xero Accounting OpenAPI specification](https://raw.githubusercontent.com/XeroAPI/Xero-OpenAPI/master/xero_accounting.yaml) documents on `PUT /Quotes`: `ExpiryDate`, `LineAmountTypes` (`EXCLUSIVE`, `INCLUSIVE`, `NOTAX`) and line items with `Description`, `Quantity`, `UnitAmount`, `TaxType` and `AccountCode`.

| Field | Value sent | Basis |
|---|---|---|
| `ExpiryDate` | chosen on the form; default 14 days, set per organisation | DEF-096 |
| `LineAmountTypes` | `EXCLUSIVE` when lines are priced | unit prices are entered excluding GST |
| `TaxType` | `OUTPUT2`, property `dashboard.xero.quote-sales-tax-type` | NZ "GST on Income"; not confirmed for this organisation |
| `AccountCode` | omitted | the Financial Admin can set it in Xero |

The other fields and idempotency behaviour follow [DEF-003](def-003-xero-draft-quote.md). If Xero rejects the payload, the operation is recorded as `FAILED / XERO_QUOTE_REJECTED` and no quote is created.

## To verify in UAT
- The quote is accepted with `TaxType=OUTPUT2` and no account code.
- Totals show GST on top of the entered unit prices.
- The expiry date shows as chosen.
