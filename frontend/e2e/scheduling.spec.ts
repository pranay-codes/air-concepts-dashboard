import { expect, test, type Page } from "@playwright/test";
import { greenLane, signIn, ENTITY_A, STAFF_A } from "./support/green-lane";
import { businessDate, wallInstant } from "../src/scheduling/calendarModel";

const OTHER = "00000000-0000-4000-8000-000000000021";
async function open(page: Page, width = 1440) {
  await page.setViewportSize({ width, height: 900 });
  await greenLane(page);
  const today = businessDate();
  const original = {
    id: "00000000-0000-4000-8000-000000000501",
    entityId: ENTITY_A,
    entityName: "First entity",
    kind: "QUOTING",
    jobId: null,
    externalJobId: null,
    customerName: "Synthetic client",
    contactDetails: "021 000",
    siteAddress: "Auckland",
    description: "Site visit",
    notes: "",
    startsAt: wallInstant(`${today}T08:00`),
    endsAt: wallInstant(`${today}T09:00`),
    employeeIds: [STAFF_A, OTHER],
    responsibleId: STAFF_A,
    status: "SCHEDULED",
    quoteItemId: null,
    syncStatus: null,
    syncError: null,
    lastSyncedAt: null,
    externalRef: null,
    version: 0,
  };
  const state = { entries: [original], saves: [] as Record<string, unknown>[], completed: 0 };
  await page.route(
    /synthetic-api\.example\.invalid\/api\/v1\/scheduling(?:[/?].*)?$/,
    async (route) => {
      const request = route.request();
      if (request.method() === "OPTIONS") return route.fallback();
      const url = new URL(request.url());
      const path = url.pathname;
      let result: unknown;
      if (path.endsWith("preparation-tasks")) result = [];
      else if (path.endsWith("choices")) result = { items: [], page: 1, more: false };
      else if (request.method() === "PUT") {
        const body = request.postDataJSON();
        state.saves.push(body);
        const entry = {
          ...original,
          ...body,
          id: path.split("/").at(-1),
          version: body.version + 1,
        };
        state.entries = state.entries.filter((e) => e.id !== entry.id).concat(entry);
        result = { saved: true, entry, conflicts: [], acknowledgement: null };
      } else if (path.endsWith("complete")) {
        state.completed++;
        result = { ...original, status: "AWAITING_QUOTE", version: 1 };
      } else
        result = {
          entries: state.entries,
          employees: [
            { id: STAFF_A, name: "Alex Example", active: true },
            { id: OTHER, name: "Jay Example", active: true },
          ],
          truncated: false,
        };
      await route.fulfill({ headers: { "Access-Control-Allow-Origin": "*" }, json: result });
    },
  );
  await signIn(page, "mywork");
  await page
    .getByRole("navigation", { name: "Main navigation" })
    .getByRole("button", { name: "Scheduling", exact: true })
    .click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  return state;
}

for (const width of [320, 390, 768, 1024, 1440])
  test(`AC-01 scheduling views and responsive containment ${width}px`, async ({ page }) => {
    await open(page, width);
    await expect(page.getByRole("button", { name: "Week", exact: true })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    await expect(page.getByRole("table", { name: "Weekly employee commitments" })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    );
    await page.getByRole("button", { name: "Month", exact: true }).click();
    await expect(page.getByRole("region", { name: "Month calendar" })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    );
    if (width === 1440)
      await page.screenshot({ path: "../output/playwright/scheduling-month.png", fullPage: true });
    await page.getByRole("button", { name: "Day", exact: true }).click();
    await expect(page.getByRole("region", { name: "Hourly employee timeline" })).toBeVisible();
  });
test("AC-03 quoting form saves once and keeps both assignments", async ({ page }) => {
  const state = await open(page);
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  await page.getByLabel("Customer name", { exact: true }).fill("New client");
  await page.getByLabel("Contact details", { exact: true }).fill("021 123");
  await page.getByLabel("Site address", { exact: true }).fill("Synthetic street");
  await page.getByLabel("Appointment description", { exact: true }).fill("Inspect site");
  await page.getByRole("checkbox", { name: "Jay Example", exact: true }).check();
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.saves).toHaveLength(1);
  expect(state.saves[0]?.employeeIds).toEqual([STAFF_A, OTHER]);
});
test("AC-11 shared-entry drag opens a confirmation form and cancel preserves state", async ({
  page,
}) => {
  const state = await open(page);
  // Keep both employee rows visible so scrolling cannot move the source during the gesture.
  await page.setViewportSize({ width: 1440, height: 1200 });
  const entry = page.locator(".schedule-event").first();
  const slot = page.getByRole("button", { name: /Add schedule Jay Example/ }).last();
  await slot.scrollIntoViewIfNeeded();
  await expect(entry).toBeInViewport();
  await expect(slot).toBeInViewport();
  const target = await slot.boundingBox();
  if (!target) throw new Error("The calendar drop target has no visible bounds");
  // Native pointer gesture with two moves at the target, as required for dragover across engines.
  await entry.hover();
  await page.mouse.down();
  await page.mouse.move(target.x + 8, target.y + 8, { steps: 12 });
  await page.mouse.move(target.x + 12, target.y + 12, { steps: 2 });
  await page.mouse.up();
  await expect(page.getByRole("heading", { name: "Schedule details" })).toBeVisible();
  await expect(page.getByRole("checkbox", { name: "Alex Example", exact: true })).toBeChecked();
  await expect(page.getByRole("checkbox", { name: "Jay Example", exact: true })).toBeChecked();
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Back to calendar" }).click();
  expect(state.saves).toHaveLength(0);
});
