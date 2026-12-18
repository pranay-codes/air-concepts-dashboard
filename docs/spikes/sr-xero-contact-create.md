# Spike: can the dashboard create a Xero contact safely?

## Question
- Which call creates a contact without risking an update to an existing one, what scope does it need, and how can an uncertain outcome be retried safely?

## Method
- Documentation only, 11 December 2026: Xero's published OpenAPI file and one web search. No Xero organisation was accessed and no request was sent.

## Findings
Confirmed from `XeroAPI/Xero-OpenAPI` `xero_accounting.yaml` 21.0.0:
- `PUT /Contacts` (`createContacts`): "Creates multiple contacts (bulk) in a Xero organisation". Its 200 response returns the newly created contact.
- `POST /Contacts` (`updateOrCreateContacts`): "Updates or creates one or more contacts". It can change an existing contact.
- Both require the `accounting.contacts` scope, described as "Grant read-write access to contacts and contact groups".
- Both accept an `Idempotency-Key` header: "This allows you to safely retry requests without the risk of duplicate processing. 128 character max."
- `Name` has a maximum length of 255.
- The file's 400 examples include "The contact name must be unique across all active contacts." This is an example message, not a stated rule.

Not confirmed:
- How long Xero keeps an idempotency key. The build plan recorded six minutes; the developer page could not be read this time (it renders in JavaScript).
- Everything about this app and the client's organisations: that consent grants the scope, that the call succeeds, the shape of a real rejection, and that duplicate names are refused. **Unverified.**

## Decision
- Partial. Use `PUT /Contacts` with one contact, so the call can never update an existing record.
- Search by name first (`GET /Contacts?searchTerm=`) and offer matches instead of creating.
- Reserve an operation row before calling. Treat only an HTTP 400 as a confirmed rejection; any other failure is **unknown**, and the next attempt searches Xero before it may create. Retry safety does not depend on the header.
- DEF-095 removed the switch, so contact creation now also runs automatically after a request is created. A human verifies on a Xero demo organisation before enabling: consent shows contact write access; one contact is created once; a repeated name is refused; the audit row holds no token.

## Date
- 2026-12-11

## Evidence
- https://raw.githubusercontent.com/XeroAPI/Xero-OpenAPI/master/xero_accounting.yaml (read 11 December 2026)
- https://developer.xero.com/documentation/api/accounting/contacts and https://developer.xero.com/documentation/guides/idempotent-requests/idempotency/ (11 December 2026: title only, no content retrievable)

## Billing address on contact create (SR-BILL)
- Not verified against a Xero organisation. The new-request form can send a billing address; it is written as the contact's `POBOX` address (Xero's billing address) beside the `STREET` site address, per Xero's documented Contacts address types. Tested with mocks only.
- The billing address is not stored on the request, so a later manual "Create in Xero" retry sends the site address only.
