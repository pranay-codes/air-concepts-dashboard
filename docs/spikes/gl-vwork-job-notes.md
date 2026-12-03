# Spike: adding a note to an existing vWork job without overwriting notes

## Question
- Which supported vWork API mechanism adds a note to an existing job, and how can the dashboard prevent duplicate notes?

## Method
- Read https://apidocs.vworkapp.com/v5-jobs/jobs-and-notes, .../job-basics/update-a-specific-job, .../job-basics/retrieve-a-specific-job, .../job-basics/remove-a-note-from-a-job and .../section/tech-notes on 2 December 2026. No Test account.

## Findings
Confirmed by documentation:
- `PUT https://go.vworkapp.com/api/v5/jobs/{id}.xml?api_key=…` updates a job; a PATCH to the same URL behaves the same way. Headers: `Accept-Encoding: gzip` (otherwise 406) and `Content-Type: application/xml; charset=utf-8`. The success response is 200 with the full job XML.
- The documented note fragment is `<notes type="array"><note><body>…</body></note></notes>`, sent "in a PUT or a POST".
- "Adding a note to a job does not remove or overwrite old notes, it simply adds a new note to the array." Update states that all other fields remain unchanged.
- Notes are visible to all vWork users and can be edited or removed only by their author. `DELETE /v5/jobs/{id}/notes/{note_id}.xml` exists.
- Notes are read back through `GET /v5/jobs/{id}.xml` as `<notes type="array">`; `body` is the only documented note field.
- Errors: 401, 404, 406, 422 (XML `<errors>`), 429, 500.

Inference, not documented (unverified):
- The `<notes>` fragment is wrapped in a `<job>` root for the PUT (the Update page examples use a `<job>` root).
- Note children other than `body` (id, author, time) appear in the GET response.
- There is no documented note length limit.

## Decision
- Partial. The dashboard sends `PUT /v5/jobs/{id}.xml` with `<job><notes type="array"><note><body>…</body></note></notes></job>`.
- Duplicate guard: one database row per job, kind and invoice, plus an exact-body match against the notes read back before any post, and after any timeout or unknown outcome. A match marks the note as posted without a second post. No marker text is added to the visible note.
- **Human decision, 3 December 2026:** always attempt invoice-note writes when the vWork connection is configured; remove the `VWORK_NOTES_ENABLED` flag. Persisted notes remain pending or retryable when the connection is unavailable or vWork rejects or does not confirm a write. The job update wrapper remains unverified against the account; use the documented `PUT` job update and record account-specific verification separately.

## Date
- 2026-12-03

## Evidence
- The vWork pages listed above (read 2026-12-02).
