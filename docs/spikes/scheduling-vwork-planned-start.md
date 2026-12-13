# vWork planned start for a job's first work period: 13 December 2026

Status: documentation-based. No vWork account was accessed and no provider writes were made. The account-specific behaviour is unverified.

Question (DEF-006): can the dashboard set an existing vWork job's planned start and duration when its first work period is scheduled, without assigning a worker?

Evidence retrieved on 13 December 2026 from the official v5 Jobs documentation:

- [Update A Specific Job](https://apidocs.vworkapp.com/v5-jobs/job-basics/update-a-specific-job) (via the [v5 Jobs bundle](https://apidocs.vworkapp.com/_bundle/v5-jobs.json?download)):
  - Endpoint: `PUT /v5/jobs/{id}.xml` with `api_key` and `Accept-Encoding: gzip`.
  - "When updating a job you should only include the fields that you would like to change."
  - The documented update example changes `<planned_duration>`.
  - The [Tech Notes](https://apidocs.vworkapp.com/v5-jobs) say PATCH to the same URL behaves the same way.
- [Job basics](https://apidocs.vworkapp.com/v5-jobs/job-basics):
  - `planned_duration` is "the length of time in seconds that the job is planned to run for".
  - Date/times "must be iso8601".
- [Planned start time](https://apidocs.vworkapp.com/v5-jobs/jobs-and-planned-start-time): local time is given "by adding the UTC offset to the end of the timestamp", for example `2019-12-22T10:15:00+13:00`.
- [Jobs and workers](https://apidocs.vworkapp.com/v5-jobs/jobs-and-workers): jobs are created unassigned, and assignment needs `worker_id` (`worker_name` is rejected with a 422).

Decision (human, 13 December 2026: "start + duration only"):

- After an operational work period is saved or cancelled, the dashboard sends one update with `<job><planned_start_at>…</planned_start_at><planned_duration>…</planned_duration></job>`. It goes to the job's earliest active (not cancelled) period.
- The start is in Pacific/Auckland time with its offset; the duration is in seconds.
- No worker, status or other field is sent. Assigning the worker stays with the dispatcher in vWork, because dashboard staff have no vWork worker mapping.
- Later periods are not sent and are marked `VWORK_LATER_PERIOD_NOT_SENT`. The multi-period limits in [scheduling-vwork.md](scheduling-vwork.md) still apply.
- The response must name the same job, or the update is treated as failed.
- Before writing, the job's groups must still map to the entity.
- A completed, cancelled or deleted job is not updated.
- A failure is recorded on the period (`VWORK_SCHEDULE_REJECTED`, `VWORK_UNAVAILABLE`, `VWORK_JOB_CLOSED` or `VWORK_JOB_OWNERSHIP_CHANGED`) and never undoes the dashboard save. Saving the period again retries.
- The update is idempotent: it sets absolute values, so a repeated send gives the same result.
- Requests and responses go through the existing audited vWork transport.

Unverified (needs a safe vWork account):

- The documentation does not state what status results from a planned start with no worker. The inference is that the job stays unassigned.
- No restriction is documented on changing planned times for started or paused jobs.
- Whether the `job` wrapper without a `type="datetime"` attribute is accepted, as documented examples suggest.
