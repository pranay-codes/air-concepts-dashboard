import { expect, test, type Page } from "@playwright/test";
import { greenLane, signIn, ENTITY_A, JOB_A, STAFF_A } from "./support/green-lane";
import { openDestination } from "./support/workspace-navigation";

/** QV-01 to QV-04: a short summary on the request; the quote is read and edited on its page. Synthetic API. */
const REQUEST = "00000000-0000-4000-8000-000000000901";
const person = { id: STAFF_A, name: "Alex Example", active: true };
const SHOTS = "../docs/images/quote-view";
const SCOPE = `Supply and install one 7.1 kW high-wall heat pump.

Scope of work:
- Remove and dispose of the existing unit
- Run new refrigerant pipework and condensate drain
- Commission, test and demonstrate to the customer`;

async function serve(page: Page) {
  await greenLane(page);
  const state = { saved: null as { lines: { description: string }[] } | null };
  const detail = {
    summary: {
      id: REQUEST,
      entityId: ENTITY_A,
      entityName: "First entity",
      reference: "SR-0001",
      customerName: "Kiwi Cafe",
      siteAddress: "12 Example Street, Auckland 1010",
      issueDescription: "No cooling in the dining area",
      status: "AWAITING_QUOTE",
      nextAction: "PREPARE_QUOTE",
      owner: person,
      actionOwner: person,
      flags: [],
      otherQuotes: 0,
      otherJobs: 0,
      statusEnteredAt: "2026-12-11T00:00:00Z",
      daysInStatus: 0,
      createdAt: "2026-12-11T00:00:00Z",
      version: 1,
    },
    contactDetails: "Mobile: 021 000",
    contactFields: { name: "", phone: "", mobile: "021 000", email: "" },
    notes: "",
    source: "PHONE",
    equipmentNote: "",
    preferredDate: null,
    contact: null,
    closeReason: null,
    closingNote: null,
    closedAt: null,
    appointments: [],
    quotes: [
      {
        id: JOB_A,
        quoteNumber: "QU-0064",
        xeroStatus: "DRAFT",
        stage: "QUOTED",
        expiryDate: "2027-01-01",
        expired: false,
        followUpDate: null,
        owner: person,
        total: "4450.50",
        currency: "NZD",
        xeroUrl: "https://go.xero.com/app/quotes/edit/x1",
        removed: false,
        archived: false,
      },
    ],
    jobs: [],
    customerHistory: [],
    capabilities: {
      edit: true,
      link: true,
      unlink: true,
      close: true,
      reopen: false,
      createContact: false,
      delete: true,
    },
  };
  let document = {
    itemId: JOB_A,
    number: "QU-0064",
    status: "DRAFT",
    customerName: "Kiwi Cafe",
    billingAddress: "PO Box 100, Auckland 1140",
    streetAddress: "",
    siteAddress: "12 Example Street, Auckland 1010",
    addressesUnavailable: false,
    date: "2026-12-18",
    expiryDate: "2027-01-01",
    appointments: [],
    currency: "NZD",
    lineAmountTypes: "EXCLUSIVE",
    lines: [
      { lineItemId: "l1", description: SCOPE, quantity: 1, unitAmount: 3450, lineAmount: 3450 },
      {
        lineItemId: "l2",
        description: "Electrical isolator and new circuit",
        quantity: 1,
        unitAmount: 420,
        lineAmount: 420,
      },
    ],
    subTotal: 3870,
    totalTax: 580.5,
    total: 4450.5,
    revision: "2026-12-18T00:00:00Z",
    editable: true,
    visits: [],
  };

  const workItem = {
    summary: {
      id: JOB_A,
      entityId: ENTITY_A,
      entityName: "First entity",
      xeroQuoteId: "00000000-0000-4000-8000-000000000120",
      quoteNumber: "QU-0064",
      customerName: "Kiwi Cafe",
      xeroQuoteStatus: "DRAFT",
      quoteTotal: "4450.50",
      currency: "NZD",
      stage: "QUOTED",
      stageEnteredAt: "2026-12-18T00:00:00Z",
      daysInStage: 0,
      late: false,
      nextAction: "FOLLOW_UP",
      flags: [],
      attention: [],
      version: 0,
    },
    notes: "",
    vwork: {},
    invoice: {},
    links: {},
    events: [],
    operations: [],
    allowedActions: ["EDIT_NOTES"],
  };

  await page.route(
    /synthetic-api\.example\.invalid\/api\/v1\/(service-requests(?:[/?].*)?|.*\/quote-document)$/,
    async (route) => {
      const request = route.request();
      if (request.method() === "OPTIONS") return route.fallback();
      const path = new URL(request.url()).pathname.replace("/api/v1/", "");
      let result: unknown;
      if (path.endsWith("/quote-document")) {
        if (request.method() === "PUT") {
          state.saved = request.postDataJSON() as typeof state.saved;
          document = { ...document, revision: "2026-12-19T00:00:00Z" };
        }
        result = document;
      } else if (path === "service-requests")
        result = {
          items: [detail.summary],
          page: 1,
          more: false,
          counts: { open: 1, needsMe: 0, unassigned: 0, overdue: 0 },
        };
      else if (path === "service-requests/record-link")
        result = {
          recordId: JOB_A,
          externalId: "00000000-0000-4000-8000-000000000120",
          type: "QUOTE",
          requestId: REQUEST,
          reference: "SR-0001",
          customerName: "Kiwi Cafe",
          canLink: true,
        };
      else if (path === "service-requests/needs-me")
        result = { items: [], links: [], truncated: false };
      else if (path.endsWith("/timeline")) result = { items: [], truncated: false };
      else result = detail;
      await route.fulfill({ headers: { "Access-Control-Allow-Origin": "*" }, json: result });
    },
  );
  await page.route(/synthetic-api\.example\.invalid\/api\/v1\/staff$/, async (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    await route.fulfill({
      headers: { "Access-Control-Allow-Origin": "*" },
      json: [{ id: STAFF_A, displayName: "Alex Example" }],
    });
  });
  // The quote page's own record, matching the quote being shown.
  await page.route(
    new RegExp(
      `synthetic-api\\.example\\.invalid/api/v1/entities/${ENTITY_A}/work-items/${JOB_A}$`,
    ),
    async (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      await route.fulfill({
        headers: { "Access-Control-Allow-Origin": "*" },
        json: workItem,
      });
    },
  );
  await signIn(page, "mywork");
  return state;
}

const noSidewaysScroll = async (page: Page) =>
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);

for (const [name, width, height] of [
  ["desktop", 1440, 900],
  ["tablet", 820, 1180],
  ["mobile", 390, 844],
] as const) {
  test(`QV-01 to QV-04 summary, view and edit a draft quote (${name})`, async ({ page }) => {
    await page.setViewportSize({ width, height });
    const state = await serve(page);
    await openDestination(page, "Requests");
    await page
      .getByRole("button", { name: /SR-0001/ })
      .first()
      .click();
    await expect(page.getByRole("button", { name: "Edit quote QU-0064" })).toBeVisible();
    await expect(page.getByText("Supply and install")).toHaveCount(0);
    await noSidewaysScroll(page);
    await page.screenshot({ path: `${SHOTS}/request-${name}.png`, fullPage: true });

    await page.getByRole("button", { name: "View quote QU-0064" }).click();
    await expect(page.getByText(/Scope of work/)).toBeVisible();
    await expect(page.getByRole("textbox", { name: /^Description/ })).toHaveCount(0);
    await noSidewaysScroll(page);
    await page.screenshot({ path: `${SHOTS}/quote-${name}.png`, fullPage: true });

    await page.getByRole("button", { name: "Edit quote", exact: true }).click();
    await page
      .getByRole("textbox", { name: /^Description \(line 2\)/ })
      .fill("Isolator and new circuit");
    await noSidewaysScroll(page);
    await page.screenshot({ path: `${SHOTS}/quote-edit-${name}.png`, fullPage: true });
    await page.getByRole("button", { name: "Save quote" }).click();
    await expect.poll(() => state.saved?.lines[1]?.description).toBe("Isolator and new circuit");
  });
}
