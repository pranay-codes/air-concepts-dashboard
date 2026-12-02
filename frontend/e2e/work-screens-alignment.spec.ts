import { expect, test, type Page } from "@playwright/test";
import { ENTITY_A, JOB_A, greenLane, signIn } from "./support/green-lane";

const rows = Array.from({ length: 25 }, (_, index) => ({
  id: index === 0 ? JOB_A : `00000000-0000-4000-8000-${String(index + 200).padStart(12, "0")}`,
  entityId: ENTITY_A,
  entityName: "First entity",
  xeroQuoteId: `00000000-0000-4000-8000-${String(index + 400).padStart(12, "0")}`,
  quoteNumber: `QU-${1000 + index}`,
  jobId: `J-${500 + index}`,
  customerName: "Harbour View Body Corporate and Property Management Limited",
  xeroQuoteStatus: "ACCEPTED",
  quoteTotal: "12345.50",
  currency: "NZD",
  stage: "TO_SCHEDULE",
  stageEnteredAt: "2026-11-19T00:00:00Z",
  daysInStage: 12,
  late: true,
  nextAction: "CREATE_JOB",
  flags: ["LATE"],
  attention: [],
  followUpDate: "2026-11-20",
  version: 0,
}));

/** A full page of long, synthetic jobs so both lists have to scroll. */
async function longList(page: Page) {
  await page.route(
    /synthetic-api\.example\.invalid\/api\/v1\/work-items(\/my-work)?(\?.*)?$/,
    async (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      const mine = new URL(route.request().url()).pathname.endsWith("/my-work");
      await route.fulfill({
        headers: { "Access-Control-Allow-Origin": "*" },
        json: mine
          ? {
              needsAction: rows,
              waiting: [],
              needsAttention: [],
              vworkJobs: [],
              generatedAt: "2026-11-30T00:00:00Z",
              truncated: false,
            }
          : { items: rows, page: 1, pageSize: 25, total: 25, totalPages: 1 },
      });
    },
  );
}

const screens = [
  { name: "My Work", region: "My work items", cards: "My work items" },
  { name: "Service jobs", region: "Service jobs table", cards: "Service jobs" },
] as const;

async function open(page: Page, width: number, name: string) {
  await page.setViewportSize({ width, height: 800 });
  await greenLane(page);
  await longList(page);
  await signIn(page, "mywork");
  if (name !== "My Work")
    await page
      .getByRole("navigation", { name: "Main navigation" })
      .getByRole("button", { name, exact: true })
      .click();
  await expect(page.getByRole("heading", { level: 1, name, exact: true })).toBeVisible();
  await expect(page.getByText("QU-1000", { exact: true }).first()).toBeVisible();
}

const noPageOverflow = (page: Page) =>
  page.evaluate(() => document.documentElement.scrollWidth <= innerWidth);

for (const screen of screens) {
  for (const width of [320, 390, 768, 1024, 1440]) {
    test(`UI-ALIGN-04 and UI-ALIGN-08 ${screen.name} reflows at ${width}px`, async ({ page }) => {
      await open(page, width, screen.name);
      if (width < 768) {
        await expect(page.getByRole("list", { name: screen.cards, exact: true })).toBeVisible();
        await expect(page.getByRole("table")).toHaveCount(0);
      } else await expect(page.getByRole("region", { name: screen.region })).toBeVisible();
      expect(await noPageOverflow(page)).toBe(true);
    });
  }

  test(`UI-ALIGN-04 ${screen.name} keeps its header and first column in view`, async ({
    page,
  }, testInfo) => {
    await open(page, 900, screen.name);
    const region = page.getByRole("region", { name: screen.region });
    const column = region.getByRole("columnheader").nth(1);
    const label = region.getByRole("rowheader").first();
    // Scroll past the caption first: the header sticks once it reaches the top of the region.
    await region.evaluate((element) => element.scrollTo(100, 100));
    const before = { column: await column.boundingBox(), label: await label.boundingBox() };
    await region.evaluate((element) => element.scrollTo(200, 300));
    await expect.poll(() => region.evaluate((element) => element.scrollTop)).toBe(300);
    const after = { column: await column.boundingBox(), label: await label.boundingBox() };
    expect(Math.abs(after.column!.y - before.column!.y)).toBeLessThanOrEqual(1);
    expect(Math.abs(after.label!.x - before.label!.x)).toBeLessThanOrEqual(1);
    await region.focus();
    await expect(region).toBeFocused();
    await page.screenshot({ path: testInfo.outputPath("scrolled-grid.png") });
  });

  test(`UI-ALIGN-05 ${screen.name} controls are compact and large enough`, async ({ page }) => {
    await open(page, 1440, screen.name);
    const controls = page
      .getByRole("main")
      .locator("input:not([type=checkbox]), select, button")
      .filter({ visible: true });
    for (const control of await controls.all()) {
      const box = await control.boundingBox();
      expect(box!.height).toBeGreaterThanOrEqual(24);
      expect(box!.width).toBeGreaterThanOrEqual(24);
    }
    const filter = page.getByRole("main").getByRole("combobox").first();
    expect((await filter.boundingBox())!.height).toBe(36);
  });
}

test("UI-ALIGN-05 touch screens get 44px row controls", async ({ browser }) => {
  const context = await browser.newContext({
    hasTouch: true,
    isMobile: true,
    viewport: { width: 390, height: 844 },
  });
  const page = await context.newPage();
  await greenLane(page);
  await longList(page);
  await signIn(page, "mywork");
  await page
    .getByRole("navigation", { name: "Main navigation" })
    .getByRole("button", { name: "Service jobs", exact: true })
    .click();
  const quote = page.getByRole("button", { name: "QU-1000", exact: true });
  await expect(quote).toBeVisible();
  expect((await quote.boundingBox())!.height).toBeGreaterThanOrEqual(44);
  const date = page.getByLabel("Follow-up date for QU-1000");
  expect((await date.boundingBox())!.height).toBeGreaterThanOrEqual(44);
  await context.close();
});

test("UI-ALIGN-08 the screens reflow with doubled text size", async ({ page }) => {
  await open(page, 390, "Service jobs");
  await page.addStyleTag({ content: "html { font-size: 200%; }" });
  expect(await noPageOverflow(page)).toBe(true);
  await page.getByRole("button", { name: "QU-1000", exact: true }).click();
  // The shared synthetic detail response names this job Q-A.
  await expect(page.getByRole("heading", { level: 1, name: "Q-A" })).toBeVisible();
  expect(await noPageOverflow(page)).toBe(true);
});
