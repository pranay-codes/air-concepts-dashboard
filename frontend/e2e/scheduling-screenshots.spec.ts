import { test, type Page } from "@playwright/test";
import { greenLane, signIn } from "./support/green-lane";
import { openDestination } from "./support/workspace-navigation";
import { busyWeek, routeScheduling, scheduleEmployees } from "./support/scheduling-fixture";

/**
 * SCHED-CAL: comparable desktop and mobile screenshots for the PR. Set SCHEDULING_SHOTS to a label such as
 * "before" or "after"; with SCHEDULING_VIEWS set, every view and the preview are captured too.
 */
const label = process.env.SCHEDULING_SHOTS;
const allViews = !!process.env.SCHEDULING_VIEWS;
const dir = "../docs/ui/scheduling-calendar";

async function show(page: Page, width: number, height: number) {
  await page.setViewportSize({ width, height });
  await greenLane(page);
  await routeScheduling(page, scheduleEmployees(8), busyWeek());
  await signIn(page, "mywork");
  await openDestination(page, "Scheduling");
  await page.getByRole("heading", { name: "Scheduling", exact: true }).waitFor();
  await page.waitForTimeout(400);
}
async function view(page: Page, name: string) {
  const select = page.getByRole("combobox", { name: "Calendar view" });
  if (await select.isVisible()) await select.selectOption({ label: name });
  else await page.getByRole("button", { name, exact: true }).click();
  await page.waitForTimeout(400);
}

test.describe("screenshots", () => {
  test.skip(!label, "Screenshots are captured only on request.");

  test("SCHED-CAL screenshot desktop", async ({ page }) => {
    await show(page, 1440, 900);
    await page.screenshot({ path: `${dir}/${label}-desktop.png` });
    if (!allViews) return;
    for (const name of ["Week", "Day", "Team", "Month", "Agenda"]) {
      await view(page, name);
      await page.screenshot({ path: `${dir}/${label}-desktop-${name.toLowerCase()}.png` });
    }
    await view(page, "Day");
    await page.locator(".schedule-event").first().click();
    await page.waitForTimeout(200);
    await page.screenshot({ path: `${dir}/${label}-desktop-preview.png` });
  });

  test("SCHED-CAL screenshot mobile", async ({ page }) => {
    await show(page, 390, 844);
    await page.screenshot({ path: `${dir}/${label}-mobile.png` });
    if (!allViews) return;
    for (const name of ["Agenda", "Month"]) {
      await view(page, name);
      await page.screenshot({ path: `${dir}/${label}-mobile-${name.toLowerCase()}.png` });
    }
    await view(page, "Agenda");
    await page
      .getByRole("region", { name: "Agenda" })
      .getByRole("button", { name: /Quoting|Job/ })
      .first()
      .click();
    await page.waitForTimeout(200);
    await page.screenshot({ path: `${dir}/${label}-mobile-sheet.png` });
  });
});
