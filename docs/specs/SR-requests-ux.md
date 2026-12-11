# Spec pack: SR-UX — Requests and New request usability

- Status: approved (the human supplied the brief and asked for implementation and a PR, 11 December 2026)
- Approved by / date: Pranay Narotam, 11 December 2026
- Notion page URL: not used (requirements supplied directly by the human in the session)

## Goal
Make the Requests list and the New request form quick to use every day, using patterns already in the application. Business rules, permissions and data are unchanged.

Extends [SR-service-request.md](SR-service-request.md) (SR-FR-01, 11, 20, 21).

## Requirement IDs

### Requests list
- SR-UX-01 A row that needs attention (overdue, unassigned, quote decision, invoice review, cancelled job) is visibly marked, in text as well as colour. A request waiting on the signed-in user says "You".
- SR-UX-02 Each row shows the reported issue, time in status and any other open quotes or jobs.
- SR-UX-03 The list sorts by time in status (default, longest first, as before), customer or reference, across all pages. Table headers show the direction; small screens use a "Sort by" control.
- SR-UX-04 The list states how many results are shown, offers "Clear filters", explains empty results and shows when it is refreshing.
- SR-UX-05 The next action opens the request. Returning to the list keeps filters and sort and returns focus to that row.

### New request
- SR-UX-06 The form is a side drawer with a fixed action bar, grouped in the order of a customer call: Customer (mobile, phone, then email), Site and issue, Handling.
- SR-UX-07 Optional fields say so. Invalid submission moves focus to the first invalid field. An unusable email is reported when the field is left.
- SR-UX-08 When more than one entity is available and the list shows all entities, the user chooses the entity; none is preselected.
- SR-UX-09 The possible-duplicate warning sits with the site address and can open the other request, after confirming that typed details will be discarded.
- SR-UX-10 The default owner is named. After creation the request opens with a confirmation.
- SR-UX-11 Typed details are protected against Cancel, Escape and closing or reloading the browser tab.

## API
`GET /api/v1/service-requests` gains two optional query parameters. Both are enums, so no text reaches the SQL.

| Parameter | Values | Default |
|---|---|---|
| `sort` | `WAITING`, `CUSTOMER`, `REFERENCE` | `WAITING` |
| `direction` | `ASC`, `DESC` | `DESC` |

`WAITING DESC` (longest in status first, closed requests last) is the previous order. No migration, no change to permissions or entity scoping.

## Out of scope
The request detail page (other than the confirmation after creation), My Work, the Director overview, saved views.

## Test plan
| Requirement | Test |
|---|---|
| SR-UX-01 to 05 | `ServiceRequests.test.tsx` |
| SR-UX-03 | `ServiceRequestServiceTest` (unit), `ServiceRequestPersistenceTest` (CI only), `OpenApiSnapshotTest` |
| SR-UX-06 to 11 | `ServiceRequests.test.tsx`, `e2e/service-requests.spec.ts` |
