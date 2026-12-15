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
