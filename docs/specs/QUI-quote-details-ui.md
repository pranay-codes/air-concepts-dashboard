# Spec pack: quote details and linked quote UI

Source: human task, 19 December 2026. Frontend presentation only; no pricing, permission or workflow rule changes.

## Requirements
- QUI-01: a compact line editor, a table when wide and cards when narrow, shared by every place that edits quote lines. Empty state "No quote items added." with "Add line item"; a new line's description takes focus.
- QUI-02: an unknown price differs from zero. While any line is unpriced the subtotal is labelled as covering priced items only.
- QUI-03: the character count appears from 90% of the 4,000 limit.
- QUI-04: move up, move down, duplicate and remove sit in a per-line menu usable by keyboard; Escape closes it without closing the dialog.
- QUI-05: the guidance on a visit says whether a draft quote will be created, or that the existing quote is not replaced.
- QUI-06: "Mark visit complete" is the primary action on a visit; validation problems show beside it; "Cancel commitment" is separated and confirmed.
