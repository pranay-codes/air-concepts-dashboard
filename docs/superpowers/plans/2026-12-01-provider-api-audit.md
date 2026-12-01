# Provider API audit implementation plan

**Goal:** Record safe, bounded diagnostics for Xero and vWork requests with configurable retention.

**Spec:** `docs/specs/provider-api-audit.md`

**Architecture:** A fail-closed body sanitiser feeds a shared isolated database recorder. Instrument each provider transport and run a bounded scheduled cleanup. Audit errors never alter provider operations.

## Tasks

1. Test and implement JSON/XML body sanitisation, strict limits, omission, and secret removal.
2. Add the forward-only restricted audit table and separate-transaction persistence; test database failure isolation and timed cleanup.
3. Instrument Xero accounting and OAuth transports and the vWork transport; test success, provider errors, transport errors, response preservation and binary omission.
4. Document configuration and limitations, run backend and relevant integration checks, review security and entity isolation, then open a PR against main.

No production provider calls or hosted database access. The original failure remains unverified.
