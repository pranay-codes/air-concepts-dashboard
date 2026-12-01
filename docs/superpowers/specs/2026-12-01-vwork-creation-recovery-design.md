# vWork job creation and recovery

## Prompt contract

Goal: let staff create a vWork job from an accepted quote, see an accurate result, and recover a failed or uncertain attempt without creating duplicates or linking another entity's job. Retain the existing price, permission and connection safeguards. Never treat a timeout, malformed response, failed lookup or unverified negative lookup as proof that no job exists. Do not contact Live or expose credentials or provider payloads.

## Approach

Use the existing persisted operation and reference, rather than an automatic blind retry or a manual reset. Before creation, validate the draft and lookup; persist the attempt before the write. On a confirmed success, validate the returned identity and entity ownership and save the link. On an uncertain outcome, retain the hold and reconcile by the saved reference; link only an unambiguous, ownership-validated result. Permit a retry only when a provider response or a verified lookup establishes that no job was created. Preserve the existing live verification gate until the lookup and negative-result semantics are established in Test.

Separate provably rejected requests from uncertain writes only where provider evidence supports the classification. Preserve a safe, actionable error and refresh the item after an operation changes its version. Make duplicate dashboard references and vWork outcome messages distinct. Never surface unfiltered provider response bodies.

Alternative: allow staff to clear an unknown operation and retry. This cannot establish whether a request succeeded and risks duplicates. Alternative: block all recovery indefinitely; safe but leaves staff unable to complete the workflow. The selected approach preserves the hold while providing evidence-based recovery.

## Implementation and checks

- Review `CreateJobService`, `VworkLiveClient`, `VworkOperationReconciler`, operation reservation/completion and lookup tests. Confirm the documented response and lookup contract in a spike; account behaviour requires synthetic Test evidence.
- Update the service and provider adapter only for proven outcome classifications; keep uncertain responses and any unverified negative search pending. Verify provider connection revision and group ownership before linking.
- Update job detail and create form messaging and refresh behaviour, following `docs/ui-ux-design-specification.md`; retain accessible status and controls.
- Add focused regression tests for confirmed rejection, timeout, malformed response, local completion failure, found and not-found reconciliation, duplicate references, connection changes and entity isolation. Run applicable backend and frontend checks and report missing CI or Test evidence.
- Open a PR against current `main`; do not deploy or perform provider writes to Live.

## Definition of done

The user can distinguish confirmed creation, confirmed rejection and an uncertain attempt. No uncertain attempt is repeated without verified evidence that it did not create a job. The correct entity alone can link a confirmed job. Focused tests pass; provider-specific Test verification and any unavailable checks are explicitly recorded. The PR describes the resulting behaviour, evidence and remaining verification.

## Open verification

The existing `docs/spikes/gl-vwork-job-create.md` reports partial evidence for customer third-party IDs, duplicate handling and timeout reconciliation, including whether a negative lookup is reliable. An account-specific Test or sandbox check and a sanitised failure response are needed to confirm these behaviours; documentation alone must not be represented as Test verification.
