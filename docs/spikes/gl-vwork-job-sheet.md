# vWork job sheet and Xero attachment delivery

Documentation review on 7 December 2026. Status: partial. No provider account was used.

- The [vWork Jobs API](https://apidocs.vworkapp.com/v5-jobs/job-basics) returns job details, workflow steps and arbitrary custom fields. The [reports help page](https://help.vworkapp.com/hc/en-us/articles/4421984084237-What-are-vWork-Reports) describes the Job Sheet report. The published API lists no report PDF download.
- [Attachments](https://apidocs.vworkapp.com/v5/attachments), [signatures](https://apidocs.vworkapp.com/v5/signatures), and [proof of delivery](https://apidocs.vworkapp.com/v5/proof-of-delivery) document binary retrieval by ID. The current attachments reference explicitly says PDF attachment download is unsupported. Report available coordinates and addresses. A static basemap is not exposed by these APIs.
- [Xero invoices](https://developer.xero.com/documentation/api/accounting/invoices) permit 10 files of up to 25 MB apiece. The [general API limit](https://developer.xero.com/documentation/guides/oauth2/limits/) is 10 MB per request. Apply the lower ceiling. [Attachments](https://developer.xero.com/documentation/api/accounting/attachments) documents POST and attachment metadata listing. [Scopes](https://developer.xero.com/documentation/guides/oauth2/scopes/) requires accounting.attachments to write.
- A reference match alone can identify a draft to link under the existing workflow. It does not establish that the dashboard created it. A job sheet is queued on recovery only when the matched invoice ID agrees with a saved Xero creation response.
- Verify payload shape and media coverage with a representative vWork account and verify status, visibility, binary upload and reconciliation in Xero Demo before Live acceptance.
