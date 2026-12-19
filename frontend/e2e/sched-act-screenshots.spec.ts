import { test } from "@playwright/test";
import { greenLane, signIn } from "./support/green-lane";

/**
 * SCHED-ACT: comparable before/after screenshots for the PR. Set SCHED_ACT_SHOTS to "before" or "after".
 */
const label = process.env.SCHED_ACT_SHOTS;
const dir = "../docs/ui/schedule-actions-header";
const sizes = [
  ["desktop", 1440, 900],
  ["tablet", 768, 1024],
  ["mobile", 390, 844],
] as const;

test.describe("SCHED-ACT screenshots", () => {
  test.skip(!label, "Screenshots are captured only on request.");

  for (const [name, width, height] of sizes) {
    test(`header ${name}`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await greenLane(page);
      await signIn(page, "mywork");
      await page.getByLabel("Entity", { exact: true }).waitFor();
      await page.waitForTimeout(400);
      await page.screenshot({
        path: `${dir}/${label}-header-${name}.png`,
        clip: { x: 0, y: 0, width, height: Math.min(height, 200) },
      });
    });
  }
});
