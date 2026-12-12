# Xero quote creation history

## Question and method
Can a quote creation timestamp be read from Xero quote history? Official Xero SDK and API documentation reviewed 12 December 2026. No account accessed.

## Findings
Xero documents `GET /Quotes/{QuoteID}/History` in its [accounting SDK](https://xeroapi.github.io/xero-node/accounting/index.html) and its [OpenAPI](https://github.com/XeroAPI/Xero-OpenAPI). History records contain `Changes` and `DateUTC` ([Xero example](https://github.com/XeroAPI/Api.Documentation/blob/master/examples/history-and-notes/json.yml)). Presence, spelling, completeness, and timing of quote creation events are not verified in a Xero organisation. Quote date and last modification are not evidence of creation.

## Decision
Partial: query history only for matching unlinked request references. Link only with exactly one recognisable Created event after request creation; otherwise leave the quote unlinked. Test using mocked provider responses and verify account-specific behaviour in Test. Provider errors prevent a successful sync and do not advance its watermark.
