# vWork jobs: operations

For the completed-job invoicing workflow (spec pack [GL-VWORK-JOBS](specs/GL-VWORK-JOBS.md)). It covers the vWork webhook set-up, the settings to turn on, how to verify on Test and what to do when something fails. Every setting is listed in [configuration.md](configuration.md).

Nothing here has been run against a vWork or Xero account. Anything marked **unverified** must be confirmed on Test first.

## What runs by itself and what a person does

| Step | Who or what |
|---|---|
| A job appears or changes in vWork | A vWork webhook, the scheduled sync, or **Sync Workflows** in the header. Each ends in a fresh read of the job, so a repeated or late event is harmless. |
| A completed job is checked for an invoice | Automatic. A newly completed job is searched once in Xero by reference. After that, each refresh reads the sales invoices changed in Xero and matches jobs against them. A unique match is linked. |
| A job with no invoice becomes Ready to Invoice | Automatic. It is assigned to the entity's default owner (the Financial admin) and one email is queued. |
| A draft invoice is created in Xero | **A person only**, from the job's page. Never automatic. |
| An invoice is approved or sent | **A person in Xero.** The dashboard never approves or sends. |
| A job becomes Invoiced | Automatic when Xero shows the invoice sent, or a person uses Mark as Invoiced. Mark as Invoiced links a sent invoice when Xero has one; otherwise it marks the job manually, records it in the job history, and automatic checks then leave the job alone. |
| The vWork note is written | Automatically after a confirmed invoice link; failed or uncertain writes stay queued for retry. |

## Configure the vWork webhook

vWork webhooks are set up in the vWork admin pages, not by API. Do this once per vWork account, on Test first.

1. Sign in to vWork as an administrator and open `https://go.vworkapp.com/html_client/admin/webhooks`.
2. Add a webhook.
   - **URL:** `https://<api-host>/api/v1/webhooks/vwork` (the API host for the environment; HTTPS only).
   - **Format:** JSON.
   - **Events:** Job Created, Assigned, Unassigned, Reassigned, Accepted, Declined, Rescheduled, Started, Paused, Unpaused, Completed and Deleted. Step, custom field and other events are not needed; they are accepted and ignored.
3. Save. vWork signs each call with HMAC-SHA-256 using the account's API key, in the header `X-Vwork-Webhook-Signature-Hmac-Sha-256`. The dashboard uses the vWork key an administrator entered in Settings. Nothing else needs to be copied.
4. Ask vWork support to **disable any legacy webhooks** on the account, so the same event is not delivered twice. (Unverified whether enabling a new webhook leaves a legacy one running.)
5. Trigger a test: complete a throwaway job in vWork and check that it appears on vWork jobs within a minute.

How the endpoint behaves:

- It answers 200 once the event is stored, and 401 for a missing or wrong signature, without saying which.
- It never trusts the payload. It only finds the job ID, then reads the job again from vWork.
- Duplicate deliveries are stored once. Out-of-order events are safe because the newest read wins.
- vWork does not retry and does not promise delivery, so the scheduled sync is the backstop. Leave `WORKFLOW_SYNC_ENABLED` and `VWORK_JOBS_SCHEDULER_ENABLED` on.

## Settings to turn on, in order

1. Apply migration `20261202010000_gl_vwork_jobs.sql` through CI (merge to `main`). It remaps the work-item stages; see the rollback note below.
2. Set `VWORK_MODE` and connect vWork in Settings (already done for job creation).
3. Configure the webhook above. `VWORK_JOB_URL_TEMPLATE` needs no value; set it only if vWork job pages move from `https://go.vworkapp.com/html_client/jobs/{id}`.
4. `MAIL_ENABLED=true` with `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` and `DASHBOARD_URL`. Until then the email is only logged (no body) and still recorded once.
5. After deploying the invoice workflow, have a Director reconnect each Xero organisation in Settings and grant the requested `accounting.invoices` scope. The dashboard requests this scope on every new consent. Draft creation remains user-initiated and is refused until the stored grant includes the scope.
6. Leave `XERO_INVOICE_IDEMPOTENCY_VERIFIED=false` until a spike confirms Xero honours `Idempotency-Key`.

## Verify on Test

1. Complete a job in vWork with no quote. It appears on vWork jobs as Ready to Invoice, assigned to the Financial admin, and My Work lists it. One email is sent.
2. Select **Sync Workflows** and complete the job again: no second assignment or email.
3. Create a draft invoice from the job page (supplying the Xero contact and lines). A draft appears in Xero, the job shows Invoice Created and Review and Send Invoice, and the existing vWork job is updated with `invoice - INV-00001`.
4. Send the invoice in Xero. After the next re-check, or Mark as Invoiced, the job shows Invoiced; the existing `invoice - INV-00001` note is not duplicated.
5. Select several jobs and use Mark as Invoiced. Check the summary for updated, already invoiced, needs review and failed, and that one failure does not stop the others. A job without a sent invoice is reported as Updated (marked manually) and its vWork note reads `invoiced - marked as invoiced in the dashboard`.
6. Repeat step 1 with a job that has an accepted quote. The quote's Xero status is never changed.
7. Confirm each of these is **unverified until seen**: the `event_type` strings, whether vWork signs the raw or the whitespace-stripped body, that the note update keeps other job fields, and the vWork and Xero deep-link forms.

## When something fails

| Symptom | Likely cause | What to do |
|---|---|---|
| Completed jobs never appear | Webhook not reaching the API, or the scheduler is off | Check the webhook URL and that the vWork key is saved. The sync still catches the job on its next run, or select **Sync Workflows**. Sync reads the jobs vWork reports as changed; it does not re-read unchanged ones, so a job deleted in vWork depends on the webhook. |
| Webhook answers 401 | Signature mismatch: wrong API key, or vWork signs the body differently | Re-enter the key in Settings. Record the signing form seen and update the spike note. |
| Job shows Needs review | Multiple matching invoices, a void or deleted invoice, an invoice linked to another job, or Xero not connected | Open the job; the reason is shown. Link the right invoice, unlink a wrong one, or mark No invoice needed. |
| Ready to Invoice but unassigned | The entity has no active default owner | Set a default owner in Settings, then assign the job from its page. |
| Note shows Failed or Unconfirmed | vWork rejected or did not answer the update | Use Retry vWork note. An unconfirmed note is re-read first, so it is never written twice. |
| Draft creation refused | Xero not connected, write scope missing, mode not `live`, or the invoice search was incomplete | Reconnect Xero, set the settings above, and try again. The dashboard never creates when it cannot tell whether an invoice already exists. |
| Email not sent | `MAIL_ENABLED` is `false` or SMTP failed | The outbox row keeps its status and retries. Fix SMTP, then it drains. |

## Xero calls and limits

Xero limits each organisation to 60 calls a minute and a daily total. The dashboard keeps within it as follows (spec pack [GL-XERO-BUDGET](specs/GL-XERO-BUDGET.md)).

| Refresh | Xero calls |
|---|---|
| Invoices | One read of sales invoices changed since the last refresh (more pages past 100), plus at most one read by ID for linked invoices awaiting sending. None when no job awaits invoicing. The first refresh reads the last 365 days. |
| Quotes | One read of quotes changed since the last sync (more pages past 100). A full read happens on the first sync, after the Xero organisation changes and once every 24 hours. |
| Before a draft invoice is created | Always a live search. |

- Background work stops calling Xero when 200 or fewer daily calls remain, or after Xero asks it to wait, and looks again within 15 minutes. The message is `XERO_DAILY_BUDGET_RESERVED`. A person's own action is still sent to Xero.
- To see which limit was hit, read `rate_limit_problem` and `day_limit_remaining` in `provider_api_audit`.
- After release, set the invoice recheck interval and the automatic sync interval for each organisation in Settings. 15 minutes is a suggested sync interval.
- **Unverified** until seen on Test: that sending an invoice, and a quote deletion, show in the changed-since reads, and that the invoice list returns the sent flag. See [the spike note](spikes/gl-xero-incremental-reads.md).

## Data kept

Every ingest, link, assignment, bulk result and note outcome is recorded with the user, time and result in `vwork_job_events` (append only). Provider requests and responses go to the provider audit table with credentials removed, kept for `DASHBOARD_PROVIDER_AUDIT_RETENTION_DAYS`. Webhook bodies are kept in `vwork_webhook_events` for deduplication, and processed or ignored ones are deleted by the scheduler after 30 days.

## Rollback

The migration is forward-only and the work-item stage check now allows only Quoted, To schedule, Job created and Closed. Old columns on `work_items` are kept (nothing is dropped), but old stage values are remapped and not restored. To undo the feature, release the previous build behind a compensating migration that re-widens the stage check; do not edit the applied migration.

## Known limits

- vWork has no API for a job report PDF, so no report is attached to the invoice.
- Xero webhooks are not used; invoice changes are found by polling, so a change in Xero normally takes up to the organisation's invoice recheck interval (Settings, Director only) to show on the job. A change Xero does not report as modified can take up to 24 hours (quotes), and an invoice that is not linked yet is only seen once Xero reports it as changed.
- The late-quote flag, the Chase payment and Await payment actions, and the invoice cycle-time figures on Overview were removed with the invoice stages.

## Site address, asset and step addresses (DEF-085, DEF-086)

Every job has one site address. The dashboard reuses or creates the vWork asset for it and sends it to the En Route, Arrived on Site and Completed Job steps. Templates must use those step names.

Warnings shown on the job and service request:

| Warning | What to do |
|---|---|
| Site address missing or not physical | Correct the service request, or create the job and enter the address. |
| Details missing | Open Create vWork job to see which. |
| Template could not be read | Check the vWork connection, then create the job. |
| Site asset failed | Retry from the job. A disabled asset must first be enabled in vWork. |
| Step missing on template | Add the address to that job in vWork, then rename the template steps. |

Job creation now reads the full vWork asset and customer lists, so it uses more requests than before.
The duplicate-asset lock assumes one API instance.
