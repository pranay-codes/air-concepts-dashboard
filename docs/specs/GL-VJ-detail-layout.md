# GL-VJ-DL: vWork job detail layout

Status: from the human's brief of 9 December 2026 (Pacific/Auckland). Frontend only. No changes to the API, data, permissions or button visibility conditions.

## Problem
On the vWork job detail page, "Create draft invoice" and "Link existing invoice" sit at the bottom of a stacked Invoicing card. They fall below the fold on a 1366×768 desktop and far down the page on mobile.

## Requirements
| ID | Requirement |
| --- | --- |
| GL-VJ-DL-01 | A status header under the title shows the invoicing status badge, the required next action and the primary action on one row. |
| GL-VJ-DL-02 | From 64rem (1024px), the Invoicing and vWork cards sit side by side. |
| GL-VJ-DL-03 | Rows use a compact two-column label and value grid with reduced vertical padding. |
| GL-VJ-DL-04 | "Create draft invoice" (primary, dominant) and "Link existing invoice" (secondary) sit on one row. |
| GL-VJ-DL-05 | Assigned to, Linked quote and Linked invoice form a compact block beside the status. |
| GL-VJ-DL-06 | "Back to vWork jobs" uses the low-emphasis back control. |
| GL-VJ-DL-07 | Below 48rem, cards stack in a single column, with Invoicing before vWork. |
| GL-VJ-DL-08 | Below 48rem, each label sits above its value. |
| GL-VJ-DL-09 | Below 48rem, both invoicing buttons are full width and at least 44px tall. |
| GL-VJ-DL-10 | Below 48rem, "Create draft invoice" is pinned in a bottom action bar above the main navigation, with safe-area padding. The page has extra bottom padding so the bar never covers content. |
| GL-VJ-DL-11 | Below 48rem, the Assigned to select is full width and at least 44px tall. |
| GL-VJ-DL-12 | No horizontal scrolling at any width, down to 320px. Long numbers wrap. |
| GL-VJ-DL-13 | The back control has a touch target of at least 44px on mobile and on coarse pointers. |
| GL-VJ-DL-14 | An unavailable action is shown disabled, with a short visible reason linked by `aria-describedby`. |
| GL-VJ-DL-15 | Buttons show a busy state while an action runs, and a second tap cannot start a second invoice. |
| GL-VJ-DL-16 | "Open in Xero" stays a plain link, with a 44px target on mobile and on coarse pointers. |

## Decisions
- Each action is rendered once. Below 48rem, CSS turns the primary's slot into the fixed bar, so assistive technology never finds duplicate buttons.
- Disabled-with-reason (DL-14) applies while invoicing is still open but waiting on a prerequisite: the job is not completed, deleted, or in a status that is not ready. Once invoicing is resolved (an invoice is linked, the job is Invoiced, or no invoice is needed), the action stays hidden, as do actions the role cannot use. This follows the UI/UX specification ("Hide irrelevant actions; explain disabled actions when a prerequisite is useful to understand") and the existing GL-VJ tests.
- DL-15: after a draft is created, "Create draft invoice" stays disabled and busy until the next server read replaces the stale job. The invoice dialog already prevents concurrent submits, and the backend write is idempotent.
- The workspace shell publishes the measured height of the mobile navigation as `--bottom-nav-height`. Labels can wrap, so this height is not fixed.
- Status names such as "Ready to Invoice" and "Mark as Invoiced" are shared domain labels and stay unchanged. New labels use sentence case.

## Out of scope (raised separately)
- The mobile workspace header (account area, entity selector, Xero connection and Sync Workflows) takes about 330px above every page on a phone. Compacting it is a separate task.

## Verification
- Vitest: `GL-VJ-DL` cases in `frontend/src/vworkjobs/VworkJobs.test.tsx`.
- Playwright: `frontend/e2e/vwork-job-detail.spec.ts`, at 1920×1080, 1366×768, 1024×768, 768×1024, 320×640 and iPhone 13 emulation with touch.
