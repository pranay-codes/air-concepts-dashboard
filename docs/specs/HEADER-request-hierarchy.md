# HEADER request and system-action hierarchy

Status: the human supplied the brief and requested implementation and a PR on 18 December 2026. This amends SR-ACTION-01: the request action is global rather than beside the Requests heading.

## Prompt contract
- HEADER-01: Show one primary New Request action in a consistent shell position, including Requests and its empty state, for users already authorised to create. Reuse the request form, permissions, entity selection and unsaved-change protection.
- HEADER-02: Make Sync Workflows secondary, with an icon and existing progress, success and failure feedback. Show compact Xero status and put connection details and sync timestamps behind accessible disclosures.
- HEADER-03: Keep entity selection and creation prominent at desktop, tablet and mobile sizes without overlap or horizontal scrolling; preserve touch targets and keyboard operation.
- Preserve existing business logic and server authorisation. Failure modes: duplicate actions, wrong entity, permission leakage, lost unsaved work, obscured controls, unavailable failure information.

## Plan and definition of done
Update workspace shell, entity selector, sync presentation, request page and shared CSS; cover cross-page create, read-only roles, disclosure and sync states, mobile layout and large text. Run relevant frontend unit tests, lint, typecheck, build and Chromium responsive checks. Include synthetic before-and-after screenshots and test evidence in a PR to main; report outstanding review and browser/device coverage.
