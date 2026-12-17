import { expect, test } from "@playwright/test";
import { ENTITY_A, JOB_A, VJOB_A, greenLane, signIn } from "./support/green-lane";

for (const width of [320, 390, 768, 1024, 1440]) {
  test(`GL main flow from quote to vWork job to draft invoice at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await greenLane(page, "DIRECTOR");
    let stage: "QUOTED" | "TO_SCHEDULE" | "JOB_CREATED" = "QUOTED";
    let invoiced = false;
    let invoiceSubmitted: unknown;
    const headers = { "Access-Control-Allow-Origin": "*" };
    const summary = () => ({
      id: JOB_A,
      entityId: ENTITY_A,
      entityName: "First entity",
      xeroQuoteId: "00000000-0000-4000-8000-000000000120",
      quoteNumber: "Q-A",
      jobId: stage === "JOB_CREATED" ? "J-A" : undefined,
      ...(stage === "JOB_CREATED" ? { vworkJobId: VJOB_A } : {}),
      customerName: "Customer A",
      xeroQuoteStatus: stage === "QUOTED" ? "SENT" : "ACCEPTED",
      quoteTotal: "115.00",
      currency: "NZD",
      stage,
      stageEnteredAt: "2026-11-19T00:00:00Z",
      daysInStage: 1,
      late: false,
      ...(stage === "JOB_CREATED"
        ? {}
        : { nextAction: stage === "QUOTED" ? "FOLLOW_UP" : "CREATE_JOB" }),
      flags: [],
      attention: [],
      version: { QUOTED: 0, TO_SCHEDULE: 1, JOB_CREATED: 2 }[stage],
    });
    const vworkJob = () => ({
      id: VJOB_A,
      entityId: ENTITY_A,
      entityName: "First entity",
      reference: "J-A",
      customerName: "Customer A",
      vworkStatus: "COMPLETED",
      completedAt: "2026-11-20T00:00:00Z",
      deleted: false,
      quote: {
        workItemId: JOB_A,
        xeroQuoteId: "00000000-0000-4000-8000-000000000120",
        quoteNumber: "Q-A",
        xeroQuoteStatus: "ACCEPTED",
        workflowStage: "JOB_CREATED",
      },
      ...(invoiced
        ? {
            invoice: {
              xeroInvoiceId: "00000000-0000-4000-8000-000000000197",
              number: "INV-001234",
              status: "DRAFT",
              total: "115.00",
            },
          }
        : {}),
      invoicingStatus: invoiced ? "INVOICE_CREATED" : "READY_TO_INVOICE",
      nextAction: invoiced ? "REVIEW_AND_SEND" : "READY_TO_INVOICE",
      historic: false,
      syncedAt: "2026-11-20T01:00:00Z",
      version: invoiced ? 2 : 1,
    });
    await page.route(`**/api/v1/entities/${ENTITY_A}/sync`, async (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      const started = route.request().method() === "POST";
      if (started && stage === "QUOTED") stage = "TO_SCHEDULE";
      await route.fulfill({
        headers,
        json: {
          entityId: ENTITY_A,
          state: started ? "SUCCEEDED" : "IDLE",
          canSync: true,
          ...(started ? { runId: "00000000-0000-4000-8000-000000000130" } : {}),
          steps: [],
        },
      });
    });
    await page.route("**/api/v1/work-items/my-work**", async (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      await route.fulfill({
        headers,
        json: {
          needsAction: stage === "JOB_CREATED" ? [] : [summary()],
          waiting: [],
          needsAttention: [],
          vworkJobs: [],
          generatedAt: "2026-11-19T00:00:00Z",
          truncated: false,
        },
      });
    });
    await page.route(`**/api/v1/entities/${ENTITY_A}/work-items/${JOB_A}**`, async (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      const path = new URL(route.request().url()).pathname;
      if (path.endsWith("/vwork-templates"))
        return route.fulfill({ headers, json: { templates: [{ id: "1", name: "Installation" }] } });
      if (path.endsWith("/job-draft"))
        return route.fulfill({
          headers,
          json: {
            entityId: ENTITY_A,
            itemId: JOB_A,
            version: 1,
            reference: "J-A",
            quoteNumber: "Q-A",
            customer: "Customer A",
            contactPerson: "Alex",
            phone: "+64 02 0012345",
            contactDetails: {
              email: "alex@example.test",
              mobile: "021 0012345",
              billingAddress: "PO Box 001",
              additionalDetails: "Other person: Taylor — taylor@example.test\nDDI: 00999",
            },
            scope: [{ description: "Install", quantity: "1" }],
            templates: [{ templateRef: "mock-template", isDefault: true }],
            defaultTemplate: "mock-template",
            missingFields: ["siteAddress"],
          },
        });
      if (path.endsWith("/vwork-job")) {
        expect(route.request().postDataJSON()).toMatchObject({
          phone: "+64 02 0012345",
          contactDetails: { email: "alex@example.test", mobile: "021 0012345" },
        });
        stage = "JOB_CREATED";
        return route.fulfill({
          headers,
          json: { operationId: "00000000-0000-4000-8000-000000000199", outcome: "CREATED" },
        });
      }
      return route.fulfill({
        headers,
        json: {
          summary: summary(),
          vwork: stage === "JOB_CREATED" ? { jobId: "mock-000001" } : {},
          invoice: {},
          links: {},
          events: [],
          operations: [],
          allowedActions: stage === "TO_SCHEDULE" ? ["CREATE_JOB"] : [],
        },
      });
    });
    await page.route(`**/api/v1/entities/${ENTITY_A}/vwork-jobs**`, async (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      const path = new URL(route.request().url()).pathname;
      if (path.endsWith("/invoice-review"))
        return route.fulfill({
          headers,
          json: {
            jobId: VJOB_A,
            source: "QUOTE",
            billingRequired: false,
            customer: "Customer A",
            reference: "J-A / Q-A",
            quoteNumber: "Q-A",
            lineCount: 1,
            total: "115.00",
            currency: "NZD",
            fingerprint: "a".repeat(64),
          },
        });
      if (path.endsWith("/invoice")) {
        invoiceSubmitted = route.request().postDataJSON();
        invoiced = true;
        return route.fulfill({
          headers,
          json: { operationId: "00000000-0000-4000-8000-000000000198", outcome: "CREATED" },
        });
      }
      if (path.endsWith("/vwork-jobs"))
        return route.fulfill({
          headers,
          json: {
            items: [vworkJob()],
            page: 1,
            pageSize: 25,
            pageCount: 1,
            itemCount: 1,
            generatedAt: "2026-11-20T01:00:00Z",
          },
        });
      return route.fulfill({ headers, json: { job: vworkJob(), notes: [], events: [] } });
    });
    await signIn(page, "mywork");
    await expect(page.getByRole("button", { name: "Follow Up Quote Q-A" })).toBeVisible();
    if (width < 768) await page.getByLabel("Workflow sync details").click();
    await page.getByRole("button", { name: "Sync Workflows" }).click();
    await page.getByRole("button", { name: "Create vWork Job Q-A" }).click();
    await page.getByRole("button", { name: "Create vWork job" }).click();
    await page.getByRole("combobox", { name: "vWork template" }).selectOption("1");
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByLabel("Site address", { exact: true }).fill("Example Street");
    await expect(page.getByLabel("Email address")).toHaveValue("alex@example.test");
    await page.getByText("More contact details", { exact: true }).click();
    await expect(page.getByLabel("Mobile", { exact: true })).toHaveValue("021 0012345");
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    );
    await page.screenshot({ path: `../output/playwright/create-job-${width}.png`, fullPage: true });
    await page.getByRole("button", { name: "Create job", exact: true }).click();
    await expect(
      page.getByText("vWork job created. It is now managed on the vWork jobs page."),
    ).toBeVisible();
    // The quote workflow ends here: it links to the job and offers no invoicing.
    await expect(page.getByRole("button", { name: "Prepare invoice" })).toHaveCount(0);
    await page.getByRole("button", { name: "View in vWork jobs" }).click();
    await expect(page.getByRole("heading", { name: "J-A", level: 1 })).toBeVisible();
    await expect(page.getByText("Xero quote status: ACCEPTED")).toBeVisible();
    await page.getByRole("button", { name: "Create draft invoice" }).click();
    const dialog = page.getByRole("dialog");
    await expect(dialog.getByText("J-A / Q-A")).toBeVisible();
    expect(invoiceSubmitted).toBeUndefined();
    await dialog.getByRole("button", { name: "Create draft invoice" }).click();
    await expect(page.getByText("Draft invoice created in Xero.")).toBeVisible();
    await expect(page.getByText("INV-001234")).toBeVisible();
    expect(invoiceSubmitted).toEqual({ version: 1, fingerprint: "a".repeat(64) });
  });
}
