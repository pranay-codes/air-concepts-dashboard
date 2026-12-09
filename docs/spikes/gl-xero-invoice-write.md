# Spike: invoice writes and attachments

## Question and method

GL-T03: which draft invoice, lookup and attachment behaviours are supported? Official Xero documentation was reviewed on 19 November 2026. No demo or live account was accessed. Overall status: **partial**.

## Findings

- **Partial — invoice write:** [Invoices](https://developer.xero.com/documentation/api/accounting/invoices) documents invoice creation and the `DRAFT` status; [scopes](https://developer.xero.com/documentation/guides/oauth2/scopes/) lists `accounting.invoices` for writes. Creation with the planned copied quote fields remains untested.
- **Documented scope transition:** the [official Accounting OpenAPI file](https://github.com/XeroAPI/Xero-OpenAPI/blob/master/xero_accounting.yaml) lists `accounting.transactions` for invoice creation, while Xero's current [scope migration guidance](https://developer.xero.com/documentation/guides/oauth2/scopes/) marks that broad scope deprecated and identifies `accounting.invoices` as its granular replacement. This is documentation evidence, not proof of this application's actual grant or account access.
- **Partial — idempotency:** [idempotent requests](https://developer.xero.com/documentation/guides/idempotent-requests/idempotency/) documents `Idempotency-Key` for writes and expiry constraints. Endpoint-specific replay, validation errors and recovery still require a demo test. Persist the operation and key before any write; reconcile uncertain outcomes before retrying.
- **Partial — invoice lookup and sent signal:** the [invoice documentation](https://developer.xero.com/documentation/api/accounting/invoices) describes `Reference`, `SentToContact`, status, and `AmountDue`. It documents `SearchTerm` as a case-insensitive search across invoice number and reference, as well as invoice pagination. Search results must be filtered to the relevant sales invoice and its reference locally; account-specific matching, pagination, and whether each Xero UI send path changes the flag remain unverified. A search is not evidence that a prior write did not happen unless completeness is established.
- **Partial — attachments:** Xero documents up to 10 attachments per invoice, each up to 25 MB, and `IncludeOnline` for eligible sales invoices. [Attachments](https://developer.xero.com/documentation/api/accounting/attachments) says uploading a file with an existing name overwrites it. The scope is `accounting.attachments`; confirm exact binary handling and reconciliation in a demo account before enabling uploads.
- **Not confirmed — line-field fidelity and account-specific rate limits:** test quote-to-invoice tax, tracking and discounts, plus 429 handling, in a demo organisation. Do not assume copying preserves totals.

## Decision and verification required

No live-write compatibility or duplicate prevention has been demonstrated. Require sanitised Demo-organisation evidence for each write and uncertain-outcome recovery before releasing the workflow to Live. No provider request or response samples exist for this investigation.

## Documentation update, 23 November 2026

The human requested documentation-based testing. Xero's [invoice API reference](https://developer.xero.com/documentation/api/accounting/invoices) describes `SentToContact` as whether the invoice is displayed as sent in Xero, and `SearchTerm` as case-insensitive across invoice number and reference. This confirms the documented meaning of the field, not customer delivery, actual account behaviour, or the completeness of a specific search.

Xero's [quote-to-invoice instructions](https://central.xero.com/0/article/Create-an-invoice-from-a-quote) state that creating an invoice copies the quote details; when the quote has no reference, its quote number is copied into the invoice reference. The new invoice can be edited, so the copied reference alone is not an immutable or globally unique link. Duplicate, missing or changed references still require safe review. These are documentation findings, not a Demo-account test.

## Decision, 10 December 2026: first-sync invoice check

The human approved trusting a completed `SearchTerm` search with no matching reference as "not invoiced" during an entity's first sync ([GL-19](../specs/GL-19-first-sync-invoice-check.md)). The basis is the documentation above. Search behaviour on a Xero account remains **unverified**. The accepted risk is that a quote whose invoice reference contains neither the quote reference nor its number is imported to schedule although it was invoiced. This decision covers that read-only check; it does not relax the lookups that guard invoice creation.

## Addendum, 2 December 2026: invoices for completed vWork jobs

Reviewed the official [Xero accounting OpenAPI file](https://github.com/XeroAPI/Xero-OpenAPI/blob/master/xero_accounting.yaml) (version 20.1.0) for the completed-job invoicing workflow. No demo or live account was accessed, so everything below is documentation only.

- **Documented:** `PUT /Invoices` accepts an `Idempotency-Key` header. The dashboard sends it only when `XERO_INVOICE_IDEMPOTENCY_VERIFIED=true`. Creation is otherwise protected by a lookup-first ledger: search Xero by reference, require a complete result, reserve the operation, create once, and settle an unknown outcome by a lookup rather than a retry.
- **Documented:** `SentToContact` on an invoice is the signal that it has been sent. The dashboard treats `AUTHORISED` or `PAID` with `SentToContact` as invoiced, and never marks a `DRAFT`, `SUBMITTED` or unsent `AUTHORISED` invoice as invoiced.
- **Documented:** a quote has an `INVOICED` status, but no endpoint transitions it and no field links a quote to the invoice created from it. The dashboard never writes a quote status; the Xero quote status is mirrored and shown beside the workflow status.
- **Not confirmed:** whether the idempotency header is honoured on the account, the rate limits observed on the three organisations, and the line-field fidelity of invoices created without a quote. Verify these behaviours on Test before using the workflow with a Live organisation. Invoice writes are enabled by the deployed profile; no mode flag is used.
- **Decision:** partial. Deployed profiles use Xero for user-requested draft sales invoices only (never approves or sends), and only for the entity's own organisation. Local and test profiles use synthetic invoices.

## Observed validation response and correction, 2 December 2026

The user supplied a Xero response from the vWork job invoice action; identifiers and line contents are omitted here. Xero returned `ErrorNumber: 10`, `HasErrors: true`, an all-zero `InvoiceID`, and the validation message `EXCLUSIVE is not a valid value for LineAmountTypes`. The request had copied an uppercase enum into `LineAmountTypes`. Xero's [invoice API reference](https://developer.xero.com/documentation/api/accounting/invoices) and [type codes](https://developer.xero.com/documentation/api/accounting/types/) specify `Exclusive`, `Inclusive` and `NoTax` (title case). The draft was rejected; the response did not identify a created invoice.

Invoice construction now normalises quote tax-basis values to the documented spelling and serialises only those values. A response with `HasErrors` and no invoice ID is treated as a definite validation rejection, with the bounded validation message shown to the finance user and the operation recorded as failed. Any response that could still represent a created invoice remains unknown and must pass lookup reconciliation before another write. No Xero or vWork account was accessed during implementation or testing.
