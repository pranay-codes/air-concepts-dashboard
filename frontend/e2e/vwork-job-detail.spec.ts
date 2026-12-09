import { devices, expect, test, type Page } from "@playwright/test";
import { ENTITY_A, greenLane, signIn } from "./support/green-lane";

/** GL-VJ-DL: the next invoicing step is visible without a long scroll at every size. Synthetic data only. */
const job = {
  id: "9350",
  entityId: ENTITY_A,
  entityName: "Demo",
  reference: "QU-0035",
  customerName: "Bayside Club",
  description: "Annual heat pump service for the function room and bar units",
  vworkStatus: "COMPLETED",
  scheduledStart: "2026-12-03T20:00:00Z",
  completedAt: "2026-12-04T02:30:00Z",
  workerName: "Demo technician",
  deleted: false,
  invoicingStatus: "READY_TO_INVOICE",
  nextAction: "READY_TO_INVOICE",
  historic: false,
  syncedAt: "2026-12-08T21:00:00Z",
  version: 3,
  quote: {
    workItemId: "00000000-0000-4000-8000-000000009351",
    xeroQuoteId: "00000000-0000-4000-8000-000000009352",
    quoteNumber: "QU-0035",
    xeroQuoteStatus: "ACCEPTED",
    workflowStage: "JOB_CREATED",
    url: "https://xero.example.invalid/quotes/QU-0035",
  },
};
const events = Array.from({ length: 6 }, (_, index) => ({
  id: 9370 + index,
  at: `2026-12-0${index + 2}T01:00:00Z`,
  source: "SYSTEM",
  eventType: index % 2 ? "VWORK_STATUS_CHANGED" : "JOB_SYNCED",
}));
const evidence = "../output/playwright/vwork-job-detail";

async function open(page: Page) {
  await greenLane(page);
  const json = (body: unknown) => ({ headers: { "Access-Control-Allow-Origin": "*" }, json: body });
  await page.route(
    /synthetic-api\.example\.invalid\/api\/v1\/entities\/[^/]+\/vwork-jobs(\?.*)?$/,
    async (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      await route.fulfill(
        json({
          items: [job],
          page: 1,
          pageSize: 25,
          pageCount: 1,
          itemCount: 1,
          generatedAt: "2026-12-08T21:00:00Z",
        }),
      );
    },
  );
  await page.route(
    /synthetic-api\.example\.invalid\/api\/v1\/entities\/[^/]+\/vwork-jobs\/9350$/,
    async (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      await route.fulfill(json({ job, notes: [], events }));
    },
  );
  await signIn(page, "mywork");
  await page
    .getByRole("navigation", { name: "Main navigation" })
    .getByRole("button", { name: "vWork jobs", exact: true })
    .click();
  await page.getByRole("button", { name: "QU-0035", exact: true }).first().click();
  await expect(page.getByRole("heading", { level: 1, name: "QU-0035" })).toBeVisible();
  await page.evaluate(() => window.scrollTo(0, 0));
}

const create = (page: Page) => page.getByRole("button", { name: "Create draft invoice" });
const link = (page: Page) => page.getByRole("button", { name: "Link existing invoice" });
const noHorizontalScroll = (page: Page) =>
  page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth);

for (const size of [
  { width: 1920, height: 1080 },
  { width: 1366, height: 768 },
  { width: 1024, height: 768 },
  { width: 768, height: 1024 },
]) {
  test(`GL-VJ-DL both invoicing actions are visible without scrolling at ${size.width}x${size.height}`, async ({
    page,
  }) => {
    await page.setViewportSize(size);
    await open(page);
    await expect(create(page)).toBeInViewport({ ratio: 1 });
    await expect(link(page)).toBeInViewport({ ratio: 1 });
    expect(await noHorizontalScroll(page)).toBe(true);
    const [primary, secondary] = [await create(page).boundingBox(), await link(page).boundingBox()];
    // One row: the primary first, the secondary beside it.
    expect(Math.abs(primary!.y - secondary!.y)).toBeLessThan(2);
    expect(primary!.x).toBeLessThan(secondary!.x);
    if (size.width >= 1024) {
      const cards = page.locator(".vj-cards > .card");
      const [invoicing, vwork] = [
        await cards.nth(0).boundingBox(),
        await cards.nth(1).boundingBox(),
      ];
      expect(Math.abs(invoicing!.y - vwork!.y)).toBeLessThan(2);
    }
    await page.screenshot({ path: `${evidence}-${size.width}x${size.height}.png` });
  });
}

test("GL-VJ-DL has no horizontal scroll at 320px", async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 640 });
  await open(page);
  expect(await noHorizontalScroll(page)).toBe(true);
  await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight));
  expect(await noHorizontalScroll(page)).toBe(true);
  await page.screenshot({ path: `${evidence}-320x640.png`, fullPage: true });
});

test.describe("GL-VJ-DL on a touch phone", () => {
  // eslint-disable-next-line @typescript-eslint/no-unused-vars
  const { defaultBrowserType, ...iphone } = devices["iPhone 13"];
  test.use(iphone);

  test("pins the primary action above the navigation without covering content", async ({
    page,
  }) => {
    await open(page);
    const bar = page.locator(".vj-primary-slot.is-sticky");
    const nav = page.getByRole("navigation", { name: "Main navigation" });
    await expect(create(page)).toBeInViewport({ ratio: 1 });
    const [barBox, navBox, linkBox] = [
      await bar.boundingBox(),
      await nav.boundingBox(),
      await link(page).boundingBox(),
    ];
    // The bar sits directly on the navigation.
    expect(Math.abs(barBox!.y + barBox!.height - navBox!.y)).toBeLessThan(2);
    await page.screenshot({ path: `${evidence}-390x844.png` });
    // The secondary action is at most a short scroll (a quarter screen) away, and the bar never covers it.
    const viewport = page.viewportSize()!;
    expect(linkBox!.y + linkBox!.height - barBox!.y).toBeLessThanOrEqual(viewport.height / 4);
    await link(page).focus();
    const [focused, barFocused] = [await link(page).boundingBox(), await bar.boundingBox()];
    expect(focused!.y + focused!.height).toBeLessThanOrEqual(barFocused!.y);
    await page.screenshot({ path: `${evidence}-390x844-actions.png` });

    // At the end of the page the last card clears the bar.
    await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight));
    const last = page.locator(".vj-detail > .card").last();
    const [lastBox, barAtEnd] = [await last.boundingBox(), await bar.boundingBox()];
    expect(lastBox!.y + lastBox!.height).toBeLessThanOrEqual(barAtEnd!.y);
    await page.screenshot({ path: `${evidence}-390x844-end.png` });
    expect(await noHorizontalScroll(page)).toBe(true);
  });

  test("gives every control a 44px touch target and opens the review by tap", async ({ page }) => {
    await open(page);
    const controls = page
      .locator(".vj-detail")
      .locator("button, select, a")
      .filter({ visible: true });
    for (const control of await controls.all()) {
      const box = (await control.boundingBox())!;
      const label =
        (await control.textContent())?.trim() || (await control.getAttribute("aria-label"));
      expect(box.height, `${label} height`).toBeGreaterThanOrEqual(44);
    }
    for (const button of [create(page), link(page)])
      expect((await button.boundingBox())!.width).toBeGreaterThanOrEqual(300);
    await create(page).tap();
    await expect(page.getByRole("dialog")).toBeVisible();
  });
});
