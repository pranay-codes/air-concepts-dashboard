import { expect, test } from "@playwright/test";
import { ENTITY_A, ENTITY_B, greenLane, signIn } from "./support/green-lane";

for (const width of [390, 1440]) {
  test(`GL-10 My Work entity and detail journey at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    const state = await greenLane(page, "STANDARD_USER");
    const settings = state.modules.find((module) => module.id === "settings");
    if (!settings) throw new Error("Synthetic settings permission is missing");
    settings.level = "READ_WRITE";
    await signIn(page, "mywork");
    await expect(page.getByRole("button", { name: "Follow Up Quote Q-A" })).toBeVisible();
    // DEF-014: the header shows one line; each system's times open from it.
    const xero = page.getByRole("group", { name: "Xero data" });
    await expect(page.getByText("Xero: Not synced")).toBeVisible();
    await expect(xero).toBeHidden();
    await page.getByText("Sync time unknown", { exact: true }).click();
    await expect(xero.getByText("Not synced", { exact: true })).toBeVisible();
    if (width < 768) await page.getByLabel("Workflow sync details").click();
    await page.getByRole("button", { name: "Sync Workflows" }).click();
    await expect
      .poll(() =>
        state.requests.some(
          (request) =>
            request.path === `/api/v1/entities/${ENTITY_A}/sync` &&
            request.method === "POST" &&
            request.authorized,
        ),
      )
      .toBe(true);
    await page.getByLabel("Entity", { exact: true }).selectOption("__all__");
    await expect(page.getByRole("button", { name: "Follow Up Quote Q-B" })).toBeVisible();
    await page.getByRole("button", { name: "Follow Up Quote Q-B" }).click();
    await expect(page.getByLabel("Entity", { exact: true })).toHaveValue(ENTITY_B);
    await expect(page.getByRole("heading", { name: "Q-B", exact: true })).toBeVisible();
    await expect(page.getByLabel("Follow-up date")).toBeFocused();
    await page.getByRole("button", { name: "Back to My Work" }).click();
    await expect(page.getByLabel("Entity", { exact: true })).toHaveValue("__all__");
    await expect(page.getByRole("button", { name: "Follow Up Quote Q-B" })).toBeFocused();
    expect(
      state.requests
        .filter((request) => request.path.includes("work-items"))
        .every((request) => request.authorized),
    ).toBe(true);
    expect(
      state.requests.some(
        (request) => new URLSearchParams(request.query).get("entityId") === ENTITY_A,
      ),
    ).toBe(true);
  });
}

test("DEF-087 revoking My Work clears the currently displayed protected screen", async ({
  page,
}) => {
  const state = await greenLane(page, "STANDARD_USER");
  await signIn(page, "mywork");
  await expect(page.getByRole("button", { name: "Follow Up Quote Q-A" })).toBeVisible();
  const myWork = state.modules.find((module) => module.id === "mywork");
  if (!myWork) throw new Error("Synthetic My Work permission is missing");
  myWork.level = "NO_ACCESS";
  await page.evaluate(() => window.dispatchEvent(new Event("focus")));
  await expect(page.getByRole("button", { name: "Follow Up Quote Q-A" })).toHaveCount(0);
  await expect(
    page.getByRole("navigation", { name: "Main navigation" }).getByText("My Work"),
  ).toHaveCount(0);
});
