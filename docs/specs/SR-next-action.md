# SR-NA: contextual next action on the service request page

Source: human request of 18 December 2026. Frontend only; no new status, stage, transition, API or
migration.

## Requirements

- SR-NA-01: the Next action in the Request progress card is a button that goes to the record or form
  for the server's `nextAction`. Its text is the same label the Requests list and My Work use.
- SR-NA-02: when several records match, the user chooses one.
- SR-NA-03: a missing record or missing permission shows the label and a reason, not a link.
- SR-NA-04: a page opened from a request offers "Back to service request".
- SR-NA-05: page-level buttons do not repeat the next action.

## Mapping

| Next action | Destination |
|---|---|
| Arrange an assessment, Book another visit | Scheduling form filled from the request |
| Complete the visit | The booked assessment |
| Prepare and send the quote | Draft quote editor; else the Create draft quote dialog; else visit quote details |
| Follow up the quote, Decide what happens to the quote | The linked quote |
| Create the vWork job | vWork job form for the accepted quote; else the quote |
| Schedule the job | Scheduling form with the job chosen |
| Complete the job, Create the invoice, Review the invoice | The vWork job |
| Approve and send the invoice, Waiting for payment | The invoice page; else the vWork job |
| Confirm and close | Close request dialog |
| No further action | No link |

## Decisions

- The Requests list and My Work still open the request, where the action now is.
- "Create the invoice" opens the job page, whose primary button is Create draft invoice.
- The header "Book assessment visit" is hidden when booking is the next action, and is otherwise a
  secondary button.

## Tests

`RequestNextAction.test.tsx` covers SR-NA-01 to 03; `ServiceRequestDetail.test.tsx` and
`DeepLinks.test.tsx` cover 04 and 05.
