# Specification: select a vWork template before job details

Status: approved by the human on 1 December 2026.

Follow-up approved 1 December 2026: present the minimum customer, contact details, address and job description, prefilled from the quote and its linked contact where available; omit coordinates. User can correct missing details. Show failures, preserve uncertain-outcome review and avoid automatic retry. The customer street address is a suggested value, not proof of the job site. Until a template step mapping is established, address and contact details are included in the job note; template steps remain inherited.

## Goal and scope

For an accepted quote at To schedule, Create vWork job first displays the available saved vWork templates. The user selects one, reviews the quote-derived job details, and submits the job using that template. Support templates shared across entities while retaining group-based ownership and the existing price and uncertain-outcome safeguards.

## Proposed acceptance criteria

- GL-TEMPLATE-01: An authorised user sees template names retrieved from all pages of the vWork template list before job details. A selection is required; empty, loading and failure states are distinct and retryable.
- GL-TEMPLATE-02: Selection is sent by stable template ID and checked server-side against a fresh provider list. Template names and other provider data are not used to infer entity ownership.
- GL-TEMPLATE-03: The entity must have exactly one mapped vWork group for job creation. The group is resolved server-side and sent in the job request. A missing or ambiguous mapping blocks creation with a clear message.
- GL-TEMPLATE-04: The server rechecks connection, role, work item and group mapping before reservation and confirmation. A found or created job is linked only if its returned groups resolve exclusively to the intended entity. Uncertain external writes remain pending review and are never automatically repeated.
- GL-TEMPLATE-05: Templates may contain inherited invoice information and prices. Existing live-creation feature gating and documented price controls remain in place; listing templates does not establish their safety.
- GL-TEMPLATE-06: Entity switching and late responses cannot expose stale selections; user-entered details survive recoverable failures. No real provider writes are used in tests.

## Proposed API contract

- Add an entity- and work-item-scoped `GET /api/v1/entities/{entityId}/work-items/{itemId}/vwork-templates` returning `{ "templates": [{ "id": "123", "name": "Installation" }] }`. It applies the same active role, service-manager, entity and stage checks as the existing draft route; responses are `no-store`. It reports provider errors without exposing credentials or raw responses.
- Keep the existing job-draft and job-create routes. `templateId` in the create request is a provider template ID. Resolve the group server-side; do not accept a group or tenant ID from the browser.
- Pagination must be bounded, validate page metadata, reject duplicate IDs and fail closed on incomplete or inconsistent responses.

## Definition of done

Document the provider evidence and unresolved account behaviour; add synthetic adapter, authorization, entity-isolation, completion, failure and UI tests; regenerate and check the API contract; run relevant backend and frontend checks; obtain independent review, CI results and Test acceptance as required by the repository. Report any checks not run.
