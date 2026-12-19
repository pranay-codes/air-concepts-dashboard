# Spec pack: one place to view and edit quotes

- Status: approved
- Approved by / date: Pranay Narotam, 18 December 2026 (request, three decisions and implementation plan)
- Notion page URL: none; the source is the human's request in the implementation session.

## Goal
The service request gives a short quote summary, Scheduling captures assessment details, and the Quotes page is where a quote is read and edited. No new workflow stages, statuses or transitions.

## Requirement IDs and acceptance criteria
- QV-01: the service request shows reference, status, description, expiry, assigned user and applicable actions for each quote; no amounts or line editing; Remove sits in an actions menu. Amended 19 December 2026 by QUI-07 and QUI-08 (QUI-quote-details-ui.md).
- QV-02: before a Xero quote exists, the request offers Edit quote details (saved to the existing records) and Create draft quote (prefilled from them).
- QV-03: the quote page is read-only by default and shows number, status, customer, billing and site addresses, quote and expiry dates, assigned user, linked request, appointments, vWork job and invoice, lines with line breaks preserved, subtotal, GST and total.
- QV-04: a person with Quotes write access edits a Draft quote's lines and expiry date with the existing line editor; the change is written to Xero. A failed save keeps what was typed.
- QV-05: once a live quote exists, visit quote details cannot be edited; Scheduling links to the quote instead.
- QV-06: lines captured by a later visit that are not on the quote can be added in the editor. Nothing is written until Save.
- QV-07: navigation request ↔ quote ↔ appointment, quote → Xero, scheduling → quote; usable on desktop, tablet and mobile.

## Confirmed decisions (human, 18 December 2026)
1. Dashboard editing is for Draft quotes only. Other statuses are read-only.
2. Quotes write access is enough to edit; Standard Users still get no Xero link.
3. A later visit's lines are added to the quote by a person in the editor.
4. Later-visit lines when the quote is Sent or Accepted are out of scope: they are saved and shown read-only.

This replaces decision 5 of QP-quote-preparation.md once a quote exists, and its "updating an existing Xero quote" exclusion for Drafts.

## Out of scope
Sending quotes; editing contact, quote date, discounts or currency; database changes.

## External dependencies needing a spike
| Capability | Spike note (docs/spikes/) | Status |
|---|---|---|
| Updating an existing Xero quote | qv-xero-quote-update.md | unverified |

## Test plan
Named `qv0N_` backend tests and `QV-0N` frontend and Playwright tests. PostgreSQL coverage runs in CI.
