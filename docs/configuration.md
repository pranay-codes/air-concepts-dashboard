# Configuration reference

This is the single list of every setting the application, its build and its deployment read. Each row names where the value is read, whether it is required, where it comes from locally and on Test, and its expected format.

When you add, rename or remove a setting, change this file in the same pull request, along with `.env.EXAMPLE`, the README and `docs/security-access.md` if they mention it.

Placeholders such as `<project-ref>` and `<api-host>` stand for real values. Real values never go in git, in `.env.EXAMPLE` or in this file. Secrets go only in Parameter Store as `SecureString`, or in GitHub secrets.

## Backend runtime (Spring API)

The API reads these as environment variables. `application.yml` maps each switch to its application property, so the same name works in `.env`, a shell and a deployed host. The old `dashboard.green-line.*` names stop startup with a message naming the replacement. Locally it also reads the repository root `.env` under the `local` profile (see `backend/src/main/resources/application.yml`). On Test and Live, `infra/deploy/deploy-backend.sh` writes them to `/opt/air-concepts/runtime/backend.env` from Parameter Store at deploy time.

| Variable | Required | Read by | Local `.env` | Parameter Store | Format and notes |
|---|---|---|---|---|---|
| `DATABASE_URL` | Yes | `application.yml` (`spring.datasource.url`) | yes | `backend/db/jdbc-url` (String) | JDBC URL with `sslmode=require`. Must contain the Test project ref, or be a Supabase pooler host whose user is `postgres.<project-ref>`. The password must not appear in the URL. |
| `DATABASE_USER` | Yes | `application.yml` | yes | `backend/db/username` (String) | For the Supabase pooler, `postgres.<project-ref>`. |
| `DATABASE_PASSWORD` | Yes | `application.yml` | yes | `backend/db/password` (SecureString) | Secret. |
| `SUPABASE_JWT_ISSUER_URI` | Yes | `application.yml`, `JwtDecoderConfig`, `SupabaseAdminConfig` | yes | `backend/supabase/jwt-issuer-uri` (String) | Exactly `https://<project-ref>.supabase.co/auth/v1`. `SupabaseAdminConfig` refuses to start the API with a different path, query, fragment or user info. The token's `iss` must match it. |
| `SUPABASE_JWKS_URI` | Yes | `application.yml`, `JwtDecoderConfig` | yes | `backend/supabase/jwks-uri` (String) | Exactly `https://<project-ref>.supabase.co/auth/v1/.well-known/jwks.json`. **Not** the issuer URL: the base `/auth/v1` path requires an API key, and the key fetch fails without one. The startup guard checks the host only, so a wrong path is not caught at startup. |
| `SUPABASE_PROJECT_REF` | Yes | `RequiredSettingsPostProcessor` | yes | `backend/supabase/project-ref` (String) | The ref of the one Supabase project this environment may use. Startup fails unless the issuer, JWKS and database settings point at it. `SUPABASE_TEST_PROJECT_REF` is the legacy name, read only when this one is absent (INF-006). |
| `SUPABASE_JWT_AUDIENCE` | No (default `authenticated`) | `application.yml`, `JwtDecoderConfig` | commented | none | Supabase puts `authenticated` on user tokens. Leave the default unless Supabase changes. |
| `CORS_ALLOWED_ORIGINS` | No (default `http://localhost:5173`) | `application.yml`, `CorsProperties` | commented | `backend/cors/allowed-origins` (String) | Browser origins allowed to call the API. Scheme and host only, no path. Use a comma to separate several. On Test, the CloudFront origin of the frontend. |
| `SUPABASE_SERVICE_ROLE_KEY` | No | `SupabaseAdminConfig`, `SupabaseAdminClient` | commented | `backend/supabase/service-role-key` (SecureString) | Secret. Used only by staff administration, through the Supabase Auth admin API. When blank, staff administration returns `AUTH_ADMIN_NOT_CONFIGURED` (503). Never send it to the browser or put it under `frontend/`. See the UC5 auth operations notes. |
| `XERO_CLIENT_ID` | No | `XeroConfig` | commented | `backend/xero/client-id` (String) | Xero OAuth app client ID. Blank means Xero connection fails closed. |
| `XERO_CLIENT_SECRET` | No | `XeroConfig` | commented | `backend/xero/client-secret` (SecureString) | Secret. |
| `XERO_REDIRECT_URI` | No | `XeroConfig` | commented | `backend/xero/redirect-uri` (String) | Exactly the API callback, ending `/api/v1/xero/callback`. Must match the redirect registered in the Xero app. |
| `XERO_FRONTEND_CALLBACK_URI` | No | `XeroConfig` | commented | `backend/xero/frontend-callback-uri` (String) | Application page the callback redirects to, with the attempt ID and no credentials. |
| `XERO_TOKEN_ENCRYPTION_KEY` | No | `XeroConfig`, `TokenCipher` | commented | `backend/xero/token-encryption-key` (SecureString) | Secret. Base64 of 32 random bytes. Used by the AES-256-GCM token cipher to encrypt Xero access and refresh tokens at rest. |
| `XERO_QUOTE_WORKFLOW_ENABLED` | No (default `false`) | `XeroConfig` | commented | `backend/xero/quote-workflow-enabled` (String) | Adds `accounting.contacts.read` to the next Xero consent. Quote refresh and vWork job creation need it. A Director must reconnect Xero after changing it. It does not prove consent was granted. |
| `XERO_INVOICE_WRITE_ENABLED` | No (default `false`) | `XeroConfig` | commented | `backend/xero/invoice-write-enabled` (String) | Adds the `accounting.invoices` write scope to the next consent. Quote acceptance and invoice preparation require it. No real provider creates invoices or accepts quotes yet. |
| `XERO_ATTACHMENT_WRITE_ENABLED` | No (default `false`) | `XeroConfig` | commented | `backend/xero/attachment-write-enabled` (String) | Adds the `accounting.attachments` write scope to the next consent. Report attachment remains incomplete. |
| `XERO_INVOICE_MODE` | No (default `disabled`) | `GreenLineSyncConfig` | commented | `backend/xero/invoice-mode` (String) | `disabled`, `live` or `mock`. `live` finds and creates draft sales invoices for a completed vWork job when a user asks, never approving or sending one; it also needs `XERO_INVOICE_WRITE_ENABLED` and a reconnect for the write scope. `mock` needs the `local` or `test` profile and uses synthetic, in-memory providers, reset on restart. Any other value or profile stops startup. |
| `XERO_INVOICE_IDEMPOTENCY_VERIFIED` | No (default `false`) | `XeroConfig` | commented | `backend/xero/invoice-idempotency-verified` (String) | `true` sends the documented `Idempotency-Key` header on invoice creation. Leave `false` until a spike confirms Xero honours it; creation is protected by a lookup-first ledger either way. |
| `XERO_QUOTE_ACCEPT_MODE` | No (default `disabled`) | `GreenLineSyncConfig` | commented | none | `mock` or `disabled`, with the same profile rule. |
| `XERO_DIAGNOSTICS_ENABLED` | No (default `false`) | `XeroConfig`, `XeroRequestDiagnostics` | commented | `backend/diagnostics/xero-enabled` (String) | Deployed to Test only. `true` logs one `XERO_DIAGNOSTIC` line per Xero request. See [xero-diagnostics.md](xero-diagnostics.md). |
| `XERO_DIAGNOSTICS_INCLUDE_BODIES` | No (default `false`) | `XeroConfig`, `XeroRequestDiagnostics` | commented | `backend/diagnostics/xero-include-bodies` (String) | Deployed to Test only. `true` also logs response bodies, truncated. Synthetic data only. |
| `XERO_DIAGNOSTICS_MAX_BODY_CHARS` | No (default `4000`) | `XeroConfig`, `XeroRequestDiagnostics` | commented | `backend/diagnostics/xero-max-body-chars` (String) | Truncation length for logged bodies. |
| `VWORK_MODE` | No (default off) | `VworkConfig` | commented | `backend/vwork/mode` (String) | `mock` or `live`; blank disables the adapter. |
| `DASHBOARD_VWORK_MODE` | No | `application.yml` | no | written by the deploy script | Older name for `VWORK_MODE`, read only when that is absent. The deploy script writes both so a rollback keeps vWork configured. |
| `VWORK_CREDENTIAL_ENCRYPTION_KEY` | When a vWork mode is selected | `VworkSecretCipher` | commented | `backend/vwork/credential-encryption-key` (SecureString) | Base64 of 32 random bytes, different from the Xero token key. Encrypts the Director-entered vWork key at rest. |
| `VWORK_JOB_CREATION_ENABLED` | No (default `false`) | `CreateJobService` | commented | `backend/vwork/job-creation-enabled` (String) | Allows job creation in `live` mode; `mock` does not need it. See the release gate below. |
| `VWORK_NOTES_ENABLED` | No (default `false`) | `VworkJobNoteService` | commented | `backend/vwork/notes-enabled` (String) | Writes the draft-created and invoiced notes to vWork jobs. While `false` the notes wait as pending and are sent once it is `true`. Turn it on only after the note update is verified on Test. |
| `VWORK_JOB_URL_TEMPLATE` | No | `ExternalLinks` | commented | `backend/vwork/job-url-template` (String) | `https` URL containing `{id}` for links to a vWork job. vWork documents no job URL, so none is assumed and no link is shown while blank. |
| `VWORK_JOBS_SCHEDULER_ENABLED` | No (default `true`) | `VworkJobsScheduler` | commented | `backend/vwork-jobs/scheduler-enabled` (String) | Runs the webhook inbox, the Xero re-check, note retries and the email outbox. |
| `VWORK_JOBS_BACKFILL_DAYS` | No (default `90`) | `VworkSync` | commented | `backend/vwork-jobs/backfill-days` (String) | How far back the one-off backfill reads vWork, so completed jobs that were never invoiced are included. They are assigned, not emailed. |
| `VWORK_JOBS_NOTIFY_MAX_AGE_DAYS` | No (default `7`) | `CompletedJobWorkflow` | commented | `backend/vwork-jobs/notify-max-age-days` (String) | A job already completed longer ago than this when first seen is assigned but sends no email. |
| `VWORK_JOBS_RECHECK_MINUTES` | No (default `30`) | `VworkJobsScheduler` | commented | `backend/vwork-jobs/recheck-minutes` (String) | Minimum time before a job's Xero invoice is checked again. |
| `VWORK_JOBS_RECHECK_BATCH` | No (default `25`) | `VworkJobsScheduler` | commented | `backend/vwork-jobs/recheck-batch` (String) | Jobs re-checked in Xero per run, oldest check first, to respect Xero rate limits. |
| `MAIL_ENABLED` | No (default `false`) | `VworkJobsConfig` | commented | `backend/mail/enabled` (String) | `true` sends the ready-to-invoice email over SMTP. While `false` the email is only logged without its body, and the outbox still records it once. |
| `MAIL_FROM` | When `MAIL_ENABLED` is `true` | `SmtpEmailSender` | commented | `backend/mail/from` (String) | Sender address. |
| `DASHBOARD_URL` | When `MAIL_ENABLED` is `true` | `JobNotificationService` | commented | `backend/mail/dashboard-url` (String) | Public address of the dashboard, used for the link in the email. |
| `MAIL_HOST` | When `MAIL_ENABLED` is `true` | `spring.mail.host` | commented | `backend/mail/host` (String) | SMTP server. STARTTLS on `MAIL_PORT` is required. |
| `MAIL_PORT` | No (default `587`) | `spring.mail.port` | commented | `backend/mail/port` (String) | SMTP port. |
| `MAIL_USERNAME` | When the server needs sign-in | `spring.mail.username` | commented | `backend/mail/username` (String) | SMTP user. |
| `MAIL_PASSWORD` | When the server needs sign-in | `spring.mail.password` | commented | `backend/mail/password` (SecureString) | Secret. SMTP password. |
| `WORKFLOW_SYNC_ENABLED` | No (default `true`) | `GreenLineSyncScheduler`, `GreenLineSettingsController` | commented | `backend/workflow/sync-enabled` (String) | Global switch for automatic Service Jobs sync. Each entity also has to enable it in Settings. `false` stops the scheduler. |
| `FORECAST_SYNC_ENABLED` | No (default `true`) | `ForecastSyncScheduler` | commented | `backend/forecast/sync-enabled` (String) | Daily forecast sync at 04:30 Pacific/Auckland. |
| `FORECAST_FINANCIAL_YEAR_START_MONTH` | No (default `4`) | `ForecastCalendar` | commented | `backend/forecast/financial-year-start-month` (String) | First month of the financial year, 1 to 12. |
| `DASHBOARD_PROVIDER_AUDIT_RETENTION_DAYS` | No (default `30`) | `ProviderAuditRecorder` | commented | `backend/audit/retention-days` (String) | Retention of sanitised provider audit records, 1 to 3650 days. |
| `SPRING_PROFILES_ACTIVE` | Set by the runtime | Spring | `local` for local runs | not in Parameter Store | `local` loads `.env`; `test` and `ci` disable the database health check; compose sets `hosted`. No `hosted` section exists in `application.yml`, so the base settings apply. |
| `JAVA_TOOL_OPTIONS` | No | JVM | no | none | Set in `infra/deploy/compose.yaml` only. |
| `API_MEMORY_LIMIT` | No (default `512m`) | compose | no | none | Container memory limit. |

The old `backend/vwork/api-key` placeholder is no longer read or offered by the setup script. It is not removed automatically; a human may remove the unused parameter through the normal environment process.

### Quote-to-invoice vWork adapter (development in progress)

The vWork client is off unless `VWORK_MODE` is `mock` or `live`. Either mode requires the separate credential encryption key at startup. `mock` is an in-memory synthetic provider: its state resets on restart and its template IDs are test data. Use it only with synthetic data in an isolated development or Test environment.

`live` reads jobs, and creates a job from a template only when `VWORK_JOB_CREATION_ENABLED` is `true`. For an entity with mapped vWork groups, sync links jobs by group and reference; automatic linking by reference search alone remains unavailable in `live`. The authorised manual refresh and the scheduler run vWork sync after the Xero attempt, with separate run records. Safe template identity, report retrieval and provider verification remain outstanding; see [the vWork spike](spikes/gl-vwork-api.md).

Release gate: [GL-status-tracking](specs/GL-status-tracking.md) keeps live job creation off until the spike's verification items are complete on Test. A human confirms that before setting `backend/vwork/job-creation-enabled` on Live.

Quote refresh can apply individual quote updates before a run fails; failed runs do not advance the successful marker. Quote pagination and negative invoice-search completeness are unverified, so the current live adapters deliberately cannot report a complete sync. The refresh API is synchronous and does not yet enforce the planned hard 60-second cap. Do not use the incomplete workflow operationally.

## Frontend build (Vite)

Vite inlines these into the browser bundle at build time, so they are public by design. They are read by `frontend/src/env.ts`. Missing values stop the build or sign-in with a clear error.

| Variable | Required | Local `.env` | Parameter Store | Notes |
|---|---|---|---|---|
| `VITE_API_BASE_URL` | Yes | yes (`http://localhost:8080` locally) | `frontend/api-base-url` (String) | Origin of the API, for example `https://<api-host>`. No path. |
| `VITE_SUPABASE_URL` | Yes | yes | `frontend/supabase-url` (String) | `https://<project-ref>.supabase.co`. Must be the same project as `SUPABASE_JWT_ISSUER_URI`, or every token will be rejected. |
| `VITE_SUPABASE_PUBLISHABLE_KEY` | Yes | yes | `frontend/supabase-publishable-key` (String) | Public key for sign-in. Not a secret, but it is kept out of source. Never put a service-role key here. |

The Test frontend deploy workflow (`.github/workflows/deploy-test.yml`) reads the three `frontend/*` parameters and fails the build if any is missing. It exports them as `VITE_*` variables for `npm run build`, so the values are baked into the bundle.

How the frontend finds its values:

- `frontend/vite.config.ts` sets `envDir: ".."`, so Vite reads the repo-root `.env` for local runs. CI has no `.env` file, so it uses the values in the workflow environment.
- `frontend/src/env.ts` reads only the three variables above. It stops with a message naming any that are missing.
- The dev server uses Vite's default port, 5173. That matches the default `CORS_ALLOWED_ORIGINS`.
- Node is pinned in `.nvmrc` (currently 26). CI and the deploy workflow both read it. It isn't a runtime setting.

Frontend parameters in Parameter Store, all of them: `frontend/api-base-url`, `frontend/supabase-url`, `frontend/supabase-publishable-key`. No frontend parameter is a secret.

## Test tooling variables

Read only by the test runners. They aren't application settings and aren't deployed.

| Variable | Set by | Notes |
|---|---|---|
| `E2E_LOCAL_API` | `.github/workflows/ci.yml`, `scripts/test-all.sh`, or a developer | `true` runs the one check that calls the local API. Without it that check is skipped. |
| `E2E_LOCAL_API_PORT` | developer (optional) | Local API port for that check. Default `8080`. |

The Playwright setup in `frontend/e2e/setup.ts` sets synthetic `VITE_*` values for the browser tests. They never reach a deployed build.

## Deployment (Test and Live)

Set by the deploy workflows and `infra/deploy/compose.yaml`, not by Parameter Store. Every value that differs between environments comes from `infra/environments/<env>.json` (see [docs/environments.md](environments.md)), never from a GitHub variable.

| Variable | Set by | Notes |
|---|---|---|
| `ENVIRONMENT` | Workflow, from `environment` in the config file | `deploy-backend.sh` accepts only `test` or `live`. Compose requires it. |
| `API_HOSTNAME` | Workflow, from `apiHostname` | Hostname Caddy serves over HTTPS. |
| `BACKEND_REPOSITORY_URI` | Workflow, from `ecrRepositoryUri` | ECR repository URI, with no digest. |
| `BACKEND_IMAGE_DIGEST` / `NEW_BACKEND_DIGEST` | Workflow | 64 lowercase hex characters, without `sha256:`. |
| `CADDY_IMAGE_DIGEST` | `infra/deploy/caddy-image.digest` (pinned, shared) | 64 lowercase hex characters. Must be an ARM64-capable Caddy image. |
| `API_MEMORY_LIMIT` | Workflow, from `apiMemoryLimit` | Container memory limit such as `512m` or `1g`. Sized per host. |
| `EXPECTED_SUPABASE_PROJECT_REF` | Workflow, from `supabaseProjectRef` | The host script refuses to deploy if Parameter Store names a different project. Empty for Test means "not pinned". |
| `ALLOW_TEST_ONLY_FEATURES` | Workflow, from `allowTestOnlyFeatures` | `true` only on Test. When not `true`, the Xero diagnostics parameters are ignored whatever Parameter Store holds. |

## GitHub secrets

Environment values are not GitHub variables any more. Only credentials for the migration steps are stored in GitHub, as repository secrets (this private repository is on the Free plan, so environment-scoped secrets are not available).

| Name | Kind | Used by |
|---|---|---|
| `SUPABASE_ACCESS_TOKEN` | **Secret** | `supabase-migrations.yml` (Test deploy job) |
| `SUPABASE_TEST_PROJECT_REF` | **Secret** | `supabase-migrations.yml` only. It has the same name as the old runtime variable but is a separate GitHub secret. |
| `SUPABASE_TEST_DB_PASSWORD` | **Secret** | `supabase-migrations.yml` (Test deploy job) |
| `SUPABASE_LIVE_ACCESS_TOKEN` | **Secret** | `deploy-live.yml` only. Create a separate Supabase token for Live. |
| `SUPABASE_LIVE_DB_PASSWORD` | **Secret** | `deploy-live.yml` only |

The `TEST_DEPLOY_ROLE_ARN`, `ECR_REPOSITORY_URI`, `TEST_INSTANCE_ID`, `TEST_API_HOSTNAME`, `TEST_FRONTEND_URL`, `TEST_BUCKET` and `TEST_DISTRIBUTION_ID` variables from CI-002 are no longer read. After one Test deploy succeeds on the new workflow, delete them.

## CI-only placeholders

`.github/workflows/ci.yml` sets `SUPABASE_JWT_ISSUER_URI`, `SUPABASE_JWKS_URI` and the three `VITE_*` values to placeholder values so the build and tests run without a real project. These never reach a deployed environment.

## Parameter Store

Parameters live under `/air-concepts/<environment>/`, where the environment is `test` or `live`. The Parameter Store names in the tables above are relative to that prefix. For Test, the full name is `/air-concepts/test/` followed by the name.

Test and Live share one AWS account, so the prefix is what separates them. `infra/scripts/setup-parameters.py --environment test|live` writes only the chosen environment's parameters and refuses any name that mentions the other one. `docs/security-access.md` records who may read and write them.

The switches have checked formats: `true` or `false` for every enable switch and for body logging, 1 to 12 for the financial year month, a whole number for the body limit, and `mock` or `live` for the vWork mode. The setup script refuses another entry. The deploy script refuses an unusable stored value before it changes any container, naming the parameter and not its value. Other settings are not checked.

To list what is set, use the read-only script `infra/scripts/list-parameters.py`:

```
python infra/scripts/list-parameters.py --profile <test-profile> --expected-account-id 923079246426 --environment test
```

It prints String values and names and types for SecureString parameters, and never decrypts a SecureString. It makes no writes. Test and Live share one AWS account, so the `/air-concepts/test/` prefix is what separates them.

## Open points

- The startup guard checks the host of the JWKS URI but not its path. A path check is a separate task, since it touches auth.
- Whether the service-role key stays on the Test host is an open decision. This file records the current behaviour.
- Xero settings describe what the code reads. They do not mean a Xero capability works. Xero capabilities count as implemented only when a spike note confirms them (AGENTS.md section 2).
