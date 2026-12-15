# Unlinked quotes and expired quote retention — approved spec and plan

## Prompt contract

Goal: make Xero quotes without a service request actionable in My Work and manage expired quotes in the dashboard. Xero remains the source of truth; never delete or alter a Xero quote as part of archive or retention. Preserve entity isolation, existing linked work and audit history. A service request may contain multiple quotes, jobs and invoices.

## Requirements and acceptance criteria

- QUOTE-UER-01: Surface synced quotes without a linked request in My Work with appropriate actions to link an existing request, create a request from the quote, or leave it unlinked. Preserve existing role and entity permissions. Reuse existing matching and request flows where possible.
- QUOTE-UER-02: Offer dashboard archive for expired quotes. Archived quotes are distinguishable from active work and can be found and restored; archive does not change Xero.
- QUOTE-UER-03: Automatically remove all expired quotes from active dashboard views after a configurable retention period, default 90 days after expiry, whether archived or not, provided no vWork job or invoice is linked. Apply only to sent quotes whose expiry is past. Recheck eligibility atomically at removal, and retain a minimal tombstone to prevent a later sync recreating the item. Keep the Xero quote intact.
- QUOTE-UER-04: Preserve other work and recalculate any associated service request when a quote is archived or removed. Never close a request merely because its quote expired or was removed. Prevent cross-entity access and avoid deleting or damaging existing links and audit history.
- QUOTE-UER-05: Per-organisation settings expose the retention period, defaulting to 90 days, with server-side validation and existing settings permissions.

## Plan

1. Review the full UI/UX specification and existing request linking, creation, quote sync, job/invoice relationships, settings and scheduled processing. Identify exact authorised actions and permissions.
2. Define an additive migration and API contracts for archive, retention, audit and sync suppression; handle concurrent link and retention operations and organisation boundaries.
3. Add requirement-named tests for unlinked quote actions, archive/restore, retention timing, linked-job and invoice exclusions, service-request recalculation, sync reappearance and negative/security cases.
4. Implement the backend, settings and responsive My Work interface. Reuse existing request and quote flows. Update API snapshot and generated frontend types when required.
5. Run focused backend and frontend checks, applicable broader checks and browser/accessibility checks; report provider and database verification gaps. Obtain required independent review, create a PR against main and verify CI.

## Definition of done

The acceptance criteria are met with passing relevant tests, no Xero deletion, no cross-entity leakage, and no lost linked work. Review and CI evidence and any unrun checks are documented in the PR. The PR remains open for human review and merge.

## Reviewed contract

- Migration `20261214030000_quote_retention.sql` adds a per-entity retention period (1–3650 days, default 90) and dashboard archive/removal timestamps to existing quote work items. This is additive and does not change Xero or physically delete data. Retaining the work-item identity also prevents sync from creating a duplicate and preserves linked history.
- Extend the existing entity workflow settings read/write contract with `quoteRetentionDays`. A missing value in an older client preserves the current setting. Only users who can already change workflow settings can change it.
- Add entity-scoped archive and restore quote actions with optimistic concurrency and existing quote authorisation. Archive is available for expired sent quotes. Restore clears the archive marker, but an eligible quote remains subject to automatic removal. Removal hides the quote from normal dashboard views while retaining its local identity and audit trail.
- Proposed HTTP operations: `POST /api/v1/entities/{entityId}/work-items/{itemId}/archive` and `/restore`, each accepting `{ "version": integer }` and returning the updated work-item representation. Stale versions return 409; unauthorised or cross-entity access is rejected. The quote list exposes an archived filter and archived state so the restore action is reachable. My Work excludes archived and removed items.
- The scheduled retention process rechecks the current Xero quote status, expiry, configured period, linked vWork job, linked invoice and in-flight operations under lock before marking a quote removed. Sync continues to update the retained identity rather than re-creating an item. The retention process does not write to Xero.
- Request status derivation and quote visibility must consistently account for lifecycle state. My Work adds the request-linking and creation actions without bypassing role or entity permissions.
- A removed quote remains as a labelled history entry on its linked service request. Finance can unlink that history entry; the request remains open and requires a decision. Restoring an expired archived quote does not reset the retention deadline. A subsequently synced accepted quote, renewed quote, or confirmed linked vWork job returns to active dashboard work.
