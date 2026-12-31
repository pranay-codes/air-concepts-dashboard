# SR-ADDR-01 and SR-COLS-01: address picker and side-by-side request records

Status: requested by the human on 31 December 2026 through two "Not started" entries in the Bug and Feature Tracker, with an instruction to resolve routine ambiguities and continue to a PR.

- [On creating a new contact service job, the address needs to pop up with the address picker](https://app.notion.com/p/4475eb94886480cdb335f89f3047d2d6)
- [Display service request cards as columns instead of rows](https://app.notion.com/p/4475eb948864809b971eee9a271cf3ef)

## Requirements

- SR-ADDR-01: Typing in Site address on the request form lists matching New Zealand addresses. Choosing one fills the field.
- SR-ADDR-02: Billing address for a customer without a Xero contact has the same suggestions, and still accepts a PO Box.
- SR-ADDR-03: A typed address that is not in the list can still be saved: new builds may be missing, and an outage must not stop a request. The form says when nothing matches or the lookup is unavailable. The existing site address rules (DEF-085) are unchanged.
- SR-ADDR-04: The lookup needs an active role and read access to Requests. Only the address text is sent to the provider.
- SR-COLS-01: Appointments, Quotes, and Jobs and invoices sit side by side in more compact cards when there is room, and stack on narrow screens without horizontal scrolling. Reading and focus order stay the same.

## Provider

Source: the public LINZ NZ Addresses feature layer, `services.arcgis.com/xdsHIIxuCWByZiCB/.../LINZ_NZ_Addresses/FeatureServer/0`, published by LINZ (`administrator_LINZ`) under CC BY 4.0, which requires attribution. The form shows it.

Checked with read-only queries on 31 December 2026:

- It answers without an account or key, in about 0.4 to 1.8 seconds for an address starting with a number.
- `LIKE` ignores case. `full_address_ascii` holds the address without macrons. `address_number` is indexed.
- Units are written `1/12 Queen Street`. There are no postcodes.
- A rejected query returns HTTP 200 with an `error` body.

Not established: a published service level or rate limit for this layer. A search therefore starts only once there is a street number and part of a street name, 300 ms after typing stops.

Alternatives not chosen: Addressfinder (paid plan needed for API access), NZ Post AddressChecker (needs an approved commercial account) and the LINZ Data Service WFS (same data, needs a key).

## Plan

Backend: `addresses/AddressLookup`, `config/AddressLookupConfig`, `web/AddressController`, one entry in `RequestRoutes`, and the OpenAPI snapshot. Frontend: `AddressPicker` on the shared `ScheduleCombobox`, `ServiceRequestForm`, `RequestRecords` and `serviceRequests.css`. No migration, setting, secret or Xero or vWork change.

Tests: `AddressLookupTest`, `AddressEndpointTest`, `AddressPicker.test.tsx`, `ServiceRequestDetail.test.tsx`, `service-requests.spec.ts`.

Rollback: redeploy the previous release. No data changes.
