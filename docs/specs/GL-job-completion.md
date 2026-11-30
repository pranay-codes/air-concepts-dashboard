# Spec pack: Green Line, vWork job completion (steps 1 and 2)

- Status: approved
- Approved by / date: human, in conversation, 30 November 2026 ("implement the changes")
- Notion page URL: not used (human-supplied findings in conversation, 30 November 2026)
- Notion last-edited date: not applicable

## Goal

When a technician completes a vWork job, the matching work item moves to **Job completed: ready to invoice** and is assigned to the entity's financial admin. The dashboard identifies which entity owns a vWork job from the job's vWork group, and matches the job to its quote by the quote reference.

## Sources

| Source | Date | Notes |
|---|---|---|
| Human findings from the client's vWork account | 30 November 2026 | Three groups, one per entity (HotAS Heat Pumps, Air Concepts (Projects), Air Concepts Services). Job templates, one per job type, are configured for all three groups. |
| [vWork API v5 documentation](https://apidocs.vworkapp.com/v5) | Read 30 November 2026 | Jobs, groups, templates, webhooks and tech notes. See `docs/spikes/gl-vwork-api.md`. |
| `docs/specs/GL-status-tracking.md` | 24 November 2026 | Stage set, vWork status mapping, job creation by third-party ID. Unchanged by this spec. |

## Requirement IDs

- **GL-COMPLETE-01**: A Director maps each vWork group to at most one entity.
- **GL-COMPLETE-02**: A vWork job belongs to an entity only when its groups resolve to exactly one mapped entity. Template ownership is no longer used to attribute a job to an entity.
- **GL-COMPLETE-03**: Job changes are detected with one incremental vWork list request per entity per sync run, at the existing configurable automatic-sync interval.
- **GL-COMPLETE-04**: A job matches an open work item in the same entity by the stored vWork job ID, otherwise by its third-party ID equal to the work item's Job ID (the quote reference), otherwise by that Job ID written in one of the job's notes (jobs created by hand in vWork).
- **GL-COMPLETE-05**: A completed job moves its work item to Job completed and assigns the entity's default owner, labelled "Financial admin".

## Acceptance criteria

### Step 1: group mapping (GL-COMPLETE-01, GL-COMPLETE-02)

- AC-1 (GL-COMPLETE-01): Given a Director, when they open the Green Line settings, they see the vWork groups read from vWork with their current entity mapping.
- AC-2 (GL-COMPLETE-01): Given a Director, when they save a set of groups for an entity, the mapping is replaced and a `SETTINGS_CHANGED` audit event records the before and after mapping.
- AC-3 (GL-COMPLETE-01, security): Given a Financial admin or Standard user, when they try to change the mapping, the request is rejected with 403. Reading the mapping for an entity requires access to that entity.
- AC-4 (GL-COMPLETE-01, negative): Given a group already mapped to entity A, when a Director maps it to entity B, the request is rejected with 409 `VWORK_GROUP_IN_USE` and nothing changes.
- AC-5 (GL-COMPLETE-02): Given a vWork job whose `group_ids` resolve to exactly one mapped entity, the job is eligible for linking only to that entity's work items.
- AC-6 (GL-COMPLETE-02, negative): Given a job with no group, an unmapped group, or groups that map to different entities, the job is never linked and is counted as ignored.
- AC-7 (GL-COMPLETE-02, security): Given a job owned by entity A, a sync run for entity B never reads it into or writes it to entity B's work items.

### Step 2: completion detection (GL-COMPLETE-03 to GL-COMPLETE-05)

- AC-8 (GL-COMPLETE-03): Given an entity with mapped groups, each sync run makes one paged request: `GET /v5/jobs.xml` with `group_ids`, `updated_at` = the last successful cursor minus five minutes, `sort_by=updated_at`, `sort_dir=asc`, `per_page=200`. Results are deduplicated by job ID.
- AC-9 (GL-COMPLETE-03): The cursor advances only after every page of a run succeeds. A failed or partial run leaves it unchanged.
- AC-10 (GL-COMPLETE-03, negative): Given vWork returns 429, the run stops, the connection's `retry_at` is set, and no cursor or work item changes are committed for the remaining jobs.
- AC-11 (GL-COMPLETE-03): The run frequency is the existing automatic-sync interval setting (minimum one minute). No new interval setting is added.
- AC-12 (GL-COMPLETE-04): Given an open work item with a stored vWork job ID, a changed job with that ID updates it.
- AC-13 (GL-COMPLETE-04): Given no stored job ID, a job whose `third_party_id` equals exactly one open work item's Job ID (case-insensitive, trimmed) in the same entity is linked to it.
- AC-14 (GL-COMPLETE-04): Given no stored job ID and no matching third-party ID, a job whose notes contain exactly one open work item's Job ID in the same entity, as a whole word (case-insensitive; for example "Ref: QU-0123"), is linked to it.
- AC-14a (GL-COMPLETE-04, negative): Given notes that mention the Job IDs of two or more different open work items, nothing is linked. A Job ID that appears only inside a longer word (for example "QU-01234" when looking for "QU-0123") does not match.
- AC-14b (GL-COMPLETE-04, negative): Given a reference that matches no item, more than one item, or an item already linked to another job, nothing is linked.
- AC-15 (GL-COMPLETE-05): Given a linked job reported as `completed`, the item moves to Job completed and is assigned to the entity's default owner. The completion time is the latest `steps[].completed_at`.
- AC-16 (GL-COMPLETE-05, negative): Given no default owner, or an inactive one, the item moves to Job completed unassigned with `NO_DEFAULT_OWNER` or `OWNER_INACTIVE` attention (existing behaviour).
- AC-17 (GL-COMPLETE-05): The settings UI labels the default owner "Financial admin" with the help text "Receives new quotes and completed jobs ready to invoice". The stage label stays "Job completed", because it also appears in activity history, the Director overview and My Work filters (implementation decision, 30 November 2026).

## Confirmed decisions

- Groups, not templates, identify the entity, because templates are shared across groups. Human, 30 November 2026.
- Assign completed jobs to the existing per-entity default owner (financial admin). Human, 30 November 2026.
- Use polling at the existing configurable interval now. The signed vWork webhook is a later task. Human, 30 November 2026.
- The quote reference (work item Job ID) is the vWork third-party ID and the matching key. Human, 30 November 2026.
- Jobs created by hand in vWork carry the quote reference in a job note. Human, 30 November 2026.

## Implementation notes

- An entity with no mapped groups keeps the existing per-job sync, so nothing changes until a Director maps groups.
- Once any group is mapped, only group ownership can link a new job; the template check applies only while no groups are mapped.
- The first incremental run reads the last 30 days. A run with more than 25 pages of 200 changes stops with `VWORK_SYNC_TOO_MANY_CHANGES` and leaves the cursor unchanged.
- Migrations: `20261130010000_gl_vwork_entity_groups.sql` and `20261130020000_gl_vwork_sync_cursors.sql`.

## Out of scope

- Draft job creation with template picker, required fields, technician and date (step 3, its own plan after a spike).
- Storing job details, job-sheet PDF and Xero attachment (step 4).
- vWork webhooks.
- Removing or changing the template-per-entity table; it remains in use for job creation until step 3.
- Any vWork write, Live access or deployment.

## Open questions

- None. Staff creating a job by hand in vWork write the quote reference in a job note (human, 30 November 2026).

## External dependencies needing a spike

| Capability | Spike note | Status |
|---|---|---|
| `group_ids` on job reads and the groups list | `docs/spikes/gl-vwork-api.md` | Documentation only; verify format on Test |
| `updated_at`, `sort_by`, `per_page=200` on job search | `docs/spikes/gl-vwork-api.md` | Documentation only; `per_page` maximum undocumented |
| Completion time from `steps[].completed_at` | `docs/spikes/gl-vwork-api.md` | Inferred from the filter description; verify on Test |
| Rate limits | `docs/spikes/gl-vwork-api.md` | No numeric limit documented; 429 handled |

## API and database contract (for human review)

- Migration `supabase/migrations/20261130010000_gl_vwork_entity_groups.sql`: table `vwork_entity_groups(group_id, entity_id, group_name, created_by, created_at)`, with RLS enabled and service_role-only grants. Step 2 adds a separate cursor migration.
- `GET /api/v1/vwork/groups` (Director): groups read from vWork, each with `groupId`, `name` and `entityId` (null if unmapped).
- `GET /api/v1/entities/{entityId}/vwork-groups` (Director, Financial admin, Standard user with entity access): the entity's mapped groups.
- `PUT /api/v1/entities/{entityId}/vwork-groups` (Director): body `{ "groups": [{ "groupId", "name" }] }`, up to 20 entries, replacing the entity's mapping.

## Test plan

| Acceptance criterion | Named test | Level |
|---|---|---|
| AC-1, AC-3 | `VworkGroupsControllerTest` (GL-COMPLETE-01) | Web slice |
| AC-2, AC-4 | `VworkGroupsServiceTest`, `VworkGroupsRepositoryIT` (GL-COMPLETE-01) | Unit, integration (CI) |
| AC-5, AC-6 | `VworkJobMatcherTest` group cases (GL-COMPLETE-02) | Unit |
| AC-7 | `VworkSyncTest` cross-entity case (GL-COMPLETE-02) | Unit |
| AC-8 to AC-11 | `VworkSyncTest`, `VworkLiveClientTest` (GL-COMPLETE-03) | Unit |
| AC-12 to AC-14b | `VworkJobMatcherTest`, `VworkMirrorServiceTest`, `VworkLiveClientTest` notes parsing (GL-COMPLETE-04) | Unit |
| AC-15, AC-16 | `StageMachineTest`, `VworkLiveClientTest` completion time (GL-COMPLETE-05) | Unit |
| AC-1, AC-17 | Settings and work item Vitest specs (GL-COMPLETE-01, GL-COMPLETE-05) | Component |
