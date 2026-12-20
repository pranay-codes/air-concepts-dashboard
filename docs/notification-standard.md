# Notification Standard

Applies to every frontend page. It refines section 4 of the [UI/UX Design Specification](ui-ux-design-specification.md): success is non-interrupting, critical errors are persistent, and a notification is never the only place an actionable error appears.

## Choosing a pattern

| Situation | Pattern | Behaviour |
|---|---|---|
| Routine outcome of an action (saved, deleted, sync complete) | Toast, `success` or `information` | Dismisses itself after 5 s |
| Recoverable restriction (sync cooldown) | Toast, `warning` | Dismisses after 8 s, or stays (`duration: 0`) when the user must act |
| An action failed | Toast, `error` | Stays until dismissed. The same problem must also be visible where the user can fix it (inline error, retry control) |
| Persistent or contextual state (empty state, missing permission, lost connection, stale data, unsaved-change hold) | Inline banner: `Notice` or `Failure` from `ui/Feedback` | In page flow, compact, no auto-dismiss, goes away when the state resolves |
| Invalid input | Field error beside the field, linked with `aria-describedby`, plus focus on the first invalid field | Unchanged |
| Work in progress | Spinner and label inside the initiating button (`Button busy`) | No toast |

Never use a banner for a one-off success message, and never use a toast for state the user needs to keep seeing.

## Using toasts

```ts
import { toast } from "../ui/toast/toastStore";
toast.success("Settings saved.");
toast.error({ key: "sync-result", title: "Sync failed.", detail: ["Xero quotes: not connected"] });
```

- In a component that keeps its outcome in state, render `<Announce message={saved} />` (`ui/toast/Toaster`) instead of a `Notice`.
- `key` identifies a notification. Repeating a key refreshes it (and restarts its timer) rather than adding a duplicate; without a key, identical title and detail are treated as the same.
- Keep the title to one short sentence. Put per-item lines in `detail`.
- `<Toaster />` is mounted once, in the signed-in workspace. A second mount renders nothing, so tests may mount their own. `src/test/setup.ts` mounts one for every test and clears the store afterwards.
- Do not put tokens, provider payloads or protected data in a notification.

## Visual and behavioural rules

- Toasts are fixed-position (bottom right on desktop; full-width above the bottom navigation on screens under 768 px, so the header and page heading are never covered; safe areas respected), so they never move page content.
- At most 3 are visible; the oldest is dropped first.
- Tone is shown by icon and a visually hidden label as well as colour. Colours come from the shared `--success`, `--information`, `--warning` and `--error` tokens.
- One dismiss control (✕), 28 px minimum and 44 px on touch screens. Escape closes the focused toast. Hover with a mouse, or keyboard focus, pauses the timer.
- `success`, `information` and `warning` use `role="status"` (polite); `error` uses `role="alert"`. All sit in one labelled "Notifications" region.
- Animation is brief and disabled by `prefers-reduced-motion`.
- Banners use the same tones and tokens, a 4 px left accent, small text and `--space-2`/`--space-3` padding.

## Sync workflow

- The Sync Workflows button shows a spinner and "Syncing…" while a run is in progress and is disabled.
- Completion shows a "Sync complete." toast. A partial result shows a warning toast and a failure shows an error toast; both stay until dismissed and list the affected steps and entities.
- A refusal because a sync ran within the last minute (`SYNC_RATE_LIMITED`) is a warning, not a failure. The button is disabled and reads "Sync available in m:ss" until the wait ends. The server sends no wait time for this refusal, so the dashboard uses 60 s, or the server's `Retry-After` when one is sent.

## Review checklist

- Is each message in the right pattern from the table above?
- No new ad-hoc `role="alert"` cards or "Dismiss" buttons for routine outcomes.
- Errors the user must act on are visible inline, not only in a toast.
- Nothing shifts layout when a notification appears.
- Tests assert the notification by role and text.
