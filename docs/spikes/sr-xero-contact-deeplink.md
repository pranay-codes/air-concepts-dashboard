# Spike: can the dashboard link to a Xero contact, or to a new quote for them?

## Question
- What URL opens a contact in a named Xero organisation, and is there a URL that starts a new quote for that contact?

## Method
- Documentation only, 11 December 2026: one web search, Xero's own `xero-mcp-server` source, and the developer deep-link page. No Xero account was used.

## Findings
Confirmed from Xero's repository `XeroAPI/xero-mcp-server`, `src/consts/deeplinks.ts`:
- Contact: `https://go.xero.com/app/{orgShortCode}/contacts/contact/{contactId}`
- Quote, **view only**: `https://go.xero.com/app/{orgShortCode}/quotes/view/{quoteId}`
- The file has no URL that creates any record.
- The OpenAPI `Organisation.ShortCode` is "A unique identifier for the organisation".

Not confirmed:
- A URL that starts a new quote. None was found. The developer deep-link page renders in JavaScript and returned only its title.
- That either URL opens correctly for the client's organisations. **Unverified.**
- The exact character set of a short code.

## Decision
- Partial. Ship the contact link only; do not guess a new-quote URL.
- A Director types the organisation short code in per entity. The server accepts an optional leading `!` followed by letters, digits, `_` or `-` (at most 32 characters), so nothing can alter the URL's host or path. Reading it from the Organisation endpoint is deferred because it needs another scope.
- To verify: enter a short code, open "Open in Xero" on a request with a linked contact, and confirm the right organisation and contact appear.

## Date
- 2026-12-11

## Evidence
- https://raw.githubusercontent.com/XeroAPI/xero-mcp-server/main/src/consts/deeplinks.ts (read 11 December 2026)
- https://developer.xero.com/documentation/guides/how-to-guides/deep-link-xero/ (11 December 2026: title only)
