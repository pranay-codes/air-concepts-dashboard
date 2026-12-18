import { expect, test, type Page } from "@playwright/test";
import { greenLane, signIn, ENTITY_A, STAFF_A } from "./support/green-lane";
import { openDestination } from "./support/workspace-navigation";
import { businessDate, wallInstant } from "../src/scheduling/calendarModel";

/** QP-01 to QP-07: capture quote lines on a visit, then create the draft quote from them. Synthetic API. */
const REQUEST = "00000000-0000-4000-8000-000000000901";
const VISIT = "00000000-0000-4000-8000-000000000902";
const person = { id: STAFF_A, name: "Alex Example", active: true };
const SHOTS = "../docs/images/quote-prep";
const SCOPE = `Supply and install one 7.1 kW high-wall heat pump.

Scope of work:
- Remove and dispose of the existing unit
- Run new refrigerant pipework and condensate drain
- Mount the outdoor unit on wall brackets
- Commission, test and demonstrate to the customer`;

async function serve(page: Page) {
  await greenLane(page);
  const today = businessDate();
  const state = {
    completion: null as Record<string, unknown> | null,
    submitted: null as Record<string, unknown> | null,
  };
  const entry = () => ({
    id: VISIT,
    entityId: ENTITY_A,
    entityName: "First entity",
    kind: "QUOTING",
    jobId: null,
    externalJobId: null,
    customerName: "Kiwi Cafe",
    contactDetails: "021 000",
    siteAddress: "12 Example Street, Auckland 1010",
    description: "No cooling in the dining area",
    notes: "",
    startsAt: wallInstant(`${today}T08:00`),
    endsAt: wallInstant(`${today}T10:00`),
    employeeIds: [STAFF_A],
    responsibleId: STAFF_A,
    status: state.completion ? "AWAITING_QUOTE" : "SCHEDULED",
    quoteItemId: null,
    syncStatus: null,
    syncError: null,
    lastSyncedAt: null,
    externalRef: null,
    version: 0,
    quoteNumber: null,
    xeroQuoteId: null,
    jobStatus: null,
    xeroContactId: null,
    xeroContactName: null,
    serviceRequestId: REQUEST,
    serviceRequestReference: "SR-0001",
    outcome: state.completion ? "QUOTE_NEEDED" : null,
    findings: state.completion?.findings ?? "",
    chargeable: false,
  });
  const preparation = () => ({
    entryId: VISIT,
    visitStartsAt: wallInstant(`${today}T08:00`),
    lines: [
      { description: SCOPE, quantity: 1, unitAmount: 3450 },
      { description: "Electrical isolator and new circuit", quantity: 1, unitAmount: null },
    ],
    version: 0,
  });
  const detail = () => ({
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
    contact: { id: "00000000-0000-4000-8000-000000000903", name: "Kiwi Cafe", xeroUrl: null },
    closeReason: null,
    closingNote: null,
    closedAt: null,
    appointments: [],
    quotes: [],
    jobs: [],
    customerHistory: [],
    draftQuote: {
      canCreate: true,
      blockedReason: null,
      progress: "NONE",
      errorCode: null,
      confirmationRequired: false,
      defaultExpiryDate: "2027-01-01",
      salesTaxRate: 15,
    },
    quotePreparations: [preparation()],
    capabilities: {
      edit: true,
      link: true,
      unlink: true,
      close: true,
      reopen: false,
      createContact: false,
      delete: true,
    },
  });

  await page.route(
    /synthetic-api\.example\.invalid\/api\/v1\/(service-requests|scheduling)(?:[/?].*)?$/,
    async (route) => {
      const request = route.request();
      if (request.method() === "OPTIONS") return route.fallback();
      const path = new URL(request.url()).pathname.replace("/api/v1/", "");
      let result: unknown;
      if (path === "service-requests")
        result = {
          items: [detail().summary],
          page: 1,
          more: false,
          counts: { open: 1, needsMe: 0, unassigned: 0, overdue: 0 },
        };
      else if (path === "service-requests/needs-me")
        result = { items: [], links: [], truncated: false };
      else if (path.endsWith("/timeline")) result = { items: [], truncated: false };
      else if (path.endsWith("/draft-quote")) {
        state.submitted = request.postDataJSON() as Record<string, unknown>;
        result = detail();
      } else if (path.startsWith("service-requests/")) result = detail();
      else if (path === "scheduling/preparation-tasks" || path === "scheduling/assigned")
        result = [];
      else if (path === "scheduling/vwork-templates") result = [];
      else if (path.endsWith("/quote-preparation")) result = preparation();
      else if (path.endsWith("/complete")) {
        state.completion = request.postDataJSON() as Record<string, unknown>;
        result = entry();
      } else if (path === "scheduling")
        result = {
          entries: [entry()],
          employees: [person],
          truncated: false,
          serviceManagerEntityIds: [],
        };
      else result = entry();
      await route.fulfill({ headers: { "Access-Control-Allow-Origin": "*" }, json: result });
    },
  );
  await signIn(page, "mywork");
  return state;
}

const noSidewaysScroll = async (page: Page) =>
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);

const sizes = [
  ["desktop", 1440, 900],
  ["tablet", 820, 1180],
  ["mobile", 390, 844],
] as const;

for (const [name, width, height] of sizes) {
  test(`QP-02 quote details are captured when completing a visit (${name})`, async ({ page }) => {
    await page.setViewportSize({ width, height });
    const state = await serve(page);
    await openDestination(page, "Scheduling");
    await page.locator(".schedule-event").first().click();
    await page.getByRole("button", { name: "Open details", exact: true }).click();
    await page.getByRole("radio", { name: "Quote needed", exact: true }).check();
    await page.getByLabel("What did you find?").fill("Compressor failed");
    await page.getByRole("button", { name: "Add line" }).click();
    const description = page.getByRole("textbox", { name: /^Description/ });
    await description.fill(SCOPE);
    // The box grows with its text instead of hiding it.
    expect(await description.evaluate((el) => el.scrollHeight <= el.clientHeight + 2)).toBe(true);
    await noSidewaysScroll(page);
    await page.getByRole("region", { name: "Quote details" }).scrollIntoViewIfNeeded();
    await page.screenshot({ path: `${SHOTS}/visit-${name}.png` });
    await page.getByRole("button", { name: "Mark visit complete" }).click();
    await expect
      .poll(() => state.completion?.quoteLines)
      .toEqual([{ description: SCOPE, quantity: 1, unitAmount: null }]);
  });

  test(`QP-03 the draft quote is prefilled from the visit (${name})`, async ({ page }) => {
    await page.setViewportSize({ width, height });
    const state = await serve(page);
    await openDestination(page, "Requests");
    await page
      .getByRole("button", { name: /SR-0001/ })
      .first()
      .click();
    await expect(page.getByRole("heading", { name: "Quote details", exact: true })).toBeVisible();
    await page.screenshot({ path: `${SHOTS}/request-${name}.png`, fullPage: true });
    await page.getByRole("button", { name: "Create draft quote" }).click();
    const dialog = page.getByRole("dialog");
    await expect(dialog.getByRole("textbox", { name: /^Description \(line 1\)/ })).toHaveValue(
      SCOPE,
    );
    await expect(dialog.getByText(/1 line needs/)).toBeVisible();
    await noSidewaysScroll(page);
    await page.screenshot({ path: `${SHOTS}/draft-quote-${name}.png` });
    await dialog.getByRole("textbox", { name: /^Unit price excl\. GST \(line 2\)/ }).fill("420");
    await dialog.getByRole("button", { name: "Create draft quote" }).click();
    await expect.poll(() => state.submitted?.preparationEntryIds).toEqual([VISIT]);
  });
}
