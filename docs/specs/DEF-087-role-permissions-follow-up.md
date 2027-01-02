# DEF-087 role permissions and scheduling details follow-up

Status: approved by the user on 3 January 2027. Source: user request and clarifications on 2 January 2027; builds on DEF-087.

## Prompt contract

Goal: simplify schedule details and make effective permissions independent of the legacy Standard User and Financial Admin types. Keep those stored role values for existing accounts. Preserve the Director exception and entity isolation in DEF-087.

- Show contact details clearly in schedule details, including legacy free-text contacts, without losing information. Remove unnecessary explanatory copy while retaining actionable errors and meaningful status.
- Show and allow New Request to users with service requests write access.
- Allow users with write access to service requests or forecasting to start Sync Workflows for authorised entities. An authorised sync runs the whole app workflow, including forecast steps.
- Trace legacy role checks across backend and frontend against individual module permissions and preserve applicable record and entity restrictions. Do not silently grant unrelated module access or expose protected information through shared responses or sync status.

Failure modes: role-dependent denials despite write permission; unintended access to other entities or protected data; sync steps silently skipped; information lost when displaying contacts; exposing operational errors as success.

## Plan and definition of done

1. Inventory role-dependent decisions and map them to module permissions, Director-only administration, or existing record and entity rules. Identify affected files and any unresolved action-to-module mappings before changes.
2. Write requirement-labelled negative and positive tests, including both legacy roles with identical permissions, direct API calls, denied and cross-entity cases, global sync steps, and scheduling contact presentation.
3. Update relevant security policies, workflow services, workspace controls, scheduling presentation and tests. Keep provider credentials and existing accounts unchanged. Record any contract or migration changes separately for review.
4. Run targeted backend and frontend tests, lint, typecheck, build and applicable contract checks; record commands and results. Review the diff, seek independent review, open a PR against main and report CI and Test acceptance status without merging or deploying.

Done means the acceptance criteria above are verified, failures and unrun checks are reported, and an unmerged PR is available for review. CI and human Test acceptance remain separate gates.
