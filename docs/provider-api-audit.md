# Provider API audit operations

The backend stores best-effort diagnostics for Xero and vWork HTTP calls in `public.provider_api_audit`. Records use a common format; a null HTTP status denotes a transport or response-capture failure. The database is not exposed through an application endpoint. Correlation IDs identify individual attempts, not entire user journeys, and entity IDs are currently unset when the transport lacks trusted entity context.

`dashboard.provider-audit.retention-days` defaults to 30 and accepts 1 through 3650; set `DASHBOARD_PROVIDER_AUDIT_RETENTION_DAYS` to override it. `dashboard.provider-audit.cleanup-interval-ms` defaults to 300000 (five minutes). Each cleanup deletes up to 10000 records older than the cutoff, so a backlog can take multiple runs. The service account requires the migration's table grants.

For a hosted environment, the optional Parameter Store key `backend/audit/retention-days` is passed to the backend at deployment; use the existing parameter setup process for the appropriate environment. A setting change takes effect on the next backend deployment or restart with updated runtime configuration.

Only allowlisted diagnostic values are stored. OAuth bodies, attachments, unknown formats, invalid or oversized bodies, credentials, query strings, free-text provider errors, customer details and financial values are omitted. A null body means it was absent or omitted; it does not distinguish those cases. Auditing is best-effort and is not a ledger of guaranteed delivery: a bounded in-memory queue prevents database delays from blocking provider calls. A full queue, an abrupt shutdown or a storage failure can lose records. Failures are logged without payload or exception details and do not trigger provider retries.

These records begin only after deployment. They cannot reconstruct the cause of an earlier request, and an HTTP response alone does not prove whether an ambiguous provider write took effect.
