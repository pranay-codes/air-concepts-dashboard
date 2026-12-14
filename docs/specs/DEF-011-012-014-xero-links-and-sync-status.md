# DEF-011, DEF-012, DEF-014: Xero edit links and compact sync status

Source: UAT Defect Register. Test cases E2E-001 (DEF-012) and E2E-003 (DEF-011, DEF-014).

## DEF-011: invoice link on a service request
- A request's job with a Xero invoice shows **Edit in Xero** (new tab), for a Director or Financial Admin only. The server withholds the address from other roles.
- The same role rule now applies to the invoice link on vWork job pages.
- There is no link for an invoice from an organisation the entity is no longer connected to (SR-INT-02).

## DEF-012: quote link opens the editable quote
- Quote links open `/quotes/edit/` in place of `/quotes/view/`; the request page says **Edit in Xero**.
- DEF-004 is unchanged: Standard Users get no Xero quote link.
- Request pages name the organisation by its short code when a Director has entered one.
- The address format is unverified: [spike note](../spikes/def-011-012-xero-edit-deeplinks.md).

## DEF-014: sync status takes less room
The Quotes and My Work headers showed two "data as at" lines, a "Dashboard updated" line and a **Sync details** block.

- The header shows one line, closed by default: **Data as at** the older of the last successful Xero and vWork syncs.
- A system that is syncing, failed or never synced is named with a badge on that line. With any system never synced, the line says **Sync time unknown**.
- Opening the line shows each system's time and latest runs, and when the dashboard was read.
- The warning for a failed latest sync stays visible below the header.

Research: progressive disclosure keeps what users often need visible and moves the rest behind a labelled control
([NN/g](https://www.nngroup.com/articles/progressive-disclosure/)); background state and failures must stay visible
([NN/g](https://www.nngroup.com/articles/visibility-system-status/)); a short details control suits information only some
users need ([GOV.UK](https://design-system.service.gov.uk/components/details/)). A native `details` element was chosen over
a popover: it needs no dependency and is keyboard and screen-reader operable.

Not changed: the application header's **Last successful sync** line, the Forecast header and the vWork jobs header, which
are one line each.
