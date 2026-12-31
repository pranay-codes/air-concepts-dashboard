import { openDestination } from "./support/workspace-navigation";
import { expect, test, type Page } from "@playwright/test";
import { greenLane, signIn, ENTITY_A, STAFF_A } from "./support/green-lane";

/**
 * Walks a service request through the UI against a synthetic API (SR-FR-01, 06, 08, 12..14, 20, 23, 29).
 * The synthetic API moves the status by hand: derivation itself is covered by the backend tests.
 */
const VISIT = "00000000-0000-4000-8000-000000000601";
const QUOTE = "00000000-0000-4000-8000-000000000602";
const JOB = "00000000-0000-4000-8000-000000000603";
const person = { id: STAFF_A, name: "Alex Example", active: true };

async function serve(page: Page) {
  await greenLane(page);
  const state = {
    request: null as Record<string, unknown> | null,
    status: "NEW",
    action: "ARRANGE_ASSESSMENT",
    visit: null as Record<string, unknown> | null,
    quotes: [] as Record<string, unknown>[],
    jobs: [] as Record<string, unknown>[],
    completion: null as Record<string, unknown> | null,
    version: 0,
    draftQuote: null as Record<string, unknown> | null,
    submitted: null as Record<string, unknown> | null,
  };
  const summary = () => ({
    id: state.request!.id,
    entityId: ENTITY_A,
    entityName: "First entity",
    reference: "SR-0001",
    customerName: state.request!.customerName,
    siteAddress: state.request!.siteAddress,
    issueDescription: state.request!.issueDescription,
    status: state.status,
    nextAction: state.action,
    owner: person,
    actionOwner: person,
    flags: [],
    otherQuotes: 0,
    otherJobs: 0,
    statusEnteredAt: "2026-12-11T00:00:00Z",
    daysInStatus: 0,
    createdAt: "2026-12-11T00:00:00Z",
    version: state.version,
  });
  const detail = () => ({
    summary: summary(),
    // The real API builds this summary from the separate fields.
    contactDetails: `Mobile: ${(state.request!.contactFields as { mobile: string }).mobile}`,
    contactFields: state.request!.contactFields,
    notes: "",
    source: "PHONE",
    equipmentNote: "",
    preferredDate: null,
    contact: state.draftQuote
      ? { id: "00000000-0000-4000-8000-000000000604", name: "Kiwi Cafe", xeroUrl: null }
      : null,
    closeReason: null,
    closingNote: null,
    closedAt: null,
    appointments: state.visit
      ? [
          {
            id: VISIT,
            kind: "QUOTING",
            status: state.visit.status,
            startsAt: state.visit.startsAt,
            endsAt: state.visit.endsAt,
            responsible: person,
            employeeNames: [person.name],
            outcome: state.completion?.outcome ?? null,
            findings: state.completion?.findings ?? null,
            chargeable: false,
            quoteItemId: null,
            jobId: null,
            syncStatus: null,
          },
        ]
      : [],
    quotes: state.quotes,
    jobs: state.jobs,
    customerHistory: [],
    draftQuote: state.draftQuote,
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
      const url = new URL(request.url());
      const path = url.pathname.replace("/api/v1/", "");
      const method = request.method();
      const body = () => request.postDataJSON() as Record<string, unknown>;
      let result: unknown;
      if (path === "service-requests")
        result = {
          items: state.request ? [summary()] : [],
          page: 1,
          more: false,
          counts: { open: state.request ? 1 : 0, needsMe: 0, unassigned: 0, overdue: 0 },
        };
      else if (path === "service-requests/needs-me")
        result = { items: state.request ? [summary()] : [], links: [], truncated: false };
      else if (path === "service-requests/settings")
        result = {
          entityId: ENTITY_A,
          overdueWorkingDays: 3,
          xeroShortCode: null,
          canCreate: true,
          canManage: true,
          staff: [person],
          serviceManagerId: STAFF_A,
          quoteExpiryDays: 14,
        };
      else if (path === "service-requests/duplicates") result = [];
      else if (path === "service-requests/addresses")
        result = [
          "1 Queen Street, Auckland Central, Auckland",
          "1 Queen Street, Northcote Point, Auckland",
        ];
      else if (path === "service-requests/record-link")
        result = { recordId: "none", type: "QUOTE", requestId: null, canLink: false };
      else if (path === "service-requests/choices") {
        const type = url.searchParams.get("type");
        result = {
          items:
            type === "QUOTE"
              ? [{ id: QUOTE, label: "QU-0023", customerName: "Kiwi Cafe", detail: "Sent" }]
              : [{ id: JOB, label: "JOB-104", customerName: "Kiwi Cafe", detail: "Assigned" }],
          more: false,
        };
      } else if (path === "service-requests/workload")
        result = {
          generatedAt: "2026-12-11T00:00:00Z",
          byStatus: state.request ? [{ status: state.status, count: 1 }] : [],
          open: state.request ? 1 : 0,
          unassigned: 0,
          overdue: 1,
          truncated: false,
          people: state.request
            ? [
                {
                  person,
                  requests: 1,
                  quotes: 0,
                  jobs: 0,
                  invoices: 1,
                  overdue: 1,
                  tasks: [
                    {
                      kind: "REQUEST",
                      id: state.request.id,
                      entityId: ENTITY_A,
                      entityName: "First entity",
                      label: "SR-0001",
                      customerName: "Kiwi Cafe",
                      action: state.action,
                      ageDays: 1,
                      overdue: false,
                      requestId: state.request.id,
                      requestReference: "SR-0001",
                      externalId: null,
                    },
                    {
                      kind: "INVOICE",
                      id: JOB,
                      entityId: ENTITY_A,
                      entityName: "First entity",
                      label: "INV-7",
                      customerName: "Another customer",
                      action: "CREATE_INVOICE",
                      ageDays: 9,
                      overdue: true,
                      requestId: null,
                      requestReference: null,
                      externalId: "8001",
                    },
                  ],
                },
              ]
            : [],
        };
      else if (path.endsWith("/timeline")) result = { items: [], truncated: false };
      else if (path.endsWith("/draft-quote")) {
        state.submitted = body();
        state.version += 1;
        state.status = "AWAITING_QUOTE";
        state.action = "PREPARE_QUOTE";
        state.draftQuote = { ...state.draftQuote!, canCreate: false, progress: "NONE" };
        state.quotes = [
          {
            id: QUOTE,
            quoteNumber: "QU-0024",
            xeroStatus: "DRAFT",
            stage: "QUOTED",
            expiryDate: state.submitted.expiryDate,
            expired: false,
            followUpDate: null,
            owner: person,
            total: "2875.00",
            currency: "NZD",
            xeroUrl: null,
            removed: false,
            archived: false,
            vworkJobIssue: null,
          },
        ];
        result = detail();
      } else if (path.endsWith("/links")) {
        state.version += 1;
        if (body().type === "QUOTE") {
          state.status = "QUOTE_OUT";
          state.action = "FOLLOW_UP_QUOTE";
          state.quotes = [
            {
              id: QUOTE,
              quoteNumber: "QU-0023",
              xeroStatus: "SENT",
              stage: "QUOTED",
              expiryDate: "2026-12-31",
              expired: false,
              followUpDate: "2026-12-15",
              owner: person,
              total: "1200.00",
              currency: "NZD",
              xeroUrl: null,
            },
          ];
        } else {
          state.status = "INVOICED";
          state.action = "AWAIT_PAYMENT";
          state.jobs = [
            {
              id: JOB,
              vworkJobId: "8001",
              reference: "JOB-104",
              vworkStatus: "COMPLETED",
              invoicingStatus: "INVOICED",
              scheduled: true,
              workerName: person.name,
              invoiceNumber: "INV-0104",
              invoiceStatus: "AUTHORISED",
            },
          ];
        }
        result = detail();
      } else if (path.endsWith("/deletion")) {
        result = { reference: "SR-0001", version: 0, deletable: true, blockers: [] };
      } else if (path.startsWith("service-requests/") && method === "DELETE") {
        state.request = null;
        return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*" } });
      } else if (path.startsWith("service-requests/")) {
        if (method === "PUT") state.request = { ...body(), id: path.split("/")[1] };
        result = detail();
      } else if (path === "scheduling/preparation-tasks" || path === "scheduling/assigned")
        result = [];
      else if (path === "scheduling/contacts") result = [];
      else if (path === "scheduling/choices") result = { items: [], page: 1, more: false };
      else if (path === "scheduling")
        result = {
          entries: state.visit ? [state.visit] : [],
          employees: [person],
          truncated: false,
          serviceManagerEntityIds: [],
        };
      else if (path.endsWith("/complete")) {
        state.completion = body();
        state.visit = { ...state.visit!, status: "AWAITING_QUOTE", version: 1 };
        state.status = "AWAITING_QUOTE";
        state.action = "PREPARE_QUOTE";
        result = state.visit;
      } else if (method === "PUT") {
        const draft = body();
        state.visit = {
          ...draft,
          id: VISIT,
          entityName: "First entity",
          status: "SCHEDULED",
          quoteItemId: null,
          syncStatus: null,
          syncError: null,
          lastSyncedAt: null,
          externalRef: null,
          version: 0,
          quoteNumber: null,
          xeroQuoteId: null,
          jobStatus: null,
          externalJobId: null,
          xeroContactName: null,
          serviceRequestReference: "SR-0001",
        };
        state.status = "ASSESSMENT_SCHEDULED";
        state.action = "COMPLETE_VISIT";
        result = { saved: true, entry: state.visit, conflicts: [], acknowledgement: null };
      } else result = state.visit;
      await route.fulfill({ headers: { "Access-Control-Allow-Origin": "*" }, json: result });
    },
  );
  return state;
}

/** The page must not scroll sideways, and every visible control needs a usable target. */
async function checkLayout(page: Page, label: string) {
  expect(
    await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
    `${label}: no sideways scrolling`,
  ).toBe(true);
  const small = await page
    .locator("main button, [role=dialog] button, [role=dialog] select")
    .filter({ visible: true })
    .evaluateAll((elements) =>
      elements
        .map((element) => {
          const box = element.getBoundingClientRect();
          return { name: element.textContent?.trim(), height: box.height, width: box.width };
        })
        .filter((box) => box.height < 24 || box.width < 24),
    );
  expect(small, `${label}: targets at least 24px (WCAG 2.2 AA)`).toEqual([]);
  const unnamed = await page
    .locator("input, select, textarea")
    .filter({ visible: true })
    .evaluateAll(
      (elements) =>
        elements.filter((element) => {
          const control = element as HTMLInputElement;
          return !control.labels?.length && !control.getAttribute("aria-label");
        }).length,
    );
  expect(unnamed, `${label}: every field is labelled`).toBe(0);
}

async function shot(page: Page, name: string) {
  await page.screenshot({
    path: `../output/playwright/service-requests/${name}.png`,
    fullPage: true,
  });
}

async function createRequest(page: Page) {
  await openDestination(page, "Requests");
  await page.getByRole("button", { name: "New Request" }).click();
  const form = page.getByRole("dialog");
  await form.getByLabel("Customer name").fill("Kiwi Cafe");
  await form.getByLabel("Mobile").fill("021 000 000");
  await form.getByLabel("Site address", { exact: true }).fill("1 Queen Street, Auckland");
  await form.getByLabel("Reported issue").fill("Heat pump is not cooling");
  return form;
}

test("a request goes from first call to invoice, and shows in the Director's workload", async ({
  page,
}) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  const state = await serve(page);
  await signIn(page, "mywork");
  await openDestination(page, "Requests");
  await expect(page.getByText("No open requests.")).toBeVisible();

  const form = await createRequest(page);
  await checkLayout(page, "new request form");
  await shot(page, "01-new-request");
  await form.getByRole("button", { name: "Create request" }).click();
  const heading = page.getByRole("heading", { level: 1, name: /SR-0001 · Kiwi Cafe/ });
  await expect(heading).toBeVisible();
  await expect(page.getByText("Book a visit or job")).toBeVisible();

  await page.getByRole("button", { name: "Book a visit or job" }).click();
  const drawer = page.getByRole("dialog");
  await expect(drawer.getByText("For service request SR-0001.")).toBeVisible();
  const details = drawer.getByRole("region", { name: "Details" });
  await expect(details).toContainText("Kiwi Cafe");
  await expect(details).toContainText("Correct these on the service request.");
  await expect(drawer.getByLabel("Site address")).toHaveCount(0);
  await expect(drawer.getByRole("checkbox", { name: /Alex Example/ })).toBeChecked();
  await shot(page, "02-book-visit");
  await drawer.getByRole("button", { name: "Save schedule" }).click();
  await expect(drawer).toBeHidden();
  expect(state.visit?.serviceRequestId).toBe(state.request?.id);

  await openDestination(page, "Requests");
  await page.getByRole("link", { name: "Open SR-0001" }).click();
  await page.getByRole("link", { name: /Open appointment/ }).click();
  const visit = page.getByRole("dialog", { name: "Schedule details" });
  await visit.getByRole("button", { name: "Complete visit" }).click();
  await expect(visit.getByRole("alert")).toContainText("Choose the visit outcome.");
  await visit.getByRole("radio", { name: "Quote needed", exact: true }).check();
  await visit.getByLabel("What did you find?").fill("Compressor has failed");
  await shot(page, "03-visit-outcome");
  await visit.getByRole("button", { name: "Complete visit" }).click();
  await page
    .getByRole("dialog", { name: "Complete this visit?" })
    .getByRole("button", { name: "Confirm completion" })
    .click();
  await expect(visit).toBeHidden();
  expect(state.completion).toMatchObject({ outcome: "QUOTE_NEEDED" });

  await openDestination(page, "Requests");
  await page.getByRole("link", { name: "Open SR-0001" }).click();
  await expect(page.getByText("Prepare and send the quote")).toBeVisible();
  for (const [type, record] of [
    ["QUOTE", /QU-0023/],
    ["JOB", /JOB-104/],
  ] as const) {
    await page.getByRole("button", { name: "Link a record" }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel("Record type").selectOption(type);
    await dialog.getByRole("radio", { name: record }).check();
    await checkLayout(page, "link a record");
    await shot(page, `link-${type.toLowerCase()}`);
    await dialog.getByRole("button", { name: "Link record" }).click();
    await expect(dialog).toBeHidden();
  }
  const jobsSection = page.getByRole("region", { name: "Jobs and invoices" });
  await expect(jobsSection.getByText(/Invoice\s+INV-0104/)).toBeVisible();
  await expect(jobsSection.getByText("Authorised", { exact: true })).toBeVisible();
  await expect(page.getByText("Waiting for payment")).toBeVisible();
  await checkLayout(page, "request detail");
  await shot(page, "04-detail-invoiced");

  await openDestination(page, "Overview");
  await expect(page.getByRole("heading", { name: "Open work by person" })).toBeVisible();
  await page.getByRole("button", { name: "Show tasks for Alex Example" }).click();
  await checkLayout(page, "workload panel");
  await shot(page, "05-workload");
  await page.getByRole("link", { name: /Request SR-0001/ }).click();
  await expect(heading).toBeVisible();
});

for (const width of [320, 390, 768, 1024]) {
  test(`request screens reflow and stay usable at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 800 });
    await serve(page);
    await signIn(page, "mywork");
    const form = await createRequest(page);
    await checkLayout(page, `form ${width}`);
    await shot(page, `w${width}-form`);
    await form.getByRole("button", { name: "Create request" }).click();
    await expect(page.getByRole("heading", { level: 1, name: /SR-0001/ })).toBeVisible();
    await checkLayout(page, `detail ${width}`);
    if (width < 768) {
      await expect(page.getByRole("button", { name: "Book a visit or job" })).toBeVisible();
      const more = page.getByText("More actions", { exact: true });
      await more.click();
      await expect(page.getByRole("button", { name: "Edit request" })).toBeVisible();
      await page.keyboard.press("Escape");
      await expect(more).toBeFocused();
      await expect(page.getByRole("button", { name: "Edit request" })).toBeHidden();
    }
    await shot(page, `w${width}-detail`);
    await page.getByRole("button", { name: "← Back to requests" }).click();
    await expect(page.getByRole("link", { name: "Open SR-0001" })).toBeVisible();
    await checkLayout(page, `list ${width}`);
    await shot(page, `w${width}-list`);
    await openDestination(page, "Overview");
    await page.getByRole("button", { name: "Show tasks for Alex Example" }).click();
    await checkLayout(page, `workload ${width}`);
    await shot(page, `w${width}-workload`);
  });
}

for (const width of [320, 1280]) {
  test(`DEF-010 a request is deleted after confirmation at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 800 });
    await serve(page);
    await signIn(page, "mywork");
    const form = await createRequest(page);
    await form.getByRole("button", { name: "Create request" }).click();
    await page.getByRole("button", { name: "← Back to requests" }).click();
    await checkLayout(page, `list ${width}`);
    await shot(page, `w${width}-delete-list`);
    await page.getByRole("button", { name: "Delete SR-0001" }).click();
    const dialog = page.getByRole("dialog", { name: "Delete SR-0001" });
    await expect(dialog.getByRole("button", { name: "Delete request" })).toBeVisible();
    await checkLayout(page, `delete dialog ${width}`);
    await shot(page, `w${width}-delete-dialog`);
    await dialog.getByRole("button", { name: "Delete request" }).click();
    await expect(page.getByText("SR-0001 deleted.")).toBeVisible();
    await expect(page.getByRole("link", { name: "Open SR-0001" })).toHaveCount(0);
  });
}

test("SR-ADDR-01 SR-COLS-01 a suggested address is chosen and the records sit side by side", async ({
  page,
}) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await serve(page);
  await signIn(page, "mywork");
  const form = await createRequest(page);
  const site = form.getByLabel("Site address", { exact: true });
  await site.click();
  await expect(form.getByRole("listbox").getByRole("option")).toHaveCount(2);
  await shot(page, "10-address-suggestions");
  await site.press("ArrowDown");
  await site.press("Enter");
  await expect(site).toHaveValue("1 Queen Street, Auckland Central, Auckland");
  await form.getByRole("button", { name: "Create request" }).click();
  await expect(page.getByRole("heading", { level: 1, name: /SR-0001/ })).toBeVisible();

  const tops = () =>
    Promise.all(
      ["Appointments", "Quotes", "Jobs and invoices"].map(
        async (name) => (await page.getByRole("region", { name, exact: true }).boundingBox())!.y,
      ),
    );
  for (const [width, rows] of [
    [1440, 1],
    [1280, 1],
    [390, 3],
    [320, 3],
  ] as const) {
    await page.setViewportSize({ width, height: 850 });
    await expect.poll(async () => new Set(await tops()).size, `rows at ${width}px`).toBe(rows);
    await checkLayout(page, `request records at ${width}px`);
    await shot(page, `11-request-records-${width}`);
  }
});

test("the request form works from the keyboard and returns focus when closed", async ({ page }) => {
  await serve(page);
  await signIn(page, "mywork");
  await openDestination(page, "Requests");
  const opener = page.getByRole("button", { name: "New Request" });
  await opener.focus();
  await page.keyboard.press("Enter");
  const form = page.getByRole("dialog");
  await expect(form).toBeVisible();
  for (let step = 0; step < 20; step++) {
    await page.keyboard.press("Tab");
    expect(await form.evaluate((element) => element.contains(document.activeElement))).toBe(true);
  }
  await page.keyboard.press("Escape");
  await expect(form).toBeHidden();
  await expect(opener).toBeFocused();
});

for (const height of [720, 600, 480]) {
  test(`the navigation keeps Sign out reachable on a ${height}px tall screen`, async ({ page }) => {
    await page.setViewportSize({ width: 1280, height });
    await serve(page);
    await signIn(page, "mywork");
    const signOut = page.getByRole("button", { name: "Sign out", exact: true });
    await signOut.scrollIntoViewIfNeeded();
    await expect(signOut).toBeInViewport({ ratio: 1 });
    await signOut.click();
    await expect(page.getByLabel("Email", { exact: true })).toBeVisible();
  });
}

for (const [label, width, height] of [
  ["desktop", 1280, 900],
  ["mobile", 375, 812],
] as const) {
  test(`DEF-096 creates a draft quote from a request with no appointment (${label})`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height });
    const state = await serve(page);
    state.draftQuote = {
      canCreate: true,
      blockedReason: null,
      progress: "NONE",
      errorCode: null,
      confirmationRequired: false,
      defaultExpiryDate: "2027-01-01",
    };
    await signIn(page);
    const form = await createRequest(page);
    await form.getByRole("button", { name: "Create request" }).click();
    await expect(page.getByRole("heading", { level: 1, name: /SR-0001/ })).toBeVisible();

    const open = page.getByRole("button", { name: "Create draft quote" });
    await checkLayout(page, `request ${label}`);
    await shot(page, `def096-request-${label}`);
    await open.click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel(/^Description/).fill("Supply and install 6 kW heat pump");
    await dialog.getByLabel(/^Quantity/).fill("1");
    await dialog.getByLabel(/^Unit price/).fill("2500");
    await checkLayout(page, `draft quote dialog ${label}`);
    await page.screenshot({
      path: `../output/playwright/service-requests/def096-dialog-${label}.png`,
    });
    await dialog.getByRole("button", { name: "Create draft quote" }).click();
    await expect(page.getByText("Draft quote created in Xero.")).toBeVisible();
    await expect(page.getByRole("link", { name: "Open quote QU-0024" })).toBeVisible();
    await expect(open).toHaveCount(0);
    expect(state.submitted).toMatchObject({
      expiryDate: "2027-01-01",
      lines: [{ description: "Supply and install 6 kW heat pump", quantity: 1, unitAmount: 2500 }],
      confirmNoQuoteInXero: false,
    });
    await shot(page, `def096-created-${label}`);
  });
}

for (const width of [1440, 768, 375]) {
  test(`SR-ACTION global and empty-state creation at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 850 });
    await serve(page);
    await signIn(page, "mywork");
    const global = page.getByRole("button", { name: "New Request" });
    await expect(global).toBeVisible();
    await shot(page, `w${width}-global-new-request`);
    await global.click();
    const form = page.getByRole("dialog", { name: "New service request" });
    await expect(form).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(form).toBeHidden();
    await expect(page.getByRole("button", { name: "New Request" })).toHaveCount(1);
    await expect(page.getByRole("button", { name: "New Request" })).toBeFocused();
    await checkLayout(page, `request action ${width}`);
    await shot(page, `w${width}-empty-new-request`);
  });
}
