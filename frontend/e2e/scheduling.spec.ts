import { openDestination } from "./support/workspace-navigation";
import { expect, test, type Locator, type Page } from "@playwright/test";
import { greenLane, signIn, ENTITY_A, STAFF_A } from "./support/green-lane";
import {
  addDays,
  businessDate,
  dateLabel,
  localInput,
  wallInstant,
} from "../src/scheduling/calendarModel";
import type { ScheduleEntry } from "../src/scheduling/contracts";
import type { Role } from "../src/api/contracts";

const OTHER = "00000000-0000-4000-8000-000000000021";
const OP_JOB = "00000000-0000-4000-8000-000000000601";
const QUOTE = "00000000-0000-4000-8000-000000000701";
const CONTACT = "00000000-0000-4000-8000-000000000801";
async function setPeriod(scope: Locator, date: string, start: string, end: string) {
  await scope.getByLabel("Date", { exact: true }).fill(date);
  await scope.getByLabel("Start time", { exact: true }).fill(start);
  await scope.getByLabel("End time", { exact: true }).fill(end);
}
// "(optional)" is dropped where a contact is the only way to link a new quoting appointment (SR-FR-12).
const contactSearch = (scope: Page | Locator) =>
  scope.getByRole("combobox", { name: /^Search Xero contacts( \(optional\))?$/ });
/** A new quoting appointment must link a service request or a contact before it can be saved. */
async function linkContact(scope: Page | Locator) {
  await contactSearch(scope).fill("Linked");
  await scope.getByRole("option", { name: "Linked Xero customer", exact: true }).click();
}
/** SCHED-CAL-02: view buttons on desktop, a select on mobile. */
async function chooseView(page: Page, name: string) {
  const select = page.getByRole("combobox", { name: "Calendar view", exact: true });
  if (await select.isVisible()) await select.selectOption({ label: name });
  else await page.getByRole("button", { name, exact: true }).click();
}
/** SCHED-CAL-09: a card opens a preview; Open details opens the schedule form. */
async function openEntry(page: Page, card: Locator) {
  await card.click();
  await page.getByRole("button", { name: "Open details", exact: true }).click();
}
async function open(
  page: Page,
  width = 1440,
  role: Role = "DIRECTOR",
  view: string | null = "Week",
) {
  await page.setViewportSize({ width, height: 900 });
  await greenLane(page, role);
  const today = businessDate();
  const original: ScheduleEntry = {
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
    quoteNumber: null,
    xeroQuoteId: null,
    jobStatus: null,
    xeroContactId: null,
    xeroContactName: null,
  };
  const state = {
    entries: [original],
    saves: [] as Record<string, unknown>[],
    completed: 0,
    cancelled: 0,
    requireConflictAck: false,
  };
  await page.route(
    /synthetic-api\.example\.invalid\/api\/v1\/scheduling(?:[/?].*)?$/,
    async (route) => {
      const request = route.request();
      if (request.method() === "OPTIONS") return route.fallback();
      const url = new URL(request.url());
      const path = url.pathname;
      let result: unknown;
      const id = path.split("/").at(-1) ?? "";
      if (path.endsWith("/contacts")) result = [{ id: CONTACT, name: "Linked Xero customer" }];
      else if (path.endsWith("/contacts/resolve"))
        result = {
          id: CONTACT,
          entityId: ENTITY_A,
          name: "Linked Xero customer",
          contactDetails: "Taylor Contact\ntaylor@example.invalid\n021 000 123",
          streetAddress: "1 Visit Street Auckland 1010",
          postalAddress: "PO Box 123 Auckland",
          fetchedAt: new Date().toISOString(),
        };
      else if (path.endsWith("scheduling/assigned"))
        result = state.entries.filter((e) => e.status === "SCHEDULED");
      else if (path.endsWith("preparation-tasks"))
        result = state.entries
          .filter((e) => e.status === "AWAITING_QUOTE")
          .map((e) => ({
            entryId: e.id,
            entityId: e.entityId,
            entityName: e.entityName,
            customerName: e.customerName,
            description: e.description,
            startsAt: e.startsAt,
          }));
      else if (path.endsWith("choices")) {
        const scheduled = state.entries.some((e) => e.jobId === OP_JOB && e.status !== "CANCELLED");
        const jobs = [
          {
            id: OP_JOB,
            entityId: ENTITY_A,
            label: "104",
            customerName: "Operations client",
            description: "Operational service",
            siteAddress: "1 Visit Street Auckland 1010",
            contactDetails: "Taylor Contact 021 000 123",
            schedulingStatus: scheduled ? "Scheduled" : "Unscheduled",
          },
        ];
        result = {
          items:
            url.searchParams.get("type") === "QUOTES"
              ? [
                  {
                    id: QUOTE,
                    entityId: ENTITY_A,
                    label: "QU-SCHED",
                    customerName: "Synthetic client",
                    description: "Existing quote",
                    schedulingStatus: "",
                  },
                ]
              : url.searchParams.get("type") === "UNSCHEDULED" && scheduled
                ? []
                : jobs,
          page: 1,
          more: false,
        };
      } else if (request.method() === "PUT") {
        const body = request.postDataJSON();
        state.saves.push(body);
        if (state.requireConflictAck && body.acknowledgement !== "current-conflicts") {
          await route.fulfill({
            headers: { "Access-Control-Allow-Origin": "*" },
            json: {
              saved: false,
              entry: null,
              acknowledgement: "current-conflicts",
              conflicts: [
                {
                  entryId: original.id,
                  employeeId: STAFF_A,
                  employeeName: "Alex Example",
                  activity: "Other entity commitment",
                  startsAt: original.startsAt,
                  endsAt: original.endsAt,
                  version: 0,
                },
              ],
            },
          });
          return;
        }
        const entry: ScheduleEntry = {
          ...original,
          ...body,
          id,
          version: body.version + 1,
          xeroContactName: body.xeroContactId ? "Linked Xero customer" : null,
        };
        if (body.kind === "OPERATIONAL")
          Object.assign(entry, {
            customerName: "Operations client",
            description: "Operational service",
            externalJobId: "104",
            jobStatus: "ASSIGNED",
            // DEF-006: the first work period's planned start is sent to the vWork job.
            syncStatus: "SYNCED",
            syncError: null,
          });
        state.entries = state.entries.filter((e) => e.id !== entry.id).concat(entry);
        result = { saved: true, entry, conflicts: [], acknowledgement: null };
      } else if (request.method() === "POST") {
        const entryId = path.split("/").at(-2);
        const before = state.entries.find((e) => e.id === entryId);
        if (!before) throw new Error("Synthetic entry missing");
        const after = { ...before, version: before.version + 1 };
        if (path.endsWith("complete")) {
          state.completed++;
          after.status = "AWAITING_QUOTE";
        }
        if (path.endsWith("quote")) {
          after.status = "QUOTED";
          after.quoteItemId = request.postDataJSON().quoteItemId;
          after.quoteNumber = "QU-SCHED";
          after.xeroQuoteId = QUOTE;
        }
        if (path.endsWith("cancel")) {
          state.cancelled++;
          after.status = "CANCELLED";
        }
        state.entries = state.entries.map((e) => (e.id === after.id ? after : e));
        result = after;
      } else if (path.match(/\/scheduling\/[^/]+$/))
        result = state.entries.find((e) => e.id === id);
      else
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
  await openDestination(page, "Scheduling");
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  // The seven-day Week always contains today, so these journeys do not depend on the weekday.
  if (view) await chooseView(page, view);
  return state;
}

test("FR-01 FR-06 FR-07 contextual editor preserves calendar, focus and unsaved edits", async ({
  page,
}) => {
  await open(page);
  const calendar = page.getByRole("region", { name: "Week schedule" });
  const jobs = page.getByRole("complementary", { name: "Unscheduled work" });
  expect((await jobs.boundingBox())!.x).toBeGreaterThan((await calendar.boundingBox())!.x);
  await page.screenshot({ path: "../output/playwright/scheduling-week-ux.png", fullPage: true });
  // SCHED-CAL-04: hiding Alex leaves Jay as the only employee shown, so new schedules start with Jay.
  await page.getByRole("button", { name: "Alex Example", exact: true }).click();
  const slot = page.getByRole("button", { name: /^Add schedule on / }).last();
  const label = await slot.getAttribute("aria-label");
  await slot.focus();
  await page.keyboard.press("Enter");
  const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
  await expect(dialog).toBeVisible();
  await expect(page.locator(".cal-grid")).toBeVisible();
  await expect(dialog.getByRole("checkbox", { name: "Jay Example", exact: true })).toBeChecked();
  await expect(
    dialog.getByRole("checkbox", { name: "Alex Example", exact: true }),
  ).not.toBeChecked();
  const start = await dialog.getByLabel("Date", { exact: true }).inputValue();
  expect(label).toContain(
    new Intl.DateTimeFormat("en-NZ", {
      day: "numeric",
      month: "short",
      year: "numeric",
      timeZone: "UTC",
    }).format(new Date(`${start.slice(0, 10)}T12:00Z`)),
  );
  await page.keyboard.press("Escape");
  await expect(slot).toBeFocused();
  await slot.click();
  await dialog.getByLabel("Customer name", { exact: true }).fill("Keep my draft");
  page.once("dialog", (d) => d.dismiss());
  await page.keyboard.press("Escape");
  await expect(dialog.getByLabel("Customer name", { exact: true })).toHaveValue("Keep my draft");
  page.once("dialog", (d) => d.accept());
  await page.keyboard.press("Escape");
  await expect(dialog).toHaveCount(0);
  await expect(slot).toBeFocused();
  await page.getByRole("button", { name: /Unscheduled work/ }).click();
  await expect(jobs).toHaveCount(0);
  await expect(calendar).toBeVisible();
});

test("FR-07 failed saves preserve the draft; modal cannot close during an in-flight save", async ({
  page,
}) => {
  await open(page);
  let release!: () => void;
  const held = new Promise<void>((resolve) => {
    release = resolve;
  });
  await page.route("**/api/v1/scheduling/*", async (route) => {
    if (route.request().method() !== "PUT") return route.fallback();
    await held;
    await route.fulfill({
      status: 503,
      json: { code: "SERVICE_UNAVAILABLE", message: "Schedule could not be saved. Try again." },
    });
  });
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
  await linkContact(dialog);
  await dialog.getByLabel("Customer name", { exact: true }).fill("Draft client");
  await dialog.getByLabel("Contact details", { exact: true }).fill("021 123");
  await dialog.getByLabel("Site address", { exact: true }).fill("Synthetic street");
  await dialog.getByLabel("Appointment description", { exact: true }).fill("Inspection");
  await dialog.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(dialog.getByRole("button", { name: "Close schedule", exact: true })).toBeDisabled();
  await page.keyboard.press("Escape");
  await expect(dialog).toBeVisible();
  release();
  await expect(dialog.getByRole("alert")).toBeVisible();
  await expect(dialog.getByRole("alert")).toBeInViewport();
  await expect(dialog.getByRole("alert")).toBeFocused();
  await expect(dialog.getByLabel("Customer name", { exact: true })).toHaveValue("Draft client");
  await expect(dialog.getByRole("button", { name: "Save schedule", exact: true })).toBeEnabled();
});

test("FR-06 queue job drag pre-fills a worker and updates the panel after confirmed local save", async ({
  page,
}) => {
  const state = await open(page, 1440, "DIRECTOR", "Team");
  await nativeDrag(
    page,
    page.getByRole("button", { name: /Operations client.*104 ·/ }),
    page.getByRole("button", { name: /Add schedule Alex Example .* 0?3:00 pm/ }),
  );
  const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
  await expect(dialog.getByRole("checkbox", { name: "Alex Example", exact: true })).toBeChecked();
  await expect(dialog.getByLabel("Start time", { exact: true })).toHaveValue("15:00");
  await expect(dialog.getByText("Operational service", { exact: true })).toBeVisible();
  await dialog.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(dialog).toHaveCount(0);
  await expect(page.getByRole("button", { name: "New schedule", exact: true })).toBeFocused();
  await expect(page.getByRole("button", { name: /Operations client.*104 ·/ })).toHaveCount(0);
  // SCHED-CAL-12: a synced job carries no sync note on its card.
  await expect(
    page.locator(".schedule-event").filter({ hasText: "Supply and installation · 104" }).first(),
  ).toBeVisible();
  await expect(page.locator(".schedule-event").filter({ hasText: "vWork synced" })).toHaveCount(0);
  expect(state.saves).toHaveLength(1);
  await openEntry(
    page,
    page.locator(".schedule-event").filter({ hasText: "Supply and installation · 104" }).first(),
  );
  await expect(
    page.getByText("vWork: planned start and duration updated on the job.", { exact: true }),
  ).toBeVisible();
});

async function nativeDrag(
  page: Page,
  source: ReturnType<Page["locator"]>,
  target: ReturnType<Page["locator"]>,
) {
  // Keep the drop point clear of the sticky calendar header, which can cover
  // an element that is technically in the viewport after a minimal scroll.
  await target.evaluate((element) =>
    element.scrollIntoView({ block: "center", inline: "nearest" }),
  );
  await expect(source).toBeInViewport();
  await expect(target).toBeInViewport();
  const box = await target.boundingBox();
  if (!box) throw new Error("Drop target has no visible bounds");
  await source.hover();
  await page.mouse.down();
  await page.mouse.move(box.x + 8, box.y + 8, { steps: 12 });
  await page.mouse.move(box.x + 12, box.y + 12, { steps: 2 });
  await page.mouse.up();
}

for (const width of [320, 375, 390, 430, 768, 1024, 1280, 1440, 1920])
  test(`AC-01 SCHED-CAL-15 scheduling views and responsive containment ${width}px`, async ({
    page,
  }) => {
    await open(page, width, "DIRECTOR", null);
    const contained = () => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth);
    // SCHED-CAL-02: Week on desktop, Day on mobile.
    const mobile = width < 768;
    await expect(
      page.getByRole("region", { name: mobile ? "Day schedule" : "Week schedule" }),
    ).toBeVisible();
    if (mobile)
      await expect(page.getByRole("combobox", { name: "Calendar view" })).toHaveValue("Day");
    else
      await expect(page.getByRole("button", { name: "Week", exact: true })).toHaveAttribute(
        "aria-pressed",
        "true",
      );
    expect(await contained()).toBe(true);
    for (const [view, region] of [
      ["Work week", "Work week schedule"],
      ["Month", "Month calendar"],
      ["Agenda", "Agenda"],
      ["Team", "Team schedule by employee"],
    ] as const) {
      await chooseView(page, view);
      await expect(page.getByRole("region", { name: region, exact: true })).toBeVisible();
      expect(await contained()).toBe(true);
    }
    if (width === 1440)
      await page.screenshot({ path: "../output/playwright/scheduling-month.png", fullPage: true });
    await chooseView(page, "Day");
    await expect(page.getByRole("region", { name: "Day schedule" })).toBeVisible();
    await page.getByRole("button", { name: "New schedule", exact: true }).click();
    const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
    await expect(dialog).toBeVisible();
    expect(await dialog.evaluate((element) => element.scrollWidth <= element.clientWidth)).toBe(
      true,
    );
    expect(
      await dialog
        .locator(".schedule-body")
        .evaluate((element) => element.scrollWidth <= element.clientWidth),
    ).toBe(true);
    await expect(dialog.getByRole("button", { name: "Save schedule" })).toBeInViewport();
    await page.screenshot({ path: `../output/playwright/scheduling-editor-${width}.png` });
    await dialog.getByRole("radio", { name: "Supply and installation", exact: true }).check();
    await dialog.getByRole("button", { name: "Add work period", exact: true }).click();
    expect(
      await dialog
        .locator(".schedule-body")
        .evaluate((element) => element.scrollWidth <= element.clientWidth),
    ).toBe(true);
    await dialog.getByRole("button", { name: "Back to calendar", exact: true }).focus();
    await page.keyboard.press("Tab");
    await expect(dialog.getByRole("button", { name: "Close schedule", exact: true })).toBeFocused();
    page.once("dialog", (d) => d.accept());
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
  });

test("FR-01 Day timeline draws duration once and separates overlapping commitments", async ({
  page,
}) => {
  const state = await open(page);
  const original = state.entries[0]!;
  const today = businessDate();
  state.entries = [
    {
      ...original,
      employeeIds: [STAFF_A],
      customerName: "Morning work",
      startsAt: wallInstant(`${today}T08:00`),
      endsAt: wallInstant(`${today}T12:00`),
    },
    {
      ...original,
      id: "00000000-0000-4000-8000-000000000502",
      employeeIds: [STAFF_A],
      customerName: "Overlapping visit",
      startsAt: wallInstant(`${today}T09:00`),
      endsAt: wallInstant(`${today}T10:00`),
    },
  ];
  await page.getByRole("button", { name: "Day", exact: true }).click();
  const morning = page.locator(".schedule-event").filter({ hasText: "Morning work" });
  const overlap = page.locator(".schedule-event").filter({ hasText: "Overlapping visit" });
  await expect(morning).toHaveCount(1);
  await expect(overlap).toHaveCount(1);
  await expect(morning).toBeVisible();
  const first = (await morning.boundingBox())!,
    second = (await overlap.boundingBox())!;
  expect(first.x + first.width).toBeLessThanOrEqual(second.x);
  expect(first.height).toBeGreaterThan(second.height * 3);
  await page.screenshot({ path: "../output/playwright/scheduling-day-ux.png", fullPage: true });
});

test("FR-07 Team keyboard navigation opens the exact selected time", async ({ page }) => {
  const state = await open(page, 1440, "DIRECTOR", "Team");
  // The shared entry appears once in each assignee's column, from one record.
  await expect(page.locator(".schedule-event").filter({ hasText: "Synthetic client" })).toHaveCount(
    2,
  );
  const hour = page.getByRole("button", {
    name: `Add schedule Jay Example ${dateLabel(businessDate())} 10:00 am`,
    exact: true,
  });
  await hour.focus();
  // Slots are 30 minutes; ArrowDown twice moves one hour.
  await page.keyboard.press("ArrowDown");
  await page.keyboard.press("ArrowDown");
  await page.keyboard.press("Enter");
  const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
  await expect(dialog.getByLabel("Date", { exact: true })).toHaveValue(businessDate());
  await expect(dialog.getByLabel("Start time", { exact: true })).toHaveValue("11:00");
  await expect(dialog.getByRole("checkbox", { name: "Jay Example", exact: true })).toBeChecked();
  expect(state.saves).toHaveLength(0);
});

test("AC-22 Team view distinguishes both occurrences of the autumn repeated hour", async ({
  page,
}) => {
  await open(page);
  await page.getByLabel("Calendar date", { exact: true }).fill("2026-04-05");
  await chooseView(page, "Team");
  const repeated = page.getByRole("button", {
    name: /Add schedule Jay Example 5 Apr 2026 02:00 am/,
  });
  await expect(repeated).toHaveCount(2);
  expect(await repeated.nth(0).getAttribute("aria-label")).not.toBe(
    await repeated.nth(1).getAttribute("aria-label"),
  );
  await repeated.nth(1).focus();
  await page.keyboard.press("Enter");
  const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
  await expect(dialog.getByLabel("Date", { exact: true })).toHaveValue("2026-04-05");
  await expect(dialog.getByLabel("Start time", { exact: true })).toHaveValue("02:00");
  await expect(
    dialog.getByRole("combobox", { name: "Start daylight-saving offset", exact: true }),
  ).toHaveValue("1");
});

test("AC-22 dragging into a missing spring hour preserves the original schedule", async ({
  page,
}) => {
  const state = await open(page, 1440, "DIRECTOR", "Month");
  state.entries[0]!.startsAt = wallInstant("2026-09-26T02:30");
  state.entries[0]!.endsAt = wallInstant("2026-09-26T03:30");
  await page.getByLabel("Calendar date", { exact: true }).fill("2026-09-26");
  // A date-only Month drop keeps the time of day, which does not exist on 27 September.
  await nativeDrag(
    page,
    page.locator(".schedule-event").first(),
    page.getByRole("button", { name: "Add schedule on 27 Sept 2026", exact: true }),
  );
  await expect(page.getByText(/That Auckland time does not exist/)).toBeVisible();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  expect(state.saves).toHaveLength(0);
  expect(state.entries[0]!.startsAt).toBe("2026-09-25T14:30:00.000Z");
});

test("FR-06 refresh updates the jobs queue and search alone does not dirty a new schedule", async ({
  page,
}) => {
  const state = await open(page);
  state.entries.push({
    ...state.entries[0]!,
    id: "00000000-0000-4000-8000-000000000503",
    jobId: OP_JOB,
  });
  await page.getByRole("button", { name: "Refresh calendar", exact: true }).click();
  await expect(page.getByRole("button", { name: /Operations client.*104 ·/ })).toHaveCount(0);
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  await contactSearch(page).fill("Lookup only");
  await expect(page.getByRole("option", { name: "Linked Xero customer" })).toBeVisible();
  // The first Escape closes the suggestions, the second the editor.
  await page.keyboard.press("Escape");
  await expect(page.getByRole("listbox")).toHaveCount(0);
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog", { name: "New schedule", exact: true })).toHaveCount(0);
});

test("FR-07 Enter in contact, quote or job search never submits a schedule", async ({ page }) => {
  const state = await open(page);
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
  await dialog.getByLabel("Customer name", { exact: true }).fill("Search client");
  await dialog.getByLabel("Contact details", { exact: true }).fill("021 123");
  await dialog.getByLabel("Site address", { exact: true }).fill("Synthetic street");
  await dialog.getByLabel("Appointment description", { exact: true }).fill("Visit");
  const contacts = contactSearch(dialog);
  await contacts.fill("Contact lookup");
  await contacts.press("Enter");
  await expect(dialog).toBeVisible();
  expect(state.saves).toHaveLength(0);
  await dialog.getByText("Reuse customer name from an existing quote", { exact: true }).click();
  const quotes = dialog.getByRole("combobox", {
    name: "Search quote number or customer",
    exact: true,
  });
  await quotes.fill("Quote lookup");
  await quotes.press("Enter");
  await expect(dialog).toBeVisible();
  expect(state.saves).toHaveLength(0);
  await dialog.getByRole("radio", { name: "Supply and installation", exact: true }).check();
  await dialog.getByRole("combobox", { name: "vWork job", exact: true }).click();
  await dialog.getByRole("option", { name: /104 · Operations client.*Unscheduled/ }).click();
  await expect(dialog.getByLabel("Start time", { exact: true })).toBeFocused();
  await dialog.getByRole("button", { name: "Change job", exact: true }).click();
  const jobs = dialog.getByRole("combobox", { name: "vWork job", exact: true });
  await jobs.fill("Job lookup");
  await jobs.press("Enter");
  await expect(dialog).toBeVisible();
  expect(state.saves).toHaveLength(0);
});

test("FR-07 dropping a queue job on an occupied card still opens conflict review", async ({
  page,
}) => {
  const state = await open(page);
  state.requireConflictAck = true;
  await nativeDrag(
    page,
    page.getByRole("button", { name: /Operations client.*104 ·/ }),
    page.locator(".schedule-event").first(),
  );
  const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
  await expect(dialog).toBeVisible();
  await dialog.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(
    dialog.getByRole("region", { name: "Scheduling conflicts", exact: true }),
  ).toBeFocused();
  await expect(
    dialog.getByRole("region", { name: "Scheduling conflicts", exact: true }),
  ).toBeInViewport();
  await dialog.getByRole("checkbox", { name: /I acknowledge these conflicts/ }).check();
  await dialog.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(dialog).toHaveCount(0);
});
test("AC-03 quoting form saves once and keeps both assignments", async ({ page }) => {
  const state = await open(page);
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  await linkContact(page);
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
test("contact link copies physical address and details, preserves visit edits and can be removed", async ({
  page,
}) => {
  const state = await open(page);
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  await contactSearch(page).fill("Linked");
  await page.getByRole("option", { name: "Linked Xero customer", exact: true }).click();
  await expect(page.getByLabel("Customer name", { exact: true })).toHaveValue(
    "Linked Xero customer",
  );
  await expect(page.getByRole("textbox", { name: "Contact details", exact: true })).toHaveValue(
    "Taylor Contact\ntaylor@example.invalid\n021 000 123",
  );
  await expect(page.getByRole("textbox", { name: "Site address", exact: true })).toHaveValue(
    "1 Visit Street Auckland 1010",
  );
  await expect(page.getByText(/Xero postal address: PO Box 123/)).toBeVisible();
  await page
    .getByRole("textbox", { name: "Site address", exact: true })
    .fill("Actual visit: 2 Site Road");
  await page.getByLabel("Appointment description", { exact: true }).fill("Inspect the actual site");
  await page.setViewportSize({ width: 390, height: 900 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.screenshot({ path: "../output/playwright/scheduling-contact.png", fullPage: true });
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.saves[0]?.xeroContactId).toBe(CONTACT);
  expect(state.saves[0]?.siteAddress).toBe("Actual visit: 2 Site Road");
  const saved = state.entries.find((e) => e.xeroContactId === CONTACT);
  if (!saved) throw new Error("Linked schedule missing");
  await openEntry(
    page,
    page.locator(".schedule-event").filter({ hasText: "Linked Xero customer" }).first(),
  );
  await expect(page.getByRole("textbox", { name: "Site address", exact: true })).toHaveValue(
    "Actual visit: 2 Site Road",
  );
  await page.getByRole("button", { name: "Remove contact link", exact: true }).click();
  await expect(page.getByRole("textbox", { name: "Site address", exact: true })).toHaveValue(
    "Actual visit: 2 Site Road",
  );
  await page.getByRole("button", { name: "Save changes", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.saves[1]?.xeroContactId).toBeNull();
  expect(state.saves[1]?.siteAddress).toBe("Actual visit: 2 Site Road");
});
test("AC-11 shared-entry drag opens a confirmation form and cancel preserves state", async ({
  page,
}) => {
  const state = await open(page);
  // Keep both employee rows visible so scrolling cannot move the source during the gesture.
  await page.setViewportSize({ width: 1440, height: 1200 });
  const entry = page.locator(".schedule-event").first();
  const slot = page.getByRole("button", { name: /^Add schedule on / }).last();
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

test("AC-04 AC-05 visit completion creates My Work preparation and quote linking closes it", async ({
  page,
}) => {
  const state = await open(page);
  await openEntry(page, page.locator(".schedule-event").first());
  await page.getByRole("button", { name: "Complete visit" }).click();
  await page.getByRole("button", { name: "Confirm completion" }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.completed).toBe(1);
  await openDestination(page, "My Work");
  await page.getByRole("link", { name: /Prepare quote · Synthetic client/ }).click();
  await expect(page.getByRole("heading", { name: "Prepare quote", exact: true })).toBeVisible();
  await page.getByRole("button", { name: /QU-SCHED · Synthetic client/ }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.entries[0]?.status).toBe("QUOTED");
  await openDestination(page, "My Work");
  // The queue has settled once its counts are numbers, and the finished task is gone.
  await expect(page.getByRole("button", { name: /^All work \d+$/ })).toBeVisible();
  await expect(page.getByRole("link", { name: /Prepare quote · Synthetic client/ })).toHaveCount(0);
});

test("AC-08 AC-09 operational add edit cancel keeps one job and one worker", async ({ page }) => {
  const state = await open(page);
  await page.getByRole("button", { name: /Operations client.*104 ·/ }).click();
  await expect(page.getByRole("checkbox", { name: "Alex Example", exact: true })).toBeChecked();
  const form = page.getByRole("dialog");
  await expect(form.getByText("1 Visit Street Auckland 1010")).toBeVisible();
  await expect(form.getByText("Taylor Contact 021 000 123")).toBeVisible();
  await expect(contactSearch(page)).toHaveCount(0);
  await expect(form.getByRole("textbox", { name: /Site address/ })).toHaveCount(0);
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  await openEntry(
    page,
    page.locator(".schedule-event").filter({ hasText: "Supply and installation · 104" }).first(),
  );
  await expect(page.getByText("Operational service", { exact: true })).toBeVisible();
  await expect(page.getByText(/Operational job status: Assigned/)).toBeVisible();
  const today = businessDate();
  await setPeriod(page.getByRole("dialog"), today, "10:00", "11:00");
  await page.getByRole("button", { name: "Save changes", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  await openEntry(
    page,
    page.locator(".schedule-event").filter({ hasText: "Supply and installation · 104" }).first(),
  );
  await page.getByRole("button", { name: "Cancel work period", exact: true }).click();
  await page
    .getByRole("dialog", { name: "Cancel this work period?" })
    .getByRole("button", { name: "Cancel work period", exact: true })
    .click();
  await expect(page.getByRole("button", { name: /Operations client.*104 ·/ })).toBeVisible();
  expect(state.saves).toHaveLength(2);
  for (const save of state.saves) {
    expect(save.jobId).toBe(OP_JOB);
    expect(save.employeeIds).toEqual([STAFF_A]);
    expect(save.xeroContactId).toBeNull();
    expect(save.contactDetails).toBe("Taylor Contact 021 000 123");
    expect(save.siteAddress).toBe("1 Visit Street Auckland 1010");
  }
  expect(state.cancelled).toBe(1);
  expect(state.entries.filter((e) => e.jobId === OP_JOB)).toHaveLength(1);
  expect(state.entries.find((e) => e.jobId === OP_JOB)?.customerName).toBe("Operations client");
});

test("FR-04 operational periods retain independent worker assignments", async ({ page }) => {
  const state = await open(page);
  await page.getByRole("button", { name: /Operations client.*104 ·/ }).click();
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "New schedule", exact: true });
  await dialog.getByRole("radio", { name: "Supply and installation", exact: true }).check();
  await dialog.getByRole("combobox", { name: "vWork job", exact: true }).click();
  await dialog.getByRole("option", { name: /104 · Operations client.*· Scheduled/ }).click();
  const tomorrow = addDays(businessDate(), 1);
  await setPeriod(dialog, tomorrow, "08:00", "09:00");
  await dialog.getByRole("checkbox", { name: "Jay Example", exact: true }).check();
  await dialog.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(dialog).toHaveCount(0);
  const periods = state.entries.filter((entry) => entry.jobId === OP_JOB);
  expect(periods).toHaveLength(2);
  expect(periods[0]!.id).not.toBe(periods[1]!.id);
  expect(periods[0]!.employeeIds).toEqual([STAFF_A]);
  expect(periods[1]!.employeeIds).toEqual([STAFF_A, OTHER]);
  expect(state.saves).toHaveLength(2);
});

test("AC-10 conflicts need explicit acknowledgement before the save succeeds", async ({ page }) => {
  const state = await open(page);
  state.requireConflictAck = true;
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  await linkContact(page);
  await page.getByLabel("Customer name", { exact: true }).fill("Conflict client");
  await page.getByLabel("Contact details", { exact: true }).fill("021 123");
  await page.getByLabel("Site address", { exact: true }).fill("Synthetic street");
  await page.getByLabel("Appointment description", { exact: true }).fill("Visit");
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByText(/Other entity commitment/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Save schedule", exact: true })).toBeDisabled();
  await page.getByRole("checkbox", { name: /I acknowledge these conflicts/ }).check();
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.saves).toHaveLength(2);
  expect(state.saves[1]?.acknowledgement).toBe("current-conflicts");
});

test("AC-11 successful native drag persists the whole shared entry", async ({ page }) => {
  const state = await open(page);
  const before = state.entries[0]!.startsAt;
  await page.setViewportSize({ width: 1440, height: 1200 });
  // The last day of the displayed week is today on Sundays. Choose a different day on every weekday.
  const slots = page.getByRole("button", { name: /^Add schedule on / });
  const target =
    new Date(`${businessDate()}T12:00:00Z`).getUTCDay() === 1 ? slots.last() : slots.first();
  await nativeDrag(page, page.locator(".schedule-event").first(), target);
  await expect(page.getByRole("heading", { name: "Schedule details" })).toBeVisible();
  await page.getByRole("button", { name: "Save changes", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.saves[0]?.employeeIds).toEqual([STAFF_A, OTHER]);
  expect(state.entries).toHaveLength(1);
  expect(state.entries[0]?.startsAt).not.toBe(before);
});

test("FR-07 native duration resize changes the shared end without moving its start", async ({
  page,
}) => {
  const state = await open(page);
  await page.setViewportSize({ width: 1440, height: 1800 });
  await page.getByRole("button", { name: "Day", exact: true }).click();
  const start = state.entries[0]!.startsAt;
  const today = businessDate();
  await nativeDrag(
    page,
    page.getByRole("button", { name: "Change duration Synthetic client", exact: true }).first(),
    page.getByRole("button", {
      name: `Add schedule on ${dateLabel(today)} 10:00 am`,
      exact: true,
    }),
  );
  await expect(page.getByRole("heading", { name: "Schedule details" })).toBeVisible();
  await page.getByRole("button", { name: "Save changes", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.saves[0]?.startsAt).toBe(start);
  // SCHED-CAL-09: the end follows the 15-minute block under the pointer (10:00 + 12 px ≈ 10:12).
  expect(localInput(String(state.saves[0]?.endsAt))).toBe(`${today}T10:15`);
  expect(state.saves[0]?.employeeIds).toEqual([STAFF_A, OTHER]);
});

test("AC-12 AC-13 Standard user can create a future shared visit but cannot edit it", async ({
  page,
}) => {
  const state = await open(page, 1440, "STANDARD_USER");
  await expect(page.locator(".schedule-event").first()).toHaveAttribute("draggable", "false");
  await page.locator(".schedule-event").first().click();
  await expect(page.getByText(/View only/)).toBeVisible();
  await page.getByRole("button", { name: "Open details", exact: true }).click();
  await expect(page.getByRole("button", { name: "Save schedule", exact: true })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Complete visit" })).toBeEnabled();
  await page.getByRole("button", { name: "Back to calendar" }).click();
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  await linkContact(page);
  await page.getByLabel("Customer name", { exact: true }).fill("Future client");
  await page.getByLabel("Contact details", { exact: true }).fill("021 123");
  await page.getByLabel("Site address", { exact: true }).fill("Synthetic street");
  await page.getByLabel("Appointment description", { exact: true }).fill("Visit");
  const tomorrow = addDays(businessDate(), 1);
  await setPeriod(page.getByRole("dialog"), tomorrow, "08:00", "09:00");
  await page.getByRole("checkbox", { name: "Jay Example", exact: true }).check();
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.saves[0]?.employeeIds).toEqual([STAFF_A, OTHER]);
  // Tomorrow is in the next displayed week when today is Sunday.
  if (new Date(`${businessDate()}T12:00:00Z`).getUTCDay() === 0)
    await page.getByRole("button", { name: "Next", exact: true }).click();
  await openEntry(
    page,
    page.locator(".schedule-event").filter({ hasText: "Future client" }).first(),
  );
  await expect(page.getByRole("button", { name: "Save schedule", exact: true })).toHaveCount(0);
});

test("FR-04 FR-07 several work periods are planned in one form and a further one reuses details", async ({
  page,
}) => {
  const state = await open(page);
  await page.getByRole("button", { name: /Operations client.*104 ·/ }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByRole("button", { name: "4 h", exact: true }).click();
  await dialog.getByRole("button", { name: "Add work period", exact: true }).click();
  await expect(dialog.getByText("1 Visit Street Auckland 1010")).toBeVisible();
  await expect(dialog.getByRole("textbox", { name: /Site address/ })).toHaveCount(0);
  await page.screenshot({ path: "../output/playwright/scheduling-editor-periods.png" });
  await dialog.getByRole("button", { name: "Save 2 work periods", exact: true }).click();
  await expect(dialog).toHaveCount(0);
  expect(state.saves).toHaveLength(2);
  expect(localInput(String(state.saves[1]?.startsAt))).toBe(`${addDays(businessDate(), 1)}T08:00`);
  expect(localInput(String(state.saves[1]?.endsAt))).toBe(`${addDays(businessDate(), 1)}T12:00`);

  await page
    .locator(".schedule-event")
    .filter({ hasText: "Supply and installation · 104" })
    .first()
    .click();
  await dialog.getByRole("button", { name: "Add another work period", exact: true }).click();
  const next = page.getByRole("dialog", { name: "New schedule", exact: true });
  await expect(next.getByRole("checkbox", { name: "Alex Example", exact: true })).toBeChecked();
  await expect(next.getByText("1 Visit Street Auckland 1010")).toBeVisible();
  expect(state.saves.map((save) => save.siteAddress)).toEqual([
    "1 Visit Street Auckland 1010",
    "1 Visit Street Auckland 1010",
  ]);
  await page.keyboard.press("Escape");
  await expect(page.getByRole("button", { name: "New schedule", exact: true })).toBeFocused();
});

/** SCHED-ACT: comparable before/after screenshots for the PR, captured only when SCHED_ACT_SHOTS is set. */
for (const [name, width, height] of [
  ["desktop", 1440, 900],
  ["tablet", 768, 1024],
  ["mobile", 390, 844],
] as const) {
  test(`SCHED-ACT screenshot schedule details ${name}`, async ({ page }) => {
    const label = process.env.SCHED_ACT_SHOTS;
    test.skip(!label, "Screenshots are captured only on request.");
    await open(page, width);
    await page.setViewportSize({ width, height });
    await openEntry(page, page.locator(".schedule-event").first());
    await page.getByRole("dialog").waitFor();
    await page.waitForTimeout(300);
    const dir = "../docs/ui/schedule-actions-header";
    await page.screenshot({ path: `${dir}/${label}-details-${name}.png` });
    await page.locator(".schedule-body").evaluate((el) => (el.scrollTop = el.scrollHeight));
    await page.waitForTimeout(200);
    await page.screenshot({ path: `${dir}/${label}-details-${name}-bottom.png` });
    const complete = page.getByRole("button", { name: "Complete visit" });
    if (label === "after" && (await complete.isEnabled().catch(() => false))) {
      await complete.click();
      await page.waitForTimeout(200);
      await page.screenshot({ path: `${dir}/${label}-confirm-${name}.png` });
    }
  });
}

for (const width of [1440, 375])
  test(`FR-01 a breakdown booking shows why its vWork job is missing and can be retried at ${width}px`, async ({
    page,
  }) => {
    const state = await open(page, width);
    const day = addDays(businessDate(), 0);
    state.entries = [
      {
        ...state.entries[0]!,
        kind: "OPERATIONAL",
        jobType: "BREAKDOWN",
        bookingId: state.entries[0]!.id,
        bookingStatus: "FAILED",
        responsibleId: null,
        syncStatus: "FAILED",
        syncError: "VWORK_TEMPLATE_REQUIRED",
        serviceRequestId: "00000000-0000-4000-8000-000000000901",
        serviceRequestReference: "SR-0001",
        startsAt: wallInstant(`${day}T09:00`),
        endsAt: wallInstant(`${day}T10:00`),
      },
    ];
    await page.reload();
    await page.route("**/api/v1/scheduling/*/vwork-job", (route) =>
      route.fulfill({
        json: { ...state.entries[0], jobId: OP_JOB, externalJobId: "104", syncStatus: "SYNCED" },
      }),
    );
    await expect(page.getByRole("button", { name: "New schedule", exact: true })).toBeVisible();
    await openEntry(
      page,
      page.getByRole("button", { name: /^Breakdown · Synthetic client/ }).first(),
    );
    const dialog = page.getByRole("dialog", { name: "Schedule details", exact: true });
    await expect(dialog.getByText(/No vWork template is chosen for breakdown work/)).toBeVisible();
    await expect(dialog.getByRole("button", { name: "Complete visit" })).toHaveCount(0);
    expect(
      await dialog
        .locator(".schedule-body")
        .evaluate((element) => element.scrollWidth <= element.clientWidth),
    ).toBe(true);
    await page.screenshot({ path: `../output/playwright/booking-breakdown-${width}.png` });
    await dialog.getByRole("button", { name: "Create vWork job", exact: true }).click();
    await expect(dialog).toHaveCount(0);
    await expect(page.getByText("vWork job created.").first()).toBeVisible();
    await page.getByRole("button", { name: "New schedule", exact: true }).click();
    const fresh = page.getByRole("dialog", { name: "New schedule", exact: true });
    await fresh.getByRole("radio", { name: "Breakdown", exact: true }).check();
    await fresh.getByRole("button", { name: "Save schedule", exact: true }).click();
    await expect(fresh.getByText("Choose the service request for this work.")).toBeVisible();
    await page.screenshot({ path: `../output/playwright/booking-new-${width}.png` });
  });
