# Quotes page changes

Status: approved by user, 11 December 2026.

## Goal and acceptance criteria

- QUOTES-01: Rename the Service jobs page and its navigation and accessible labels to Quotes.
- QUOTES-02: Default the Quotes page to Xero accepted quotes; users can select other statuses or clear the filter. Reset the default when switching entity.
- QUOTES-03: Hide the Needs a Job ID warning wherever displayed, without changing job ID selection or other warnings.

## Plan and definition of done

Update the workspace, quotes list, quote detail and My Work displays and related frontend tests. Verify initial and cleared filters, warning removal and existing navigation. Run focused frontend tests, typecheck, lint and build; record checks not run in the PR. No API, database or provider changes.
