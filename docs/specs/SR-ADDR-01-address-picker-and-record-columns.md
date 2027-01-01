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

## Address search performance follow-up (1 January 2027)

Contract: retain the existing authenticated endpoint, full-address strings, free-text entry, keyboard interaction and LINZ attribution. Search requires a street number and name, is debounced by 300 ms, aborts when input changes, and requests eight results, JSON, one output field and no geometry. Search results are cached for 60 seconds per mounted picker (50 entries) and per server process (256 entries); failures are not cached. The HTTP response remains no-store and every backend request is authorised. Exact normalized queries only are reused: a capped prefix result is not a complete set for a longer query. Existing 502/timeout/rate-limit handling leaves free text available.

LINZ layer 123113 is exposed through ArcGIS FeatureServer layer 0. On 1 January 2027 its live metadata confirmed `address_number` (integer), `full_address_ascii` (string) and `full_address` (string). See https://data.linz.govt.nz/layer/123113-nz-addresses/ and its linked post-March 2026 data dictionary. The service updates weekly; no provider SLA or rate limit is established. Existing matching semantics and geographic scope are unchanged.

For an identical search within the TTL, the picker avoids a second API request and the server avoids a second provider request for other picker instances. Distinct prefixes still require separate requests. These are request-count observations, not measured p50/p95 latency. The cache is process-local, and concurrent first misses can still duplicate upstream calls.

If cold search latency remains unacceptable, first measure provider and application percentiles. A future indexed address replica could import layer 123113, index normalized address numbers and text, and apply verified incremental changesets with a checkpoint, deletion handling, reconciliation and freshness monitoring. Keep the existing string response as the typeahead contract; only introduce feature or parcel hydration if a separate user requirement needs it. This requires a separately approved migration, data refresh design, provider capability verification and operational ownership; it is not justified by the current measurements.
