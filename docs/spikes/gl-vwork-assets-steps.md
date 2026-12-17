# Spike: vWork assets and step addresses (DEF-085, DEF-086)

Method: documentation only, read 17 December 2026. No vWork account was used and no requests were sent. Status: **partial**.

Sources: `apidocs.vworkapp.com/v5/assets`, `/v5/assets/list-all-assets`, `/v5/templates/retrieve-a-specific-template`,
`/v5-templated-jobs/jobs-and-assets`, `/v5-templated-jobs/jobs-and-steps`.

| Capability | Status | Evidence and decision |
|---|---|---|
| List assets | documented | `GET /v5/assets.xml`, paged. No search or filter is documented, so the dashboard reads every page. |
| Create asset | partial | `POST /v5/assets.xml` with `name`, `group_ids`, `location/formatted_address`. Only `name` is stated as required; whether an asset without a customer or coordinates is accepted is **unverified**. |
| Unique names and duplicates | undocumented | `name` is described as unique. Behaviour on a duplicate is **unknown**. |
| Asset on a templated job | partial | `<asset_id>` on `clone.xml`. Whether it replaces a template's own asset is **unverified**. |
| Template step names | documented | `GET /v5/templates/{id}.xml` returns `steps/step/name`. |
| Step address on clone | partial | `steps/step` identified by `name` or `order`, with `location/formatted_address`. vWork says to send `lat` and `lng` too; sending the address alone is **unverified**. Whether unlisted template steps are kept is **unverified**. |

## Verify on the Test environment before enabling Live
1. An asset is created without customer or coordinates, and appears only for the entity's group.
2. A second job at the same address reuses it.
3. The job shows that asset, including for a template that has its own asset.
4. En Route, Arrived on Site and Completed Job show the address, and no template step is lost.
5. The configured templates use those three step names.
6. The asset list's paging attributes match the parser.
