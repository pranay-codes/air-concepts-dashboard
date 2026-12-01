# vWork positive lookup plan

Goal: resolve an uncertain creation when vWork returns an identifiable matching job; never treat an unverified negative as proof that creation failed.

Approved design: `docs/superpowers/specs/2026-12-01-vwork-creation-recovery-design.md`. The user's follow-up explicitly requests fixing the backend lookup and a new PR.

1. Add failing tests in `VworkOperationReconcilerTest` for a live positive match and a negative held for review. Keep existing permission, connection and ownership checks in `VworkOperationLookupContext`, `VworkOperationLookupCommit` and `VworkOperationCompletion`.
2. Change `VworkOperationReconciler` so a live read can return a positive result, while the unverified negative cannot transition the operation to failed or permit retry. Do not call a provider write.
3. Document the official lookup contract and the unverified negative semantics in `docs/spikes/gl-vwork-job-create.md`; run focused tests, independent review and CI; open a PR against main.

Definition of done: an exact positive lookup can link only after existing entity and connection checks; a missing, ambiguous, invalid, unauthorised or failed lookup never clears the hold or triggers creation. Synthetic tests pass, and Test-account verification is reported separately.
