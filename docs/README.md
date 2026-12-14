# Project documentation

## Configuration

[configuration.md](configuration.md) lists every environment variable and Parameter Store parameter, with where each is read, whether it is required and its format. Keep it in step with `.env.EXAMPLE`, the README and `security-access.md`.

## Sync Workflows

One header action (spec pack [GL-SYNC-10](specs/GL-SYNC-10-global-sync.md)) syncs each entity in view: Xero quotes,
changed vWork jobs and invoice status in that order and, for a Director or Financial Admin, forecast invoices and bills
alongside them. The designated Service Manager gets the first three only. `POST /api/v1/entities/{entityId}/sync` starts
or joins a run and returns at once; `GET` on the same path reports it. Scheduled syncs and vWork webhooks are separate
and unchanged.

- A new run is refused for one minute after the previous one (`SYNC_RATE_LIMITED`).
- The combined run is held in memory on the API host. After an API restart the page reports the result as unknown; run it
  again. The per-system run history is stored as before, and a run left open by the restart blocks a new one for up to 30
  minutes.
- A failed step is listed with its reason. Quote and vWork details open from the sync status line at the top of Quotes and My Work;
  forecast details are under Forecast History.

## INF-002 infrastructure

The [infrastructure guide](../infra/README.md#shared-cloudformation-blueprint)
documents the shared Test/Live CloudFormation template, configurable parameters,
local validation, human-reviewed change sets, cost considerations and recovery.
The [implementation plan](plans/INF-002.md) records scope and verification limits.

Provisioned stack outputs, DNS/HTTPS acceptance and instance-capacity evidence
have not been collected. Record them only after human Test provisioning and the
CI-002 application release. Live infrastructure and application release require
separate human approval and the documented production-readiness gates.

## INF-006 Live environment

- [environments.md](environments.md): what differs between Test and Live, and where each difference lives.
- [live-environment-runbook.md](live-environment-runbook.md): step-by-step setup of Supabase production, AWS, DNS, GitHub, the first release, backups, verification and rollback.
- [ADR-004](adr/ADR-004-live-release-workflow.md): the release workflow and configuration decisions.
- [Spec pack](specs/INF-006-live-environment.md) and [plan](plans/INF-006.md): acceptance criteria, test mapping and the implementation ledger.
- [infra/environments/README.md](../infra/environments/README.md): the per-environment configuration files.
