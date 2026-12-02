import { expect, test, type Page } from "@playwright/test";
import { ENTITY_A, greenLane, signIn } from "./support/green-lane";

const rows = Array.from({ length: 12 }, (_, index) => ({
  id: String(9000 + index),
  entityId: ENTITY_A,
  entityName: "First entity",
  reference: `JOB-${9000 + index}`,
  customerName: "Harbour View Body Corporate and Property Management Limited",
  description: "Quarterly heat pump service across every apartment in the building",
  vworkStatus: "COMPLETED",
  scheduledStart: "2026-11-18T01:00:00Z",
  completedAt: "2026-11-20T01:00:00Z",
  deleted: false,
  invoicingStatus: index % 3 === 0 ? "INVOICE_CREATED" : "READY_TO_INVOICE",
  nextAction: index % 3 === 0 ? "REVIEW_AND_SEND" : "READY_TO_INVOICE",
  historic: false,
  syncedAt: "2026-11-25T00:00:00Z",
  version: 1,
}));

async function open(page: Page, width: number) {
  await page.setViewportSize({ width, height: 800 });
  await greenLane(page);
  await page.route(
    /synthetic-api\.example\.invalid\/api\/v1\/entities\/[^/]+\/vwork-jobs(\?.*)?$/,
    async (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      await route.fulfill({
        headers: { "Access-Control-Allow-Origin": "*" },
        json: {
          items: rows,
          page: 1,
          pageSize: 25,
          pageCount: 1,
          itemCount: rows.length,
          generatedAt: "2026-11-25T00:00:00Z",
        },
      });
    },
  );
  await signIn(page, "mywork");
  await page
    .getByRole("navigation", { name: "Main navigation" })
    .getByRole("button", { name: "vWork jobs", exact: true })
    .click();
  await expect(
    page.getByRole("heading", { level: 1, name: "vWork jobs", exact: true }),
  ).toBeVisible();
  await expect(page.getByText("12 jobs found")).toBeVisible();
}

for (const width of [320, 390, 768, 1024, 1440]) {
  test(`GL-VJ-03 vWork jobs reflows at ${width}px without page overflow`, async ({ page }) => {
    await open(page, width);
    if (width < 768) {
      await expect(page.getByRole("list", { name: "vWork jobs", exact: true })).toBeVisible();
      await expect(page.getByRole("table")).toHaveCount(0);
    } else await expect(page.getByRole("region", { name: "vWork jobs table" })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    );
  });
}

test("GL-VJ-06 selects every job on the page and asks before marking them", async ({ page }) => {
  await open(page, 1440);
  await page.getByRole("checkbox", { name: "Select all jobs on this page" }).check();
  await expect(page.getByText("12 jobs selected")).toBeVisible();
  await page.getByRole("button", { name: "Mark as Invoiced", exact: true }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByText("Mark 12 selected jobs as Invoiced?")).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(dialog).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Mark as Invoiced", exact: true })).toBeFocused();
});

test("GL-VJ-03 vWork jobs controls are labelled and large enough", async ({ page }) => {
  await open(page, 1440);
  const controls = page
    .getByRole("main")
    .locator("input, select, button")
    .filter({ visible: true });
  for (const control of await controls.all()) {
    const result = await control.evaluate((element) => {
      const box = element.getBoundingClientRect();
      const labels =
        element instanceof HTMLInputElement || element instanceof HTMLSelectElement
          ? [...(element.labels ?? [])].map((label) => label.textContent).join(" ")
          : element.textContent;
      return {
        name: element.getAttribute("aria-label") || labels?.trim(),
        width: box.width,
        height: box.height,
      };
    });
    expect(result.name).toBeTruthy();
    expect(result.width).toBeGreaterThanOrEqual(24);
    expect(result.height).toBeGreaterThanOrEqual(24);
  }
});
