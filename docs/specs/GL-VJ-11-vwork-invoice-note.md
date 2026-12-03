# GL-VJ-11: Add the Xero invoice number to completed vWork jobs

## Goal

When a Finance Admin creates a draft invoice for a completed vWork job or links an existing Xero sales invoice to it, add a note to the vWork job containing the human-readable Xero invoice number.

## Prompt contract

- **Goal:** Put the Xero invoice number on the completed vWork job as `invoice - {number}` after the dashboard confirms the invoice link.
- **Constraints:** Keep the existing entity-specific Xero checks, completed-job and Finance role checks, persisted vWork note queue, retry behavior and idempotency. Do not add a database migration or change public API contracts.
- **Failure behavior:** A rejected invoice or failed job link queues no note. A vWork delivery failure does not reverse a confirmed invoice or link; keep the note retryable. Never substitute the Xero UUID or invoice reference for the invoice number.

## Requirements

- **GL-VJ-11**: After a Xero invoice is confirmed and linked to a completed vWork job, queue a vWork note with the exact format `invoice - {Xero invoice number}` (for example, `invoice - INV-00001`). Use the Xero invoice number, never its internal UUID or reference.
- The note is delivered through the existing persisted, idempotent vWork note workflow. A note delivery failure does not undo a confirmed invoice or link and remains retryable.
- Note delivery is always attempted when the vWork connection is configured; there is no `VWORK_NOTES_ENABLED` flag or disabled delivery outcome.
- The note is queued for both draft invoice creation and manual linking of an existing invoice. Existing workflow notes for sent invoices remain supported and use the same body format.
- No note is queued before Xero confirms the invoice and the job link is recorded.

## Acceptance criteria

- Creating a draft invoice queues and delivers `invoice - INV-00001` using the Xero invoice number.
- Manually linking a draft Xero invoice to a completed vWork job queues and delivers the same format.
- A sent invoice linked to the job continues through the existing invoiced note path, with the same format.
- Repeated delivery does not add duplicate notes, and a vWork delivery failure does not change the invoice result.
- When Xero provides no invoice number, the note says `invoice - number pending`; it does not substitute the invoice UUID or reference.

## Scope

This is a backend-only change. It does not alter Xero invoice creation, approval, sending, entity access, API contracts, or database schema.

## Definition of done

- Creation and manual-link paths queue the exact requested format from the Xero invoice number, including sent invoices.
- A unit test covers each path and the existing retry tests prove duplicate delivery is reconciled safely.
- The focused backend tests and backend package build pass; the change is opened as a PR and not merged.
