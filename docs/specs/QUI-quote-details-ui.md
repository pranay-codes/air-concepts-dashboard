# Spec pack: quote details and linked quote UI

Source: human task, 19 December 2026. No pricing, permission or workflow rule changes.

## Requirements
- QUI-01: a compact line editor, a table when wide and cards when narrow, shared by every place that edits quote lines. Empty state "No quote items added." with "Add line item"; a new line's description takes focus.
- QUI-02: an unknown price differs from zero. While any line is unpriced the subtotal is labelled as covering priced items only.
- QUI-03: the character count appears from 90% of the 4,000 limit.
- QUI-04: move up, move down, duplicate and remove sit in a per-line menu usable by keyboard; Escape closes it without closing the dialog.
- QUI-05: the guidance on a visit says whether a draft quote will be created, or that the existing quote is not replaced.
- QUI-06: superseded by SCHED-ACT (PR #208): the visit actions, their confirmations and validation follow that design. QUI-05 also applies to the completion confirmation.
- QUI-07: a linked quote on a request shows the descriptions of its Xero line items instead of its amount, with Show more / Show less. "No description provided." when the lines have none.
- QUI-08: Remove Quote sits in the quote's actions menu and keeps its confirmation.

## Data (approved 19 December 2026)
`work_items.quote_description` (nullable text) is filled by the quote sync and dashboard quote edits from line items already read; no extra Xero calls. Null means not read since the column was added and shows "Description not yet synced from Xero." Existing quotes fill at the next full quote read, which runs at least daily. No cursor reset.

## Unverified
That the Xero quote list returns line items for every quote has not been confirmed against a Xero organisation (see docs/spikes/gl-xero-quotes-contacts.md). If it omits them, those quotes stay "not yet synced" until opened and saved.
