# Spec pack: keep syncs within Xero's daily call limit (GL-XB-01 to GL-XB-05)

- Status: approved
- Approved by / date: human, by approving the implementation plan in the Claude Code session, 4 December 2026
- Notion page URL: none; requirements come from the human's session instructions
- Notion last-edited date: not applicable

## Goal
- Regular syncs run without Xero refusing requests, and Directors set how often job invoices are rechecked.

## Source pages and last-edited dates
| Page | URL | Last edited |
|---|---|---|
| Session instructions and approved plan | not applicable | 4 December 2026 |

## Requirement IDs
- GL-XB-01: the invoice recheck interval is a per-organisation dashboard setting.
- GL-XB-02: one daily call budget covers every Xero accounting call.
- GL-XB-03: a refresh reads only sales invoices changed since the last one, keeps a local copy, and matches jobs against it.
- GL-XB-04: routine syncs read only changed quotes.
- GL-XB-05: at current Test volumes a 15-minute sync uses about 600 calls a day for the busiest organisation (an estimate to confirm on Test).

## Acceptance criteria
- AC-1 (GL-XB-01): a Director saves an interval from 5 to 1440 minutes for an organisation; the default is 30.
- AC-2 (GL-XB-01): a value outside that range is refused and nothing is saved; a client that omits it keeps the stored value.
- AC-3 (GL-XB-01): non-Directors cannot save it and do not receive it.
- AC-4 (GL-XB-01): job invoices are rechecked using the stored interval of their own organisation; `VWORK_JOBS_RECHECK_MINUTES` no longer exists.
- AC-5 (GL-XB-02): background work makes no Xero call when 200 or fewer daily calls remain, or during a retry-after pause, and looks again after 15 minutes at most.
- AC-6 (GL-XB-02): a user's own action is never refused locally; one organisation's budget does not affect another's; a local refusal does not mark the connection unhealthy.
- AC-7 (GL-XB-02): the provider audit records the limit named on a refusal and the remaining daily calls, and no tokens.
- AC-8 (GL-XB-03): an invoice refresh makes one changed-since read of sales invoices (further pages only past 100 rows), plus at most one read by ID for linked invoices that are awaiting sending or missing from the local copy. The first load covers invoices changed in the last 365 days.
- AC-9 (GL-XB-03): the cursor does not advance after a failed or partial read, and restarts when the Xero organisation changes.
- AC-10 (GL-XB-03): a sync and the scheduled recheck judge awaiting jobs against the local copy using the existing matching rules, without a call per job. A single call is made only when the copy lacks a linked invoice or its sent flag. The search before creating an invoice stays live.
- AC-11 (GL-XB-03): one organisation's invoices never alter another organisation's jobs.
- AC-12 (GL-XB-04): after a successful full read, a sync requests quotes modified since the cursor (less 5 minutes) with no status filter, and stops at the first page with fewer than 100 quotes.
- AC-13 (GL-XB-04): the read is full (to an empty page) on the first sync, after the Xero organisation changes and when the last full read is over 24 hours old; the cursor advances only on success.

## Confirmed decisions
- The interval is a dashboard setting, not an environment variable (human, 4 December 2026).
- GL-STATUS-09 changes: a sync no longer searches Xero for every awaiting job (human, 4 December 2026).
- A change Xero does not report through "modified since" may take up to 24 hours to show (human, 4 December 2026).
- A refresh asks only for what changed since the last one, using a local copy of sales invoices (human, 4 December 2026, replacing the earlier per-job design).
- The search before creating an invoice stays live.
- Newly completed jobs keep their one live check when they arrive.
- Implementation note: the 24-hour bound above applies to quotes. Invoices have no periodic full re-read (see Open questions).

## Out of scope
- The forecast sync stays a full read.
- Xero webhooks, a paid Xero tier and showing the remaining budget in the dashboard.
- The one-minute minimum automatic sync interval does not change.

## Open questions
- For the human to decide, not implemented: should invoices also be re-read periodically in case Xero does not report a change through "modified since"? Linked invoices awaiting sending are already read by ID.

## External dependencies needing a spike
| Capability | Spike note (docs/spikes/) | Status |
|---|---|---|
| `If-Modified-Since` on Invoices and Quotes | `gl-xero-incremental-reads.md` | partial: documented, not observed |

## Test plan
| Acceptance criterion | Named test | Level (unit, integration, e2e) |
|---|---|---|
| AC-1, AC-2 | `GreenLineSettingsServiceTest.glXb01_*`, `WorkflowSettings.test.tsx` GL-XB-01 | unit |
| AC-3 | `GreenLineSettingsEndpointTest.glXb01_*` | unit |
| AC-4 | `VworkJobsSupportTest`, database check in CI | unit, integration |
| AC-5, AC-6 | `XeroCallBudgetTest` | unit |
| AC-7 | `ProviderAuditInterceptorTest.glXb02_*` | unit |
| AC-8, AC-9, AC-11 | `StoredInvoicesTest`, `XeroInvoiceClientTest.glXb03_*`, `VworkJobsPostgresTest.glXb03_*` (CI) | unit, integration |
| AC-10 | `StoredInvoicesTest`, `VworkInvoiceStatusRefreshTest` | unit |
| AC-12, AC-13 | `QuoteSyncTest`, `GreenLineSyncServiceTest` | unit |
