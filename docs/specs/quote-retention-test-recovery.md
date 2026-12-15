# Quote retention migration recovery on Test

The approved quote-retention migration `20261214030000_quote_retention.sql` was merged after `20261215010000_forecast_grid_highlights.sql` had already reached Test. Supabase refused the out-of-order migration, while the independently deployed API began using its columns. The human approved this narrowly scoped Test-only CI recovery on 15 December 2026.

## Contract and definition of done

- QUOTE-REC-01: In the existing Test migration job, inspect the remote migration list before the normal migration action. Recover only if the quote-retention migration is the sole pending migration, is older than an already applied migration, and matches the reviewed file's SHA-256. Refuse unknown remote migrations, malformed or incomplete history, additional pending migrations, or an unexpected dry-run list.
- QUOTE-REC-02: Apply the existing file through the Supabase CLI in CI with out-of-order inclusion only after that guard and a matching dry run. Skip Vault changes and do not include seeds or roles. Never edit, rename, reset, repair, or mark a migration as applied without executing it. If already applied, use the existing normal migration path. Leave the shared Test/Live migration action unchanged.
- QUOTE-REC-03: The Test job remains restricted to main pushes, the Test environment and its existing concurrency group. The existing normal CI action verifies migration history and read-only schema tests after recovery. Add read-only checks for the three quote-retention columns.
- QUOTE-REC-04: Automated tests cover the approved history, already-applied and forward-only histories, unexpected extra or remote-only migrations, malformed outputs, changed file, and dry-run mismatch. PR validation runs without hosted credentials.

The fix is complete after review, passing CI and a human merge causes the Test migration job to complete, the schema check passes, and an authorised user confirms My Work loads in Test. CI is the only hosted database path; no Live resource or deployment is authorised.

After Test confirms the quote-retention version is applied and My Work works, remove the one-time recovery step and its guard in a separate reviewed change; retain the schema check. Live migration history has not been inspected, and any later Live release must resolve its own migration ordering through its approved release process.
