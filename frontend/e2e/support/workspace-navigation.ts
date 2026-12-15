import type { Page } from "@playwright/test";

export async function openDestination(page: Page, name: string) {
  const mobile = page.getByRole("navigation", { name: "Mobile navigation" });
  const desktop = page.getByRole("navigation", { name: "Main navigation" });
  const nav = mobile.or(desktop);
  const destination = nav.getByRole("button", { name, exact: true });
  if ((await mobile.isVisible()) && !(await destination.isVisible())) {
    await mobile.getByRole("button", { name: "More", exact: true }).click();
  }
  await destination.click();
}
