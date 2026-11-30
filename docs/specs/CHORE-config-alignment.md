# Spec pack: configuration alignment

Source: human instruction, 1 December 2026, after job creation failed with `XERO_SCOPE_REQUIRED`. The plan was approved by the human in the same session.

## Problem

Several backend switches used dotted internal names, were missing from `.env.EXAMPLE` and could not be set on a deployed environment. Two variable names (`DASHBOARD_VWORK_MODE`, `DASHBOARD_DIAGNOSTICS_XERO_*`) did not take effect from the local `.env`. The configuration reference was out of date.

## Requirements and acceptance criteria

| ID | Requirement | Acceptance criteria |
|---|---|---|
| CFG-01 | Every backend setting has one `UPPER_SNAKE` variable. No setting name contains `green-line`. | The names in the table below reach the application. Old `dashboard.green-line.*` names stop startup with a message that names the replacement and prints no values. |
| CFG-02 | A setting behaves the same in the local `.env`, a shell and a deployed host. | Each variable is mapped in `application.yml`. Defaults are unchanged. |
| CFG-03 | Test and Live can set the same workflow switches through Parameter Store. | `deploy-backend.sh` and `setup-parameters.py` cover each switch for both environments. Xero diagnostics stay Test only. A rollback to an older image keeps the vWork mode. |
| CFG-04 | The documentation matches the code and drift is detected. | A test fails when a variable is missing from `.env.EXAMPLE`, `docs/configuration.md` or the deployment lists. |
| CFG-05 | An unusable switch value is stopped before it reaches the application. Added after a Test deploy failed because the financial year month held `true`. | `setup-parameters.py` refuses the entry, asks up to three times, then writes nothing. `deploy-backend.sh` refuses before any container change, lists every unusable parameter and prints no value. |

## Names

| Old name | Variable | Default | Parameter Store, under `backend/` |
|---|---|---|---|
| `dashboard.green-line.xero.read-enabled` | `XERO_QUOTE_WORKFLOW_ENABLED` | `false` | `xero/quote-workflow-enabled` |
| `dashboard.green-line.xero.write-enabled` | `XERO_INVOICE_WRITE_ENABLED` | `false` | `xero/invoice-write-enabled` |
| `dashboard.green-line.xero.attachments-write-enabled` | `XERO_ATTACHMENT_WRITE_ENABLED` | `false` | `xero/attachment-write-enabled` |
| `dashboard.green-line.xero.invoice-mode` | `XERO_INVOICE_MODE` | `disabled` | none: `mock` needs the `local` or `test` profile |
| `dashboard.green-line.xero.quote-accept-mode` | `XERO_QUOTE_ACCEPT_MODE` | `disabled` | none: same reason |
| `dashboard.green-line.sync.enabled` | `WORKFLOW_SYNC_ENABLED` | `true` | `workflow/sync-enabled` |
| `dashboard.forecast.sync.enabled` | `FORECAST_SYNC_ENABLED` | `true` | `forecast/sync-enabled` |
| `dashboard.forecast.financial-year-start-month` | `FORECAST_FINANCIAL_YEAR_START_MONTH` | `4` | `forecast/financial-year-start-month` |
| `DASHBOARD_VWORK_MODE` | `VWORK_MODE` | unset | `vwork/mode` |
| `dashboard.vwork.job-creation-enabled` | `VWORK_JOB_CREATION_ENABLED` | `false` | `vwork/job-creation-enabled` |
| `DASHBOARD_DIAGNOSTICS_XERO_ENABLED` | `XERO_DIAGNOSTICS_ENABLED` | `false` | `diagnostics/xero-enabled` (Test only) |
| `DASHBOARD_DIAGNOSTICS_XERO_INCLUDE_BODIES` | `XERO_DIAGNOSTICS_INCLUDE_BODIES` | `false` | `diagnostics/xero-include-bodies` (Test only) |
| `DASHBOARD_DIAGNOSTICS_XERO_MAX_BODY_CHARS` | `XERO_DIAGNOSTICS_MAX_BODY_CHARS` | `4000` | `diagnostics/xero-max-body-chars` (Test only) |

## Checked formats (CFG-05)

| Variables | Accepted |
|---|---|
| every `*_ENABLED` variable and `XERO_DIAGNOSTICS_INCLUDE_BODIES` | `true` or `false`, any case |
| `FORECAST_FINANCIAL_YEAR_START_MONTH` | 1 to 12 |
| `XERO_DIAGNOSTICS_MAX_BODY_CHARS` | whole number, up to 6 digits |
| `VWORK_MODE` | `mock` or `live` |

## Decisions

- Settings only. `/green-line/` API URLs, class names, database tables and feature documents are unchanged.
- Test and Live behave the same: a switch set in an environment applies there. Unset switches stay off (sync switches stay on).
- `DASHBOARD_VWORK_MODE` is still read as a fallback, and the deploy script writes both names.

## Release gate

The new mappings let a human enable Xero write permissions and live vWork job creation on Live. `GL-status-tracking.md` keeps live job creation off until the vWork spike items are verified on Test. This change does not remove that gate: a human must complete the verification before setting `vwork/job-creation-enabled` on Live.

## Out of scope

API contract, migrations, frontend behaviour, real Xero invoice or quote-acceptance providers, and the Settings screen showing no Reconnect button while quote access is off.
