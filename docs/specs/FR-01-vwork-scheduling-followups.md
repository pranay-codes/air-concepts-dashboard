# FR-01 and DEF-006 vWork scheduling follow-ups

Requested on 31 December 2026: complete every open issue in the [bug and feature tracker](https://app.notion.com/p/4465eb9488648081b2bbd58f80e61bcc). The pull request is the human review point for the migration.

## Acceptance criteria and tests
1. DEF-006, [assign the vWork worker](https://app.notion.com/p/4465eb9488648020884cdf0881ba54fb). A Director chooses each employee's worker by name from the entity's own vWork group. The server refuses a worker vWork does not offer. DispatchSettingsWorkersTest, VworkPlannedTimeClientTest, VworkTemplatesSection tests.
2. FR-01, [unwanted characters in the job name](https://app.notion.com/p/4475eb9488648020b2d0d5615144ccff). A booking's vWork job is named `SR-0021`, or `SR-0021-2` when that name is taken. OperationalJobPersistenceTest, ScheduledJobCreatorTest.
3. SR-FR-12, [default to the preferred date](https://app.notion.com/p/4475eb94886480fcb560ea87a0c59655). A schedule started from a request opens on its preferred date. A day picked on the calendar or typed is kept, and a passed date falls back to tomorrow. calendarModel and ScheduleForm request tests.
4. FR-01, [consistent request details](https://app.notion.com/p/4475eb94886480ee8909c6cb507ea2af). Quoting, breakdown and maintenance all show the request's details as fixed, and the server takes them from the request. ScheduleBooking tests, ScheduleBookingTest.
5. FR-01, [vWork address](https://app.notion.com/p/4475eb948864809e8441f5691a0fb053). En Route, Arrived on Site and Completed Job all carry the site address. ScheduledJobCreatorTest, AutomaticVworkJobTest.

## Causes and decisions
- 1. Settings asked for a typed vWork ID, so mappings were missing or wrong and jobs stayed unassigned. See the [spike note](../spikes/vwork-worker-list.md) for what counts as an active worker.
- 2. The suffix was part of the booking ID. The `TEST-` prefix separates Test from Live and stays. Entities number requests separately but share one vWork account, so names are unique across entities. Jobs already in vWork keep their names.
- 2. A request number is shared by its visits, quotes and invoices, so it no longer identifies a job. Xero is searched with "vWork job <id>" instead, quote sync skips a booking's own job, and a found job is adopted only when this booking had already sent one.
- 4. Extra instructions go in the notes. Appointments without a request keep editable fields.
- 5. Adding the job notes rebuilt the job without its site steps.

## Migration
`20261231020000_readable_booking_references.sql` replaces one CHECK with a wider one and adds a unique index. No row changes. Roll back the application first: earlier code still writes references the wider CHECK accepts.
