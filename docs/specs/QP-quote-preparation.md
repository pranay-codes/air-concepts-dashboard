# Spec pack: quote preparation and quote editor

- Status: approved
- Approved by / date: Pranay Narotam, 18 December 2026 (request and implementation plan)
- Notion page URL: none; the source is the human's request in the implementation session.
- Notion last-edited date: not applicable

## Goal
Capture quote lines on site, keep them on the service request, and put them into the Xero draft quote without retyping.

## Requirement IDs and acceptance criteria
- QP-01: line editor with multiline descriptions that grow, are never truncated and are refused above 4,000 characters; add, remove, duplicate, reorder.
- QP-02: "Quote needed" on a request visit shows Quote details; incomplete pricing saves; no Quotes access is needed.
- QP-03: details are saved per visit, reloadable, editable, never overwritten by another visit, and prefill Create draft quote.
- QP-04: the automatic draft carries the visit's lines, in order, as a Xero Draft that is not sent.
- QP-05: visits whose lines are on a hand-made quote are linked to it; ids of another request are refused.
- QP-06: one live quote per request; retries never create a second quote.
- QP-07: usable on desktop, tablet and mobile; subtotal, GST and total shown, rounded per line.

## Confirmed decisions (human, 18 December 2026)
1. The Xero draft is created automatically on completion. This replaces the request's "saving must not automatically create a quote".
2. Capturing needs Scheduling write, so it can cause a draft containing the prices typed, without Quotes write.
3. A missing quantity or price is left out of the Xero line.
4. A later visit on a request that has a quote saves its details only.
5. Editing saved details does not update Xero.
6. Saved prices are visible to anyone who can see the visit or request.

## Out of scope
Updating an existing Xero quote; sending quotes.

## External dependencies needing a spike
| Capability | Spike note (docs/spikes/) | Status |
|---|---|---|
| Line breaks, long descriptions, unpriced lines on quotes | qp-xero-quote-line-text.md | unverified |

## Test plan
Named `qp0N_` backend tests and `QP-0N` frontend and Playwright tests. PostgreSQL coverage runs in CI.
