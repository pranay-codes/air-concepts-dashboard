# QV: updating an existing Xero quote

Status: unverified. Documentation only; no Xero account was used. Awaiting human UAT on the Test organisation.

## Question and method
Can the dashboard update the lines and expiry date of an existing quote? The Xero Accounting OpenAPI (`XeroAPI/Xero-OpenAPI`, `xero_accounting.yaml`, version 21.0.0) and the developer quotes page were read on 18 December 2026. The developer page renders in JavaScript and yielded only its title.

## Documented
- `POST /Quotes/{QuoteID}` (`updateQuote`) takes a `Quotes` wrapper, accepts `Idempotency-Key` and returns the updated quote; 400 is a validation failure. The example sends `Contact.ContactID` and `Date`.
- Scope `accounting.transactions` in the spec; the dashboard already requires its granular quote write scope for draft creation.
- `SubTotal`, `TotalTax`, `Total`, `TotalDiscount` and `UpdatedDateUTC` are read-only. Lines carry `LineItemID`. `DiscountAmount` applies to quotes.

## Not documented
- Which statuses can be edited.
- Whether lines omitted from an update are deleted, and whether omitted header fields are blanked.
- How lines are matched.

## Decision
Edit Draft quotes only. Send every existing header and line field back, keeping `LineItemID`, so nothing depends on what Xero does with omissions. Never retry automatically. Quotes with discounted lines are edited in Xero.

## To verify in UAT
- Edit, add, remove and reorder lines on a Draft quote: Xero shows exactly the saved lines, with none duplicated.
- Title, summary, terms, reference, branding theme, account codes and tracking are unchanged.
- A new line with no account code is accepted with `TaxType=OUTPUT2`.
- A line with no price is accepted.
