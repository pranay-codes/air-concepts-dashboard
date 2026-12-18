# SR new request action

Status: approved by the user on 18 December 2026. The user supplied the objective and approved this implementation scope.

## Goal and constraints
- SR-ACTION-01: Offer a prominent + New Request action alongside the Requests heading and in its empty state, without duplicate primary actions in a viewport.
- SR-ACTION-02: Offer authorised users a global action from the shell, reusing the existing creation form and preserving entity selection, permissions, unsaved-change protection and creation behaviour.
- SR-ACTION-03: Keep the action usable on desktop, tablet and mobile without obscuring navigation or content. Use existing brand styling and accessible control states. Consider a keyboard shortcut and sticky mobile action where appropriate.

## Plan and definition of done
Update the Requests page, workspace shell and a shared action component; add focused tests for the global action, permission checks and empty state. Validate frontend tests, lint, typecheck, build and responsive browser views. Record screenshots, results and limitations in a PR against main. No API or business-rule changes.
