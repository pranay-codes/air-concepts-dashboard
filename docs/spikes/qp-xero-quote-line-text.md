# QP: quote line text and unpriced lines in Xero

Status: unverified. No Xero call was made; awaiting human UAT on the Test organisation.

The dashboard assumes:
- A line `Description` keeps its line breaks (`\n`).
- A description may be up to 4,000 characters.
- With `LineAmountTypes=EXCLUSIVE`, a line may omit `UnitAmount`, or both `Quantity` and `UnitAmount`; `TaxType` is sent only on priced lines.
- Xero rounds each line and its GST to the cent. The dashboard's total is an estimate; `dashboard.xero.quote-sales-tax-rate` (15) must match `quote-sales-tax-type` (`OUTPUT2`).

If Xero rejects a payload, the attempt is recorded as `XERO_QUOTE_REJECTED`, no quote is created, and the saved lines still prefill Create draft quote.

## To verify in UAT
- A description with blank lines and bullet points reads the same in Xero and on the quote PDF.
- A 4,000-character description is accepted.
- A draft with one priced line, one line with a quantity only and one description-only line is accepted.
- Subtotal, GST and total match the dashboard.
