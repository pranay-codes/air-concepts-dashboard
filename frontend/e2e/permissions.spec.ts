import { expect, test, type Page } from "@playwright/test";
import { greenLane, signIn } from "./support/green-lane";
import { openDestination } from "./support/workspace-navigation";

/**
 * DEF-087: Permissions screen at desktop, tablet and mobile widths. Set PERMISSION_SHOTS to a label such as
 * "before" or "after" to capture comparable screenshots into docs/ui/permissions.
 */
const label = process.env.PERMISSION_SHOTS;
const dir = "../docs/ui/permissions";
const modules = [
  ["overview", "Overview", "Workspace"],
  ["mywork", "My Work", "Workspace"],
  ["requests", "Service Requests", "Service"],
  ["quotes", "Quotes", "Service"],
  ["vwork_jobs", "Service jobs (vWork jobs)", "Service"],
  ["scheduling", "Scheduling", "Service"],
  ["invoices", "Invoices", "Finance"],
  ["forecast", "Financial Forecasting", "Finance"],
  ["settings", "Settings", "Administration"],
] as const;
const people = [
  ["Alex Example", "DIRECTOR"],
  ["Jay Example", "FINANCIAL_ADMIN"],
  ["Sam Rivera", "STANDARD_USER"],
  ["Priya Natarajan", "STANDARD_USER"],
  ["Tom Walker", "STANDARD_USER"],
  ["Mere Tane", "STANDARD_USER"],
  ["Upul Silva", "STANDARD_USER"],
] as const;
const levels = ["READ_WRITE", "READ_ONLY", "NO_ACCESS"] as const;
const matrix = {
  modules: modules.map(([id, label, group]) => ({ id, label, group })),
  users: people.map(([displayName, role], u) => ({
    id: `00000000-0000-4000-8000-00000000a${String(u).padStart(3, "0")}`,
    displayName,
    role,
    active: u !== 6,
    modules: modules.map(([id, label, group], m) => ({
      id,
      label,
      group,
      level: role === "DIRECTOR" ? "READ_WRITE" : levels[(u + m) % 3],
    })),
  })),
};

async function open(page: Page, width: number, height: number) {
  await page.setViewportSize({ width, height });
  await greenLane(page);
  await page.route("https://synthetic-api.example.invalid/api/v1/permissions", (route) =>
    route.fulfill({ json: matrix }),
  );
  await signIn(page, "mywork");
  await openDestination(page, "Settings");
  await page.getByRole("button", { name: "Permissions", exact: true }).click();
  await page.getByRole("heading", { name: "Permissions", exact: true }).waitFor();
  await page.waitForTimeout(400);
}

for (const [name, width, height] of [
  ["desktop", 1440, 900],
  ["tablet", 820, 1100],
  ["mobile", 390, 844],
] as const) {
  test(`DEF-087 permissions ${name}`, async ({ page }) => {
    await open(page, width, height);
    if (label) await page.screenshot({ path: `${dir}/${label}-${name}.png` });
    await expect(page.getByRole("heading", { name: "Permissions", exact: true })).toBeVisible();
    if (label) return;
    // No horizontal page overflow; only the matrix region may scroll sideways.
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    );
    // WCAG 2.2 AA 2.5.8: every visible control in the permissions section is at least 24px square.
    const small = await page.locator("#permissions-title").evaluate((title) => {
      const section = title.closest("section")!;
      return [
        ...section.querySelectorAll<HTMLElement>("button, input, select, [role=menuitemradio]"),
      ]
        .filter((el) => el.offsetParent !== null)
        .map((el) => ({ el, box: el.getBoundingClientRect() }))
        .filter(({ box }) => box.width < 24 || box.height < 24)
        .map(({ el }) => el.outerHTML.slice(0, 80));
    });
    expect(small).toEqual([]);
  });
}
