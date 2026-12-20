# UI-002 My Work queue

Approved by the user on 20 December 2026 from the direct request in this session. Frontend only: no API, database,
permission, integration or workflow status change.

## Acceptance criteria

- Each work item shows the action required, customer, reference, entity, date, status and next action. Desktop uses a
  table per category; narrow screens use stacked items.
- A summary counts all work, work needing action, today's appointments, overdue, blocked, and upcoming or waiting work,
  and filters to each. Counts that cannot be complete are marked.
- Problems and their fix appear on the affected item.
- Related records are links. The next action is a button, or a link drawn as one when it opens another screen.
- Loading, empty and failed states are shown per source. Existing permission gates and entity filtering are unchanged.

## Urgency rules

Items sort by urgency, then oldest date. Sections are ordered by their most urgent item.

| State | Source of truth |
| --- | --- |
| Blocked | Draft quote failed, unconfirmed or unlinked (DEF-003); quote in the needs-attention queue; invoice match or review reason on a vWork job; request flagged invoice review or vWork job cancelled |
| Overdue | Server `OVERDUE` request flag; server `late` quote flag; follow-up date before today; assigned visit or work period whose end time has passed while still open |
| Today | Assigned visit or work period covering today in Pacific/Auckland |
| Upcoming | Assigned visit or work period starting after today |
| Waiting | Quote waiting queue; draft quote still being created or linked; request awaiting payment |

Quote preparation has no due date, so it is not overdue unless its service request is.

## Duplicates

A request is folded into another row only when both are in the same entity, linked to each other, and describe the same
step:

| Request next action | Row |
| --- | --- |
| Complete the visit | Quoting appointment |
| Complete the job | Work period |
| Prepare the quote | Quote preparation task |
| Follow up the quote, create the vWork job | Quote work with the same action |
| Create, review or send the invoice | vWork invoicing action with the same step |

The first (most urgent) matching row keeps the request reference and urgency. All other items stay listed.
