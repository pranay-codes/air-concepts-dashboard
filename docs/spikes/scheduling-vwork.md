# vWork scheduling feasibility — 10 December 2026

Status: partial; published API reviewed, relevant account configuration and provider sandbox unverified. No account was accessed and no provider writes were made.

Question: can one existing operational job have multiple workers and non-contiguous scheduling periods, managed independently through the API without independent completion/billing?

Evidence retrieved on 10 December 2026:

- [Official Jobs API](https://apidocs.vworkapp.com/_bundle/v5-jobs.json?download): Worker assignment describes `worker_id` / `worker_third_party_id`, `planned_start_at` and `planned_duration`. The Multiple Workers section explicitly describes API support as incomplete and requires dispatchers to add subworkers. Broadcast dispatch accepts several worker IDs but awards the job to the first accepting worker; it is not simultaneous allocation. No documented independently addressable visits collection was found.
- [Official multi-worker use cases](https://help.vworkapp.com/hc/en-us/articles/360050876572-Multiple-worker-jobs-and-different-use-cases): secondary workers receive separate linked jobs, start/pause/complete independently; API creation of linked multi-worker jobs is unsupported. Reassigning a single job cannot schedule later stages independently.
- [Account feature setup](https://help.vworkapp.com/hc/en-us/articles/115001189111-Can-I-add-multiple-workers-to-a-single-job): multiple workers requires account enablement and template configuration. No evidence of this account's configuration is available.

Decision: outbound multi-worker/multi-period scheduling, assignment deletion/import reconciliation and child-job invoice semantics are blocked under FR-09. A worker-ID list would broadcast rather than allocate; sequential PUTs would overwrite earlier schedules; creating new normal jobs risks duplicate/premature invoices. None is safe to implement as an undocumented workaround.

Continue all unaffected local functionality, preserving the full multi-assignment/multi-period model. Operational entries retain an explicit `VWORK_SCHEDULING_UNSUPPORTED` failure; they are never reported as synced and are never automatically replayed. Quoting is dashboard-only. Existing vWork synchronisation/webhooks and billing remain unchanged.

Viable options requiring approval/evidence: (1) obtain a provider-supported visits/assignment API and sandbox contract, then implement verified mappings and reconciliation; (2) approve dashboard-owned allocation with manual vWork dispatch; (3) prove a linked project/job representation with provider-supported APIs and an approved invoice aggregation/completion design before implementing it. This implementation does not silently select options 2 or 3.

To unblock: provider confirmation of CRUD/read/deletion/version semantics and worker mappings, account feature confirmation in a safe environment, and synthetic tests showing that multi-period completion yields one commercial invoice. Retry/backoff cannot resolve a missing provider capability.
