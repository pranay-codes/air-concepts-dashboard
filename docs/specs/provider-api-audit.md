# Provider API audit trail

## Prompt contract

Goal: record diagnostic evidence for outbound Xero and vWork requests in a shared database table, including sanitised request and response bodies. Retention defaults to 30 days and is configurable. The human approved the scope and requested implementation using best judgement on 1 December 2026.

Constraints: never store credentials, tokens, authorisation headers, API keys, raw URLs with query strings, binary attachments or arbitrary provider text. Store only explicitly allowlisted body fields; omit bodies when parsing or sanitisation cannot be proven safe. OAuth bodies are omitted. Entity identity must be derived from trusted server context; if unavailable, leave it null. No new provider writes, automatic retries or weakening of unknown-outcome handling. Hosted databases and Live resources must not be accessed during development.

Failure modes: audit persistence must not change the result of a provider call, retry an external write, or break the surrounding transaction. Capture transport failures with no response status. Bounded body capture must not change the response delivered to callers. An audit failure must generate a safe operational signal without logging the body or credentials.

## Database contract

Create `public.provider_api_audit` with UUID primary key, creation timestamp, provider, operation path template, HTTP method, nullable entity ID, per-attempt correlation ID, HTTP status, elapsed milliseconds, outcome, and sanitised request and response bodies. Null bodies indicate that data was absent or omitted. Bound body sizes, enable RLS, revoke public/anon/authenticated privileges, and grant only required service-role access. Index the timestamp for retention. Purge only records older than the configured retention period in bounded batches; default 30 days. Record no auth headers, query values or raw path identifiers.

## Acceptance criteria

- AUDIT-01: Xero accounting and OAuth requests and all live vWork requests use the same audit structure, including failed and timed-out attempts.
- AUDIT-02: Sanitised bodies preserve allowlisted diagnostic structure and values; OAuth, binary, unsupported, invalid, over-limit and untrusted bodies are omitted safely.
- AUDIT-03: No credentials, personally identifying fields, customer financial values or raw provider text enter the audit database or logs. Tests exercise nested and malformed payloads and secrets in URLs and bodies.
- AUDIT-04: Recording failures do not change provider responses or transaction outcomes; tests cover provider writes and transport errors.
- AUDIT-05: Scheduled cleanup uses configurable positive retention with a 30-day default and bounded deletions; database checks run against disposable PostgreSQL in CI.
- AUDIT-06: No API endpoint or frontend is introduced. Access is restricted to server-side database administration.

## Definition of done

The integration paths and retention are covered by synthetic tests, redaction and entity isolation are reviewed, backend checks pass, a separate reviewer checks the diff, and a PR against main states test and provider-verification limitations. Audit evidence is prospective and cannot recover the original PO123 failure.
