# DEF-005: appointment template and automatic vWork job

The UAT defect and human clarifications on 13 December 2026 specify the flow: when a standard user completes a service-request quoting appointment with Quote needed, show all available vWork templates and let them choose one. Save the choice. When the linked Xero quote is accepted, sync automatically creates the vWork job using that exact template and the quote, visit findings and appointment notes. The pre-existing entity default remains a fallback for older visits with no recorded choice.

## Plan and definition of done

- `ScheduleService`, `SchedulingController`, and `VisitOutcome` / `ScheduleForm`: list provider templates, handle unavailable or empty results, validate and save the selection.
- `AutomaticVworkJob`: carry the saved choice through to the existing provider validation, reservation, group ownership and duplicate lookup safeguards.
- Add DEF-005 tests for standard-user selection, unavailable templates, provider validation, selected-template propagation and existing default fallback. Run targeted backend and frontend tests, typecheck, lint, build and API checks; document remaining CI and provider verification.
- Preserve entity access checks, do not blindly retry uncertain provider writes, and leave provider account behaviour to Test acceptance. No deployment or hosted database access.
- When the provider list is empty or unavailable, permit visit completion with an explicit manual-recovery message; when a list is available the user selects a template.
