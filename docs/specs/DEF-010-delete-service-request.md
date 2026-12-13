# DEF-010: Delete a service request

Source: defect text supplied by the human on 14 December 2026, with an instruction to implement and open a PR without
stopping at planning. The rules under "Decisions" were chosen during implementation and need confirmation at review.

## Requirements

- Delete is offered on the Requests list and on the request page, with a confirmation dialog.
- A request with linked records that deletion would disturb cannot be deleted, and the dialog says why.
- Role and entity are checked in the frontend and on every backend call.
- A deleted request leaves every active view and count without a manual refresh.
- No linked record and no Xero or vWork data is changed.

## Decisions

- **Soft delete.** `deleted_at` and `deleted_by` are set. The row, its reference number and its append-only history stay,
  and a `DELETED` event is recorded. There is no restore screen.
- **Who:** Director and Financial Admin, the same roles that can unlink and close. Not the Service Manager.
- **Blocked by:** an appointment or work period that is not cancelled; a Xero quote; a vWork job; a Xero invoice (held
  on a linked job); a draft quote or Xero contact creation that is queued, running or not confirmed.
- **Allowed:** open or closed requests with none of the above. Cancelled appointments stay attached to the deleted
  request and no longer show its reference. A Xero contact already created or linked is left in Xero.
- A deleted request answers as unavailable. Repeating a delete succeeds and changes nothing.
- A stale version is refused.

## API

- `GET /api/v1/service-requests/{id}/deletion` returns `reference`, `version`, `deletable`, `blockers[]`.
- `DELETE /api/v1/service-requests/{id}?version=N` returns 204, or 409 `SERVICE_REQUEST_NOT_DELETABLE` or
  `SERVICE_REQUEST_CHANGED`.
