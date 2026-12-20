import { expect, test } from "@playwright/test";
import { ENTITY_A, ENTITY_B, greenLane, signIn } from "./support/green-lane";

for (const width of [390, 1440]) {
  test(`GL-10 My Work entity and detail journey at ${width}px`, async ({ page }) => {
    test.setTimeout(25000);
    page.on("console", (m) => console.log("DIAG console", m.type(), m.text()));
    setTimeout(
      () =>
        void page
          .evaluate(() => {
            const b = [...document.querySelectorAll("button")].find((x) => /Back to My Work/.test(x.textContent ?? ""));
            if (!b) return "NO BUTTON";
            const r = b.getBoundingClientRect();
            const hit = document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2);
            return JSON.stringify({ rect: [r.x, r.y, r.width, r.height], vh: innerHeight, vw: innerWidth, scrollY, disabled: (b as HTMLButtonElement).disabled, hit: hit?.outerHTML.slice(0, 300), hitIsBtn: hit === b || b.contains(hit), toasts: document.querySelector(".toaster")?.outerHTML.slice(0, 600) });
          })
          .then((t) => console.log("DIAG HIT " + t))
          .catch((e) => console.log("DIAG ERR " + e)),
      22000,
    );
    await page.setViewportSize({ width, height: 900 });

    console.log("DIAG step 0");
    const state = await greenLane(page, "STANDARD_USER");

    console.log("DIAG step 1");
    const settings = state.modules.find((module) => module.id === "settings");

    console.log("DIAG step 2");
    if (!settings) throw new Error("Synthetic settings permission is missing");

    console.log("DIAG step 3");
    settings.level = "READ_WRITE";

    console.log("DIAG step 4");
    await signIn(page, "mywork");

    console.log("DIAG step 5");
    await expect(page.getByRole("button", { name: "Follow Up Quote Q-A" })).toBeVisible();
    // DEF-014: the header shows one line; each system's times open from it.
    const xero = page.getByRole("group", { name: "Xero data" });

    console.log("DIAG step 6");
    await expect(page.getByText("Xero: Not synced")).toBeVisible();

    console.log("DIAG step 7");
    await expect(xero).toBeHidden();

    console.log("DIAG step 8");
    await page.getByText("Sync time unknown", { exact: true }).click();

    console.log("DIAG step 9");
    await expect(xero.getByText("Not synced", { exact: true })).toBeVisible();

    console.log("DIAG step 10");
    if (width < 768) await page.getByLabel("Workflow sync details").click();

    console.log("DIAG step 11");
    await page.getByRole("button", { name: "Sync Workflows" }).click();

    console.log("DIAG step 12");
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

    console.log("DIAG step 13");
    await page.getByLabel("Entity", { exact: true }).selectOption("__all__");

    console.log("DIAG step 14");
    await expect(page.getByRole("button", { name: "Follow Up Quote Q-B" })).toBeVisible();

    console.log("DIAG step 15");
    await page.getByRole("button", { name: "Follow Up Quote Q-B" }).click();

    console.log("DIAG step 16");
    await expect(page.getByLabel("Entity", { exact: true })).toHaveValue(ENTITY_B);

    console.log("DIAG step 17");
    await expect(page.getByRole("heading", { name: "Q-B", exact: true })).toBeVisible();

    console.log("DIAG step 18");
    await expect(page.getByLabel("Follow-up date")).toBeFocused();

    console.log("DIAG step 19");
    await page.getByRole("button", { name: "Back to My Work" }).click();

    console.log("DIAG step 20");
    await expect(page.getByLabel("Entity", { exact: true })).toHaveValue("__all__");

    console.log("DIAG step 21");
    await expect(page.getByRole("button", { name: "Follow Up Quote Q-B" })).toBeFocused();

    console.log("DIAG step 22");
    expect(
      state.requests
        .filter((request) => request.path.includes("work-items"))
        .every((request) => request.authorized),
    ).toBe(true);

    console.log("DIAG step 23");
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
