# GL-19: first-sync invoice check

Approved by the human on 10 December 2026.

## Problem

On an entity's first sync, each accepted quote inside the backfill window is checked for an existing invoice. The deployed lookup never reported "no invoice", so one quote that had not been invoiced failed the run with `QUOTE_SYNC_INVOICE_CHECK_REQUIRED`. The first sync could never succeed.

## Acceptance criteria

1. A sales invoice that is not voided or deleted, and whose reference contains the quote's reference or number, means the quote is invoiced and is not imported.
2. A search read to its last page with no such invoice means the quote is not invoiced. It is imported as To Schedule and the sync continues.
3. A quote with no usable reference or number remains unchecked and fails the run.
4. Inconsistent invoice search pages fail the run with `INVOICE_LOOKUP_INCOMPLETE`.
5. There is no flag or setting that turns criterion 2 off.

## Out of scope

Invoice creation and its duplicate guard, manual invoice linking, and frontend messages.

## Risk and verification

Xero's search behaviour is unverified against an account (see [the spike note](../spikes/gl-xero-invoice-write.md)). A quote invoiced without its reference or number on the invoice will be imported as To Schedule. After deployment to Test, run a sync for an entity that has not synced successfully and review the imported items.
