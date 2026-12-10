import { expect, test, type Page } from "@playwright/test";
import { greenLane, signIn, ENTITY_A, STAFF_A } from "./support/green-lane";
import { addDays, businessDate, localInput, wallInstant } from "../src/scheduling/calendarModel";
import type { ScheduleEntry } from "../src/scheduling/contracts";
import type { Role } from "../src/api/contracts";

const OTHER = "00000000-0000-4000-8000-000000000021";
const OP_JOB = "00000000-0000-4000-8000-000000000601";
const QUOTE = "00000000-0000-4000-8000-000000000701";
const CONTACT = "00000000-0000-4000-8000-000000000801";
async function open(page: Page, width = 1440, role: Role = "DIRECTOR") {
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
            syncStatus: "FAILED",
            syncError: "VWORK_SCHEDULING_UNSUPPORTED",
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
  await page
    .getByRole("navigation", { name: "Main navigation" })
    .getByRole("button", { name: "Scheduling", exact: true })
    .click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  return state;
}

async function nativeDrag(
  page: Page,
  source: ReturnType<Page["locator"]>,
  target: ReturnType<Page["locator"]>,
) {
  await target.scrollIntoViewIfNeeded();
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
test("contact link copies physical address and details, preserves visit edits and can be removed", async ({
  page,
}) => {
  const state = await open(page);
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  await page.getByLabel("Search Xero contacts", { exact: true }).fill("Linked");
  await page.getByRole("button", { name: "Linked Xero customer", exact: true }).click();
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
  await page.locator(".schedule-event").filter({ hasText: "Linked Xero customer" }).first().click();
  await expect(page.getByRole("textbox", { name: "Site address", exact: true })).toHaveValue(
    "Actual visit: 2 Site Road",
  );
  await page.getByRole("button", { name: "Remove contact link", exact: true }).click();
  await expect(page.getByRole("textbox", { name: "Site address", exact: true })).toHaveValue(
    "Actual visit: 2 Site Road",
  );
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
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

test("AC-04 AC-05 visit completion creates My Work preparation and quote linking closes it", async ({
  page,
}) => {
  const state = await open(page);
  await page.locator(".schedule-event").first().click();
  await page.getByRole("button", { name: "Mark visit complete" }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.completed).toBe(1);
  await page
    .getByRole("navigation", { name: "Main navigation" })
    .getByRole("button", { name: "My Work", exact: true })
    .click();
  await page.getByRole("button", { name: /Prepare quote · Synthetic client/ }).click();
  await expect(page.getByRole("heading", { name: "Prepare quote", exact: true })).toBeVisible();
  await page.getByRole("button", { name: /QU-SCHED · Synthetic client/ }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.entries[0]?.status).toBe("QUOTED");
  await page
    .getByRole("navigation", { name: "Main navigation" })
    .getByRole("button", { name: "My Work", exact: true })
    .click();
  await expect(page.getByText("No quotes are awaiting your preparation.")).toBeVisible();
});

test("AC-08 AC-09 operational add edit cancel keeps one job and one worker", async ({ page }) => {
  const state = await open(page);
  await page
    .getByRole("button", { name: "104 · Operations client · Unscheduled", exact: true })
    .click();
  await expect(page.getByRole("radio", { name: "Alex Example", exact: true })).toBeChecked();
  await page.getByLabel("Search Xero contacts", { exact: true }).fill("Linked");
  await page.getByRole("button", { name: "Linked Xero customer", exact: true }).click();
  await expect(
    page.getByRole("textbox", { name: "Site address (optional)", exact: true }),
  ).toHaveValue("1 Visit Street Auckland 1010");
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  await page.locator(".schedule-event").filter({ hasText: "Job · 104" }).first().click();
  await expect(page.getByText("Operational service", { exact: true })).toBeVisible();
  await expect(page.getByText(/Operational job status: Assigned/)).toBeVisible();
  const today = businessDate();
  await page.getByLabel("Start (Auckland)", { exact: true }).fill(`${today}T10:00`);
  await page.getByLabel("End (Auckland)", { exact: true }).fill(`${today}T11:00`);
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  await page.locator(".schedule-event").filter({ hasText: "Job · 104" }).first().click();
  page.once("dialog", (d) => d.accept());
  await page.getByRole("button", { name: "Cancel commitment", exact: true }).click();
  await expect(
    page.getByRole("button", { name: "104 · Operations client · Unscheduled", exact: true }),
  ).toBeVisible();
  expect(state.saves).toHaveLength(2);
  for (const save of state.saves) {
    expect(save.jobId).toBe(OP_JOB);
    expect(save.employeeIds).toEqual([STAFF_A]);
    expect(save.xeroContactId).toBe(CONTACT);
    expect(save.siteAddress).toBe("1 Visit Street Auckland 1010");
  }
  expect(state.cancelled).toBe(1);
  expect(state.entries.filter((e) => e.jobId === OP_JOB)).toHaveLength(1);
  expect(state.entries.find((e) => e.jobId === OP_JOB)?.customerName).toBe("Operations client");
});

test("AC-10 conflicts need explicit acknowledgement before the save succeeds", async ({ page }) => {
  const state = await open(page);
  state.requireConflictAck = true;
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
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
  await nativeDrag(
    page,
    page.locator(".schedule-event").first(),
    page.getByRole("button", { name: /Add schedule Jay Example/ }).last(),
  );
  await expect(page.getByRole("heading", { name: "Schedule details" })).toBeVisible();
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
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
    page.getByRole("button", { name: `Add schedule Jay Example ${today}T10:00`, exact: true }),
  );
  await expect(page.getByRole("heading", { name: "Schedule details" })).toBeVisible();
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.saves[0]?.startsAt).toBe(start);
  expect(localInput(String(state.saves[0]?.endsAt))).toBe(`${today}T11:00`);
  expect(state.saves[0]?.employeeIds).toEqual([STAFF_A, OTHER]);
});

test("AC-12 AC-13 Standard user can create a future shared visit but cannot edit it", async ({
  page,
}) => {
  const state = await open(page, 1440, "STANDARD_USER");
  await page.locator(".schedule-event").first().click();
  await expect(page.getByRole("button", { name: "Save schedule", exact: true })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Mark visit complete" })).toBeEnabled();
  await page.getByRole("button", { name: "Back to calendar" }).click();
  await page.getByRole("button", { name: "New schedule", exact: true }).click();
  await page.getByLabel("Customer name", { exact: true }).fill("Future client");
  await page.getByLabel("Contact details", { exact: true }).fill("021 123");
  await page.getByLabel("Site address", { exact: true }).fill("Synthetic street");
  await page.getByLabel("Appointment description", { exact: true }).fill("Visit");
  const tomorrow = addDays(businessDate(), 1);
  await page.getByLabel("Start (Auckland)", { exact: true }).fill(`${tomorrow}T08:00`);
  await page.getByLabel("End (Auckland)", { exact: true }).fill(`${tomorrow}T09:00`);
  await page.getByRole("checkbox", { name: "Jay Example", exact: true }).check();
  await page.getByRole("button", { name: "Save schedule", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Scheduling", exact: true })).toBeVisible();
  expect(state.saves[0]?.employeeIds).toEqual([STAFF_A, OTHER]);
  await page.locator(".schedule-event").filter({ hasText: "Future client" }).first().click();
  await expect(page.getByRole("button", { name: "Save schedule", exact: true })).toHaveCount(0);
});
