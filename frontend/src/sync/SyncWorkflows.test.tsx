import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { Profile, WorkflowSyncStatus } from "../api/contracts";
import { testApi } from "../test/api";
import { ENTITY_A, ENTITY_B, entities, profile } from "../test/fixtures";
import { Workspace } from "../workspace/Workspace";

const ITEM = "00000000-0000-4000-8000-000000000010";
const RUN = "00000000-0000-4000-8000-000000000090";
const BEFORE = "2026-11-20T00:00:00Z";
const AFTER = "2026-11-21T00:00:00Z";
const POLL = { timeout: 6000 };

const row = (entityId: string) => ({
  id: ITEM,
  entityId,
  entityName: "First entity",
  xeroQuoteId: "00000000-0000-4000-8000-000000000011",
  quoteNumber: "Q-100",
  customerName: "Example",
  xeroQuoteStatus: "SENT",
  stage: "QUOTED",
  stageEnteredAt: "2026-11-19T00:00:00Z",
  daysInStage: 0,
  late: false,
  nextAction: "FOLLOW_UP",
  flags: [],
  attention: [],
  version: 0,
});
const status = (entityId: string, extra: Partial<WorkflowSyncStatus> = {}): WorkflowSyncStatus => ({
  entityId,
  state: "IDLE",
  canSync: true,
  steps: [],
  lastSuccessfulAt: BEFORE,
  ...extra,
});
const problem = (code: string, httpStatus: number) =>
  new Response(JSON.stringify({ code }), {
    status: httpStatus,
    headers: { "Content-Type": "application/problem+json" },
  });

/** A workspace whose sync endpoint answers from `get` and `post`; everything else is quiet page data. */
function open({
  role = profile.role,
  grant,
  get = (id: string) => status(id) as unknown,
  post = (id: string) => status(id, { state: "SUCCEEDED", runId: RUN }) as unknown,
}: {
  role?: Profile["role"];
  grant?: "requests" | "forecast" | "settings";
  get?: (entityId: string) => unknown;
  post?: (entityId: string) => unknown;
} = {}) {
  const { api, fetcher } = testApi((url, init) => {
    const sync = /^\/api\/v1\/entities\/([^/]+)\/sync$/.exec(url.pathname);
    if (sync) return init?.method === "POST" ? post(sync[1]!) : get(sync[1]!);
    const entityId = url.pathname.split("/")[4] ?? ENTITY_A;
    if (url.pathname.endsWith("/xero")) return { entityId, status: "CONNECTED" };
    if (url.pathname.endsWith("/green-line/sync")) return { entityId, xero: {}, vwork: {} };
    if (url.pathname.endsWith("/staff")) return [];
    if (url.pathname.endsWith("/work-items"))
      return { items: [row(entityId)], page: 1, pageSize: 25, total: 1, totalPages: 1 };
    if (url.pathname.endsWith(`/work-items/${ITEM}`))
      return {
        summary: row(entityId),
        notes: "Original note",
        vwork: { reportStatus: "NOT_APPLICABLE", searchState: "NOT_CHECKED" },
        invoice: {},
        links: {},
        events: [],
        operations: [],
        allowedActions: ["EDIT_NOTES"],
      };
    return {
      needsAction: [row(ENTITY_A)],
      waiting: [],
      needsAttention: [],
      vworkJobs: [],
      generatedAt: BEFORE,
      truncated: false,
    };
  });
  if (grant) {
    vi.mocked(api.effectiveModules).mockResolvedValue([
      { id: "mywork", label: "My Work", group: "Workspace", level: "READ_WRITE" },
      { id: grant, label: grant, group: "Test", level: "READ_WRITE" },
    ]);
  }
  render(
    <Workspace
      api={api}
      entities={entities}
      profile={{ ...profile, role }}
      onSignOut={vi.fn()}
      onAccessDenied={vi.fn()}
      onEntitiesChanged={vi.fn()}
    />,
  );
  const calls = (match: (url: string) => boolean, method = "GET") =>
    fetcher.mock.calls.filter(
      ([url, init]) => init?.method === method && match(new URL(String(url), "https://x").pathname),
    );
  return {
    fetcher,
    posts: () =>
      calls(
        (path) => /\/entities\/[^/]+\/sync$/.test(path) && !path.includes("green-line"),
        "POST",
      ).map(([url]) => String(url).split("/entities/")[1]!.split("/")[0]!),
    workLoads: () => calls((path) => path.endsWith("my-work")).length,
    detailLoads: () => calls((path) => path.endsWith(`/work-items/${ITEM}`)).length,
  };
}
const button = () => screen.findByRole("button", { name: "Sync Workflows" });
/** The toast announcing the outcome of a sync. */
const result = () =>
  waitFor(() => {
    const toast = document.querySelector<HTMLElement>(".toaster .toast");
    if (!toast) throw new Error("No notification yet");
    return toast;
  }, POLL);
const header = () => document.querySelector<HTMLElement>(".context-bar")!;

beforeEach(() => localStorage.clear());

describe("GL-SYNC-10 global Sync Workflows", () => {
  it.each(["requests", "forecast"] as const)(
    "DEF-087 shows sync for a Standard User with %s write access",
    async (grant) => {
      open({ role: "STANDARD_USER", grant });
      expect(await button()).toBeEnabled();
    },
  );

  it("DEF-087 hides sync when the user has only settings write access", async () => {
    open({ role: "STANDARD_USER", grant: "settings" });
    await screen.findByRole("navigation", { name: "Main navigation" });
    expect(screen.queryByRole("button", { name: "Sync Workflows" })).not.toBeInTheDocument();
  });
  it("shows one control with the last successful sync time", async () => {
    open();
    expect(await button()).toBeEnabled();
    expect(await button()).not.toHaveClass("primary");
    fireEvent.click(screen.getByText("Sync details"));
    await waitFor(() =>
      expect(header()).toHaveTextContent(/Last successful sync: 20 Nov 2026, 1:00 pm/),
    );
    expect(screen.queryByRole("button", { name: /refresh|sync now/i })).toBeNull();
  });

  it(
    "runs once, lets the user move between pages, then reloads and reports success",
    { timeout: 15000 },
    async () => {
      let done = false;
      const view = open({
        get: (id) =>
          done
            ? status(id, { state: "SUCCEEDED", runId: RUN, lastSuccessfulAt: AFTER })
            : status(id),
        post: (id) => status(id, { state: "RUNNING", runId: RUN }),
      });
      await screen.findByText("Q-100");
      fireEvent.click(await button());
      const busy = await screen.findByRole("button", { name: "Syncing…" });
      expect(busy).toBeDisabled();
      fireEvent.click(busy);
      expect(view.posts()).toEqual([ENTITY_A]);
      fireEvent.click(screen.getByRole("link", { name: "Quotes" }));
      expect(await screen.findByRole("heading", { name: "Quotes" })).toBeInTheDocument();
      expect(screen.getByRole("button", { name: "Syncing…" })).toHaveAttribute("aria-busy", "true");
      done = true;
      expect(await result()).toHaveTextContent("Sync complete. The latest data is shown.");
      expect(await button()).toBeEnabled();
      expect(header()).toHaveTextContent(/Last successful sync: 21 Nov 2026/);
      expect(view.posts()).toEqual([ENTITY_A]);
    },
  );

  it("reloads the page on screen when the sync finishes", async () => {
    const view = open();
    await screen.findByText("Q-100");
    expect(view.workLoads()).toBe(1);
    fireEvent.click(await button());
    await waitFor(() => expect(view.workLoads()).toBe(2));
  });

  it("names the failed steps of a partly completed sync in a toast that stays until dismissed", async () => {
    open({
      post: (id) =>
        status(id, {
          state: "PARTIAL",
          runId: RUN,
          steps: [
            { step: "QUOTES", state: "SUCCEEDED" },
            { step: "VWORK_JOBS", state: "FAILED", code: "VWORK_NOT_CONNECTED" },
          ],
        }),
    });
    fireEvent.click(await button());
    const report = await result();
    expect(report).toHaveTextContent("Sync partly completed.");
    expect(report).toHaveTextContent(
      "vWork jobs: Not connected. Ask a Director to check Settings.",
    );
    expect(report).not.toHaveTextContent("Xero quotes:");
    expect(screen.queryByRole("region", { name: "Sync result" })).toBeNull();
    fireEvent.click(within(report).getByRole("button", { name: /^Dismiss notification/ }));
    expect(document.querySelector(".toaster .toast")).toBeNull();
  });

  it("treats a refused sync as a warning and waits out the cooldown before allowing another", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    try {
      const view = open({ post: () => problem("SYNC_RATE_LIMITED", 429) });
      fireEvent.click(await button());
      const notice = await result();
      expect(notice).toHaveClass("warning");
      expect(notice).toHaveTextContent("Sync was run a moment ago.");
      expect(notice).not.toHaveTextContent("Sync failed");
      const waiting = await screen.findByRole("button", { name: /Sync available in 1:00/ });
      expect(waiting).toBeDisabled();
      fireEvent.click(waiting);
      expect(view.posts()).toEqual([ENTITY_A]);
      vi.setSystemTime(Date.now() + 61_000);
      expect(await screen.findByRole("button", { name: "Sync Workflows" }, POLL)).toBeEnabled();
    } finally {
      vi.useRealTimers();
    }
  });

  it(
    "says the result is unknown when the server no longer knows the run",
    { timeout: 15000 },
    async () => {
      open({ post: (id) => status(id, { state: "RUNNING", runId: RUN }) });
      fireEvent.click(await button());
      expect(await result()).toHaveTextContent("The sync result is unknown.");
    },
  );

  it("offers a standard user the control only when the server allows it", async () => {
    open({ role: "STANDARD_USER", get: (id) => status(id, { canSync: false }) });
    await screen.findByText("Q-100");
    expect(screen.queryByRole("button", { name: "Sync Workflows" })).toBeNull();
  });

  it("offers a designated standard user the control", async () => {
    open({ role: "STANDARD_USER" });
    expect(await button()).toBeEnabled();
  });

  it("syncs only the selected entity", async () => {
    const view = open();
    await screen.findByText("Q-100");
    fireEvent.change(screen.getByLabelText("Entity"), { target: { value: ENTITY_B } });
    fireEvent.click(await button());
    await result();
    expect(view.posts()).toEqual([ENTITY_B]);
  });

  it("syncs each entity from All entities and names the one that failed", async () => {
    const view = open({
      post: (id) =>
        id === ENTITY_B
          ? problem("XERO_NOT_CONNECTED", 409)
          : status(id, { state: "SUCCEEDED", runId: RUN }),
    });
    await screen.findByText("Q-100");
    fireEvent.change(screen.getByLabelText("Entity"), { target: { value: "__all__" } });
    fireEvent.click(await button());
    const report = await result();
    expect(report).toHaveTextContent("Sync partly completed.");
    expect(report).toHaveTextContent(`${entities[1]!.displayName}: `);
    expect(report).not.toHaveTextContent("First entity: ");
    expect([...view.posts()].sort()).toEqual([ENTITY_A, ENTITY_B]);
  });

  it("does not reload under unsaved changes until they are cleared", async () => {
    const view = open();
    fireEvent.click(await screen.findByRole("button", { name: "Follow Up Quote Q-100" }));
    const notes = await screen.findByLabelText("Notes");
    fireEvent.change(notes, { target: { value: "Typed but not saved" } });
    const loads = view.detailLoads();
    fireEvent.click(await button());
    expect(
      await screen.findByText("Page data reloads after you save or discard your changes."),
    ).toBeInTheDocument();
    expect(view.detailLoads()).toBe(loads);
    expect(notes).toHaveValue("Typed but not saved");
    fireEvent.change(notes, { target: { value: "Original note" } });
    await waitFor(() => expect(view.detailLoads()).toBe(loads + 1));
    expect(screen.queryByText(/Page data reloads after/)).toBeNull();
  });
});
