# Spike: what address opens a Xero quote or sales invoice for editing?

## Method
- Documentation and web search only, 14 December 2026. No Xero account was used.

## Findings
- Xero's `xero-mcp-server` source (`src/consts/deeplinks.ts`) publishes **view** links only: `/app/{shortcode}/invoicing/view/{id}` and `/app/{shortcode}/quotes/view/{id}`.
- Xero's deep-link documentation pages render in JavaScript; only their titles could be read.
- No source was found for a quote edit address.
- Third parties show sales invoice edit addresses (`/app/invoicing/edit/{id}` and the older `AccountsReceivable/Edit.aspx?InvoiceID={id}`). None is official.

## Decision
- Human decision, 14 December 2026: ship `https://go.xero.com/app/{shortcode}/quotes/edit/{id}` and the matching `invoicing/edit` address **unverified**, and confirm them at UAT retest. The short code segment is left out where none is known.
- To verify on the Test organisation: open **Edit in Xero** for a draft quote and a draft invoice, and confirm each lands on the editable record. Also try an accepted quote and a paid invoice, which Xero may not allow to be edited.
- If a link fails, change the path in `ExternalLinks.xeroEdit` and in `ScheduleForm.tsx`.

## Date
- 2026-12-14

## Evidence
- https://raw.githubusercontent.com/XeroAPI/xero-mcp-server/main/src/consts/deeplinks.ts (read 14 December 2026)
- https://developer.xero.com/documentation/guides/how-to-guides/deep-link-xero/ (title only)
