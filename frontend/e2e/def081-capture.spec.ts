import { expect, test } from "@playwright/test";
import { greenLane, signIn, ENTITY_A, ENTITY_B } from "./support/green-lane";

for (const width of [320, 375, 390, 430, 768, 1024, 1440]) {
  test(`DEF-081 workspace reflows at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await greenLane(page);
    await signIn(page, "mywork");
    await expect(page.getByLabel("Entity", { exact: true })).toBeVisible();
    await page.getByLabel("Entity", { exact: true }).selectOption(ENTITY_B);
    await expect(page.getByLabel("Entity", { exact: true })).toHaveValue(ENTITY_B);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    );
    if (width < 768) {
      const shellHeader = await page.locator(".context-bar").boundingBox();
      expect(shellHeader?.y).toBe(0);
      expect(shellHeader?.height).toBeLessThanOrEqual(120);
      const action = page.getByRole("button", { name: "New Request" });
      const connection = page.getByLabel("Selected entity Xero connection");
      await expect(action).toBeVisible();
      await expect(connection.locator("summary")).toBeVisible();
      const actionBox = await action.boundingBox();
      const connectionBox = await connection.boundingBox();
      expect(actionBox!.height).toBeGreaterThanOrEqual(44);
      expect(connectionBox!.y + connectionBox!.height).toBeLessThanOrEqual(actionBox!.y);
      await page.getByText("Sync", { exact: true }).click();
      await expect(page.getByText(/Last successful sync:/).filter({ visible: true })).toBeVisible();
      await expect(page.getByRole("button", { name: "Sync Workflows" })).toBeVisible();
    }
    if (width === 390 || width === 1440) {
      await page.getByLabel("Entity", { exact: true }).selectOption(ENTITY_A);
      if (width === 390) await page.getByLabel("Workflow sync details").click();
      await page.screenshot({ path: `../output/def081/after-${width}.png` });
    }
  });
}

test("DEF-081 mobile account and connection details remain accessible", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await greenLane(page);
  await signIn(page, "mywork");
  const connection = page.getByLabel("Selected entity Xero connection");
  const summary = connection.locator("summary");
  await expect(summary).toContainText("Connected to Xero");
  await expect(connection.getByText(/Connection last confirmed/)).toBeHidden();
  await summary.click();
  await expect(connection.getByText(/Connection last confirmed/)).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(summary).toBeFocused();
  await page.getByRole("button", { name: "More", exact: true }).click();
  await expect(
    page
      .getByRole("navigation", { name: "Mobile navigation" })
      .getByText("Signed in as", { exact: false }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Sign out", exact: true }).click();
  await expect(page.getByLabel("Email", { exact: true })).toBeVisible();
});
