# DEF-087 permission contract for review

Status: proposed for human contract review. The approved requirements are in [DEF-087.md](DEF-087.md). No schema or API change is active yet.

## Data contract

- `module_permissions`: `(user_id, module_id)` primary key; `user_id` references `staff_users(id)`; `module_id` is a stable lowercase identifier; `level` is `READ_ONLY` or `READ_WRITE`. An absent row means `NO_ACCESS`. An explicit no-access selection removes the grant. No rows are created for Directors, whose access is determined from their current active role at request time.
- `module_permission_audit`: immutable append-only records with affected user ID, module ID, old level, new level, actor ID and timestamp. The old or new level may be `NO_ACCESS`. Store each actual change in the same database transaction as the grant change. Retain history even if a grant is removed; protect referenced users from deletion.
- Both tables have row-level security enabled; revoke access from public, anon and authenticated roles. Grant the backend service role only the operations needed. Add no grants based on names or legacy roles, so existing non-Directors start at no access until configured. No data is deleted or altered by migration.
- The backend owns the module registry and provides stable IDs and display groups to clients. Unknown modules and unknown permission levels are rejected. A missing or inactive caller is denied; an active Director gets full access, including newly registered modules.

## HTTP contract

- `GET /api/v1/permissions/modules`: authenticated active user; returns module IDs, labels and groups, and the caller's current effective permission for each. Director entries return `READ_WRITE`. Send `Cache-Control: no-store`.
- `GET /api/v1/permissions`: Director only; returns the registered users, module catalogue and current effective matrix, including locked Director cells and explicit `NO_ACCESS` for missing rows. Users are identified by ID, with display names for presentation only. Send `Cache-Control: no-store`.
- `PUT /api/v1/permissions`: Director only; accepts a list of `{userId, moduleId, level}` changes. Validate the entire request, reject duplicate cells, unknown or inactive identities, unknown modules, invalid levels and attempts to alter Director access; commit all changes and audit records atomically or none. Return the resulting effective cells. Concurrent updates require a version or equivalent optimistic concurrency check to prevent silent loss of another Director's edits.
- Existing `/api/v1/me` and entity-selection endpoints remain available to active authenticated users as bootstrap endpoints, without disclosing protected module records. Permissions are looked up from the database for each protected request; server-side access cannot depend on cached frontend state or JWT role claims.

## Enforcement and rollout

Map every controller operation to its protected module and read/write requirement, with deny-by-default for unmapped operations. Do not assume GET is always read-only or POST always writes: classify exports, provider sync, lookups and side effects explicitly. Preserve webhook and OAuth callback authentication. Keep existing entity and record authorisation and workflow-specific checks except where they incorrectly make a page permission depend on a role.

Shared endpoints and responses such as scheduling, service requests, My Work, Overview, linked records and sync must exclude fields and records belonging to inaccessible modules. A scheduling-only user must not gain financial or service records through calendar choices, detail, search or linked-record APIs. Denied requests return 403 without protected information.

The initial migration creates empty grants: all non-Directors lose protected-module access until a Director assigns it. This is an intentional deny-by-default cutover, requires coordination before enabling the feature, and does not encode the illustrative named matrix. Audit history is retained on rollback; a compensating release would remove enforcement without deleting permission records.

## Review points

Verify endpoint mappings and the module registry against every current destination and protected response. Review the generated OpenAPI snapshot and the forward-only migration when produced, including the grants, RLS and atomic audit transaction. Test active-session revocation, Director exceptions, mixed-module exposure and concurrency. The CI migration path remains the only path to a hosted database.
