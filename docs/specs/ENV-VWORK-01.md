# Spec pack: ENV-VWORK-01 Test and Live vWork job isolation

- Status: approved
- Approved by / date: human approval of the implementation plan, 20 December 2026
- Notion page URL: none (human instruction in session)
- Notion last-edited date: not applicable

## Goal
Test and Live share one vWork group. Each must act only on its own jobs.

## Requirement IDs
- ENV-VWORK-01

## Acceptance criteria
- AC-1: Given the Test environment, when a vWork job is created, then the first line of its note is
  `[TEST ENVIRONMENT JOB] Do not action.` and its third-party ID is `TEST-<quote number>`.
- AC-2: Given the Live environment, when a vWork job is created, then it has no marker and the plain quote number.
- AC-3: Given the Live environment, when sync, webhook or Refresh reads a marked job (or one whose third-party ID starts
  with `TEST-`), then it is not recorded, linked or updated.
- AC-4: Given the Test environment, when sync, webhook or Refresh reads an unmarked job, then it is not recorded, linked
  or updated. A marked job is read with the `TEST-` prefix removed.
- AC-5: Neither environment writes a note or planned time to a job belonging to the other.
- AC-6: The same quote number in both environments does not link across them.
- AC-7: A long job note still carries the marker.
- AC-8: Startup fails when vWork mode is `live` and `VWORK_ENVIRONMENT` is not `test` or `live`. Deployed hosts take the
  value from Compose's `ENVIRONMENT`.

## Confirmed decisions
- Both environments keep vWork group 9418 (human, 20 December 2026).
- Test picks up only marked jobs, so a job typed into vWork by hand does not appear in Test (human-approved plan).

## Out of scope
- vWork customers and site assets stay shared, and Test can still update them.
- Rows Test already holds for unmarked jobs stay, but stop updating.
- No database migration.

## Open questions
- None.

## External dependencies needing a spike
| Capability | Spike note (docs/spikes/) | Status |
|---|---|---|
| Search results include job notes | gl-vwork-job-notes.md | Seen in the Test provider audit log, 20 December 2026 |
| A cloned job keeps the marker note and accepts a `TEST-` ID | none | Unverified: check on Test after both releases (see Rollout) |

## Test plan
| Acceptance criterion | Named test | Level |
|---|---|---|
| AC-1, AC-2, AC-7 | VworkEnvironmentClientTest | unit |
| AC-3, AC-4, AC-6 | VworkEnvironmentClientTest, VworkEnvironmentSyncTest, VworkWebhookProcessingTest | unit |
| AC-5 | VworkJobNoteServiceTest, VworkSchedulePushTest | unit |
| AC-8 | RequiredSettingsPostProcessorTest, ConfigurationAlignmentTest | unit |

## Rollout
Release Live before anyone creates a new job in Test. Then create one Test job, confirm the marker in vWork, that Test
picks it up and that Live does not.
