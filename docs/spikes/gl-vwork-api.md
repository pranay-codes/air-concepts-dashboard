# Spike: vWork API for the green line

## Question and method

GL-T04: which vWork capabilities support job linking, creation and completion? Official vWork documentation was reviewed on 19 November 2026. No vWork account was contacted. All findings are documentation-only; overall status is **partial**.

## Findings and safe fallbacks

| Capability | Status and decision |
|---|---|
| V1 authentication and cheap verification | Partial: the [official Jobs OpenAPI](https://apidocs.vworkapp.com/_bundle/v5-jobs.json?download=) documents `api_key` in the query and gzip for Jobs reads. A minimal paged read can test HTTP access, but account-specific permissions are untested. Never log the URL, key or provider error payload. |
| V2 search by job reference | Partial: the documented job-detail endpoint supports `use_third_party_id=true` and the third-party ID is user-defined and unique. Whether this account populates it with the dashboard Job ID remains unverified. Do not automatically link on that assumption; manual linking still requires independently verified entity ownership. |
| V3 job state, worker, start, completion and notes | Partial: job statuses and examples exist, but completeness and field semantics are untested. Use audited manual scheduling/completion when reads are unavailable. |
| V4 creation from template | Partial: the [Templated Jobs API](https://apidocs.vworkapp.com/v5-templated-jobs/templated-job-creation) documents a clone endpoint. It does not establish safe account-specific templates or price-free output. Disable live creation until those conditions are proven. |
| V5 template listing | Not confirmed: do not assume a listing endpoint. |
| V6 report PDF | Not confirmed: show report not attached and allow the documented manual confirmation. |
| V7 signed webhook | Partial: the [Jobs documentation](https://apidocs.vworkapp.com/v5-jobs) describes HMAC-SHA-256 signatures but also whitespace/ASCII handling that needs verification against real test deliveries. No public webhook route; use polling where reliable reads exist. |
| V8 rate limits | Not confirmed: do not claim a verified provider limit. |
| D5 template identity on reads and searches | Not confirmed: the [standard Jobs documentation](https://apidocs.vworkapp.com/v5-jobs) describes `template_name` as free text. It is not evidence of a stable, trustworthy template ID. Never automatically associate a shared-account job with an entity using that field. |

## Decision and verification required

Before live linking or creation, obtain sanitised Test-account evidence that job read and search return a stable template identity, that its entity mapping is trustworthy, and that the selected template cannot include prices. Also verify each enabled endpoint, errors, limits and fields. If proof is unavailable, retain the manual workflow without unsafe automatic association. No requests or response samples were collected.

## Documentation update, 23 November 2026

The human instructed implementation from documentation without a vWork Test account. The [v5 Jobs reference](https://apidocs.vworkapp.com/v5-jobs/jobs-and-3rd-party-ids) says a supplied third-party ID must be unique; it does not establish that this account populates it with a dashboard Job ID or that it identifies an entity. The [job status reference](https://apidocs.vworkapp.com/v5-jobs/jobs-and-status) documents `assigned`, `canceled` and `completed` among the supported statuses. The [v5 Jobs overview](https://apidocs.vworkapp.com/v5-jobs) warns that underlying data can change between pages. These are documentation findings, not observations from an account. Automatic linking for the live shared account remains disabled until trustworthy entity ownership can be established.

## Account findings and documentation update, 30 November 2026

**Human-reported account observations** (no requests were made by an agent):

- The client's vWork account has three groups, one per entity: HotAS Heat Pumps, Air Concepts (Projects) and Air Concepts Services.
- The client's job templates, one per job type, are configured for all three groups.

Because templates are shared, template identity (D5) cannot attribute a job to an entity, even if a stable template ID were returned. **Group identity replaces template identity for entity attribution** (`docs/specs/GL-job-completion.md`).

**Documentation findings** (read 30 November 2026; account behaviour unverified):

| Capability | Finding |
|---|---|
| Groups | [Groups API](https://apidocs.vworkapp.com/v5/groups): `GET /v5/groups.xml` lists groups (`id`, `name`). On jobs, [`group_ids`](https://apidocs.vworkapp.com/v5-jobs/jobs-and-groups) is a comma-separated list of group IDs. Groups must be enabled on the account; the human reports they are. |
| Incremental search | [Search for jobs](https://apidocs.vworkapp.com/v5-jobs/job-basics/search-for-jobs): `updated_at` returns jobs updated after the given ISO 8601 time; `group_ids`, `status`, `sort_by`, `sort_dir`, `page`, `per_page` are documented. The `per_page` maximum is not documented (the example uses 200). |
| Completion time | No job-level `completed_at` is documented. The search filter description refers to "the completed_at of the last completed step", so completion time is derived from the latest `steps[].completed_at`. |
| Rate limits (V8) | No numeric limit is documented. HTTP 429 means "throttle your queries and try again in a minute or two". Webhooks are recommended over frequent polling, with hourly or daily polling as a backfill. |
| Webhooks (V7) | A "Job Completed" event exists. Registration is in the vWork admin UI only. Failed deliveries are discarded and never retried. The signature is HMAC-SHA-256 of the body keyed with the API key. The exact `event_type` string for job completion is not shown. |
| Job sheet / report PDF (V6) | Not available through the API. vWork renders job sheets in the browser. The API offers `GET /v5/jobs/{id}/proof_of_delivery.png` (PNG or JPG) and image-field attachments (`/v5/attachments/{id}.jpeg` or `.pdf`). |

**Verification required on Test:** the `group_ids` format in job responses, `updated_at` filtering and ordering, the accepted `per_page` value, and step `completed_at` on completed jobs.

**Account observation, 3 December 2026** (one read-only request run by the human; no request was made by an agent). A group search (`group_ids`, `updated_at` 90 days back, `page=1`, `per_page=200`) matched 42 jobs and answered `current_page="1" per_page="42" total_pages="1" total_entries="42"`.

- `per_page` in the reply is the number of jobs returned, not the size asked for. The dashboard accepts any value from zero to the size asked for, and takes later pages from `total_pages`.
- All 42 jobs passed the script's checks of status, `group_ids`, date formats, repeated fields and note limits.
- Requests need `Accept-Encoding: gzip`, as the [Tech Notes](https://apidocs.vworkapp.com/v5-jobs/section/tech-notes) state; a request without it returned HTTP 406.
- A second request on the same day with `updated_at` set to the current time matched nothing and answered `current_page="1" per_page="0" total_pages="0" total_entries="0"` with no job elements.
- Still unverified: the largest page vWork will return, and paging beyond one page.

**Manual jobs (human decision, 30 November 2026):** staff creating a job by hand in vWork write the quote reference in a job note. Job reads document `notes` as an array; each note's `body` is parsed for the reference. The exact note structure in job responses needs verifying on Test.
