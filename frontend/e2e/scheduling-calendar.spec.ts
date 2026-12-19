import { expect, test, type Page } from "@playwright/test";
import { greenLane, signIn } from "./support/green-lane";
import { openDestination } from "./support/workspace-navigation";
import { busyWeek, routeScheduling, scheduleEmployees } from "./support/scheduling-fixture";
import { addDays, businessDate, calendarRange, dateLabel } from "../src/scheduling/calendarModel";

async function open(page: Page, width: number, employees = 12, height = 900) {
  await page.setViewportSize({ width, height });
  await greenLane(page);
  const state = await routeScheduling(page, scheduleEmployees(employees), busyWeek());
  await signIn(page, "mywork");
  await openDestination(page, "Scheduling");
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  return state;
}
const tuesday = () => addDays(calendarRange(businessDate(), "Week").from, 1);
const contained = (page: Page) =>
  page.evaluate(() => document.documentElement.scrollWidth <= innerWidth);

test.describe("desktop", () => {
  test("SCHED-CAL-08 SCHED-CAL-15 a busy week with twelve employees stays readable and contained", async ({
    page,
  }) => {
    await open(page, 1440);
    await page.getByRole("button", { name: "Week", exact: true }).click();
    const week = page.getByRole("region", { name: "Week schedule" });
    await expect(week).toBeVisible();
    expect(await contained(page)).toBe(true);
    // Tuesday has five overlapping commitments: Week shows two lanes and a "+3" control listing the rest.
    const more = week.getByRole("button", { name: "Show 3 more overlapping commitments" });
    await more.click();
    const list = page.getByRole("dialog", { name: "3 overlapping commitments" });
    await expect(list.getByRole("button")).toHaveCount(4); // three commitments and Close
    await page.keyboard.press("Escape");
    await expect(more).toBeFocused();
    // A 15-minute commitment stays visible; a long customer name is truncated inside its card.
    expect(
      (await week.getByRole("button", { name: /Quoting · Quick call-back/ }).boundingBox())!.height,
    ).toBeGreaterThanOrEqual(19);
    const long = week.getByRole("button", { name: /Quoting · The Extremely Long/ });
    expect(await long.evaluate((el) => el.scrollWidth <= el.clientWidth + 1)).toBe(true);
    // Commitments outside working hours remain reachable by scrolling.
    const evening = week.getByRole("button", { name: /Quoting · Evening callout/ });
    await evening.scrollIntoViewIfNeeded();
    await expect(evening).toBeInViewport();
    // The date header stays visible when the grid scrolls.
    await expect(week.locator(".cal-head").first()).toBeInViewport();
    // Day view has room for all five side by side, none hiding another.
    await page.getByLabel("Calendar date", { exact: true }).fill(tuesday());
    await page.getByRole("button", { name: "Day", exact: true }).click();
    const day = page.getByRole("region", { name: "Day schedule" });
    const boxes = await Promise.all(
      ["Simultaneous A", "Simultaneous B", "Simultaneous C"].map((name) =>
        day.getByRole("button", { name: new RegExp(`Quoting · ${name}`) }).boundingBox(),
      ),
    );
    const lefts = boxes.map((box) => box!.x).sort((a, b) => a - b);
    expect(lefts[1]! - lefts[0]!).toBeGreaterThan(20);
    expect(lefts[2]! - lefts[1]!).toBeGreaterThan(20);
    for (const box of boxes) expect(box!.height).toBeGreaterThan(50);
    // Team view: twelve employee columns scroll inside the calendar, not the page.
    await page.getByRole("button", { name: "Team", exact: true }).click();
    const team = page.getByRole("region", { name: "Team schedule by employee" });
    await expect(team.locator(".cal-column")).toHaveCount(12);
    expect(await team.evaluate((el) => el.scrollWidth > el.clientWidth)).toBe(true);
    expect(await contained(page)).toBe(true);
  });

  test("SCHED-CAL-09 dragging across empty slots opens a new schedule with that duration", async ({
    page,
  }) => {
    const state = await open(page, 1440, 1);
    await page.getByRole("button", { name: "Day", exact: true }).click();
    const day = addDays(businessDate(), 1);
    await page.getByRole("button", { name: "Next", exact: true }).click();
    const from = page.getByRole("button", {
      name: `Add schedule on ${dateLabel(day)} 10:00 am`,
      exact: true,
    });
    const to = page.getByRole("button", {
      name: `Add schedule on ${dateLabel(day)} 11:30 am`,
      exact: true,
    });
    await from.scrollIntoViewIfNeeded();
    const a = (await from.boundingBox())!;
    const b = (await to.boundingBox())!;
    await page.mouse.move(a.x + a.width / 2, a.y + 5);
    await page.mouse.down();
    await page.mouse.move(b.x + b.width / 2, b.y + 10, { steps: 8 });
    await page.mouse.up();
    const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
    await expect(dialog.getByLabel("Start time", { exact: true })).toHaveValue("10:00");
    await expect(dialog.getByLabel("End time", { exact: true })).toHaveValue("12:00");
    // One employee in view is preselected; nothing is saved without confirmation.
    await expect(dialog.getByRole("checkbox", { name: "Alex Example", exact: true })).toBeChecked();
    expect(state.saves).toHaveLength(0);
  });

  test("SCHED-CAL-14 arrow keys move between time slots and days", async ({ page }) => {
    await open(page, 1440, 2);
    await page.getByRole("button", { name: "Week", exact: true }).click();
    const monday = page.locator(".cal-column").first();
    await monday.locator(".schedule-slot[tabindex='0']").focus();
    await page.keyboard.press("ArrowRight");
    const focused = await page.evaluate(() => document.activeElement?.getAttribute("aria-label"));
    const tuesday = await page.locator(".cal-column").nth(1).getAttribute("aria-label");
    expect(focused).toContain(tuesday!);
    await page.keyboard.press("ArrowDown");
    expect(await page.evaluate(() => document.activeElement?.getAttribute("aria-label"))).toMatch(
      /07:30 am$/,
    );
  });

  test("SCHED-CAL-02 SCHED-CAL-04 the view, employees and working hours are remembered", async ({
    page,
  }) => {
    await open(page, 1440, 4);
    await page.getByRole("button", { name: "Agenda", exact: true }).click();
    await page.getByRole("button", { name: "Sam Rivera", exact: true }).click();
    await page.getByRole("button", { name: /^Filters/ }).click();
    await page.getByRole("combobox", { name: "Working day starts" }).selectOption("6");
    await page.reload();
    await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
    await expect(page.getByRole("button", { name: "Agenda", exact: true })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    await expect(page.getByRole("button", { name: "Sam Rivera", exact: true })).toHaveAttribute(
      "aria-pressed",
      "false",
    );
    await expect(page.getByRole("button", { name: "Selected (3)" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    await page.getByRole("button", { name: /^Filters/ }).click();
    await expect(page.getByRole("combobox", { name: "Working day starts" })).toHaveValue("6");
  });
});

test.describe("touch", () => {
  test.use({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true });

  test("SCHED-CAL-10 mobile Day view swipes between days and opens a bottom sheet", async ({
    page,
  }) => {
    await open(page, 390, 8, 844);
    const today = businessDate();
    await expect(page.getByRole("region", { name: "Day schedule" })).toBeVisible();
    await expect(page.getByRole("button", { name: dateLabel(today), exact: true })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    // Touch devices cannot drag, so scrolling never changes a schedule.
    const card = page.locator(".schedule-event").first();
    if (await card.count()) await expect(card).toHaveAttribute("draggable", "false");
    await expect(page.locator(".cal-resize")).toHaveCount(0);
    // Swipe left: next day.
    const grid = page.getByRole("region", { name: "Day schedule" });
    const box = (await grid.boundingBox())!;
    await grid.evaluate(
      (element, { x, y }) => {
        const touch = (clientX: number) =>
          new Touch({ identifier: 1, target: element, clientX, clientY: y });
        element.dispatchEvent(
          new TouchEvent("touchstart", {
            bubbles: true,
            touches: [touch(x + 150)],
            changedTouches: [touch(x + 150)],
          }),
        );
        element.dispatchEvent(
          new TouchEvent("touchend", { bubbles: true, touches: [], changedTouches: [touch(x)] }),
        );
      },
      { x: box.x + 60, y: box.y + 100 },
    );
    await expect(
      page.getByRole("button", { name: dateLabel(addDays(today, 1)), exact: true }),
    ).toHaveAttribute("aria-pressed", "true");
    expect(await contained(page)).toBe(true);
    // Tapping a commitment opens a bottom sheet within the viewport.
    // Back to the fixture's Tuesday: the day swiped to has no commitments at a weekend.
    for (let day = addDays(today, 1); day > tuesday(); day = addDays(day, -1))
      await page.getByRole("button", { name: "Previous", exact: true }).click();
    await page.getByRole("combobox", { name: "Calendar view" }).selectOption({ label: "Agenda" });
    const item = page
      .getByRole("region", { name: "Agenda" })
      .getByRole("button", { name: /Quoting|Job/ })
      .first();
    await item.click();
    const sheet = page.getByRole("dialog");
    await expect(sheet).toHaveClass(/is-sheet/);
    await expect(sheet.getByRole("button", { name: "Open details" })).toBeInViewport();
    const sheetBox = (await sheet.boundingBox())!;
    expect(sheetBox.width).toBeLessThanOrEqual(390);
    expect(sheetBox.y + sheetBox.height).toBeLessThanOrEqual(845);
    await page.keyboard.press("Escape");
    await expect(sheet).toHaveCount(0);
    // Create is always reachable and comfortably sized.
    const create = page.getByRole("button", { name: "New schedule", exact: true });
    await expect(create).toBeInViewport();
    expect((await create.boundingBox())!.height).toBeGreaterThanOrEqual(44);
  });

  test("SCHED-CAL-10 landscape phone keeps the calendar usable", async ({ page }) => {
    await open(page, 844, 8, 390);
    await expect(page.getByRole("region", { name: "Week schedule" })).toBeVisible();
    expect(await contained(page)).toBe(true);
  });
});
