import { render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { entities, profile } from "../test/fixtures";
import { renderWithSync } from "../test/sync";
import { SyncFreshness } from "./SyncFreshness";

const entity = entities[0]!;
const header = { title: "Service jobs" };
/** The warning raised for one system's failed sync. */
const warning = (system: "Xero" | "vWork") =>
  screen
    .getByText(`The latest ${system} sync did not complete. Showing the last recorded data.`)
    .closest<HTMLElement>('[role="status"]')!;
const run = {
  id: "00000000-0000-4000-8000-000000000021",
  status: "SUCCEEDED",
  startedAt: "2026-11-20T00:00:00Z",
  finishedAt: "2026-11-20T00:01:00Z",
};
const failure = {
  id: "00000000-0000-4000-8000-000000000022",
  status: "FAILED",
  startedAt: "2026-11-20T01:00:00Z",
  finishedAt: "2026-11-20T01:01:00Z",
  errorCode: "QUOTE_SYNC_COMPLETENESS_UNVERIFIED",
};

describe("GL-25 sync freshness", () => {
  it("shows last success and later failure without claiming that vWork was synced", async () => {
    const { api } = testApi(() => ({
      entityId: entity.id,
      xero: { latest: failure, lastSuccess: run, lastFailure: failure },
      vwork: {},
    }));
    render(
      <SyncFreshness
        api={api}
        header={header}
        entity={entity}
        profile={profile}
        onAccessDenied={vi.fn()}
      />,
    );
    const xero = await screen.findByRole("group", { name: "Xero data" });
    expect(within(xero).getByText("Sync failed")).toBeInTheDocument();
    expect(xero).toHaveTextContent(/Xero data as at 20 Nov 2026/);
    const vwork = screen.getByRole("group", { name: "vWork data" });
    expect(within(vwork).getByText("Not synced")).toBeInTheDocument();
    expect(within(vwork).getByText("vWork sync time unknown")).toBeInTheDocument();
    expect(screen.queryByText("Synced")).not.toBeInTheDocument();
    expect(
      within(warning("Xero")).getByText(
        "Some quotes may be missing. Ask an administrator to check the sync.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText(/until both systems have synced/)).not.toBeInTheDocument();
    expect(screen.getByText(/QUOTE_SYNC_COMPLETENESS_UNVERIFIED/)).toBeInTheDocument();
  });

  it("explains a missing vWork connection and handles unknown failures safely", async () => {
    const { api } = testApi(() => ({
      entityId: entity.id,
      xero: { latest: { ...failure, errorCode: "UNRECOGNISED_ERROR" } },
      vwork: { latest: { ...failure, errorCode: "VWORK_NOT_CONNECTED" } },
    }));
    render(
      <SyncFreshness
        api={api}
        header={header}
        entity={entity}
        profile={profile}
        onAccessDenied={vi.fn()}
      />,
    );
    await screen.findByRole("group", { name: "vWork data" });
    expect(
      within(warning("vWork")).getByText("Not connected. Ask a Director to check Settings."),
    ).toBeInTheDocument();
    expect(within(warning("Xero")).getByText(/could not be completed/)).toBeInTheDocument();
  });

  it("GL-SYNC-10 has no sync action of its own and re-reads the status when a sync finishes", async () => {
    let synced = false;
    const { api, fetcher } = testApi(() => ({
      entityId: entity.id,
      xero: synced ? { latest: run, lastSuccess: run } : {},
      vwork: {},
    }));
    const view = renderWithSync(
      <SyncFreshness
        api={api}
        header={header}
        entity={entity}
        profile={profile}
        onAccessDenied={vi.fn()}
      />,
    );
    const xero = await screen.findByRole("group", { name: "Xero data" });
    expect(screen.queryByRole("button", { name: /sync/i })).toBeNull();
    synced = true;
    view.finishSync({ [entities[1]!.id]: 1 });
    expect(fetcher).toHaveBeenCalledTimes(1);
    view.finishSync({ [entity.id]: 1 });
    await waitFor(() => expect(xero).toHaveTextContent(/Xero data as at 20 Nov 2026/));
    expect(fetcher).toHaveBeenCalledTimes(2);
    expect(fetcher.mock.calls.every(([, init]) => init?.method === "GET")).toBe(true);
  });

  it("rejects a status belonging to a different entity", async () => {
    const { api } = testApi(() => ({ entityId: entities[1]!.id, xero: {}, vwork: {} }));
    render(
      <SyncFreshness
        api={api}
        header={header}
        entity={entity}
        profile={profile}
        onAccessDenied={vi.fn()}
      />,
    );
    expect(await screen.findByText("Sync status is unavailable. Try again.")).toBeInTheDocument();
    expect(screen.queryByText("Synced")).not.toBeInTheDocument();
  });

  it("GL-SYNC-10 keeps the shown status when the re-read after a sync fails", async () => {
    let broken = false;
    const { api } = testApi(() =>
      broken
        ? new Response("{}", { status: 500 })
        : { entityId: entity.id, xero: { latest: run, lastSuccess: run }, vwork: {} },
    );
    const view = renderWithSync(
      <SyncFreshness
        api={api}
        header={header}
        entity={entity}
        profile={profile}
        onAccessDenied={vi.fn()}
      />,
    );
    const xero = await screen.findByRole("group", { name: "Xero data" });
    broken = true;
    view.finishSync({ [entity.id]: 1 });
    expect(await screen.findByText("Sync status is unavailable. Try again.")).toBeInTheDocument();
    expect(xero).toHaveTextContent(/Xero data as at 20 Nov 2026/);
  });

  it("does not show a late response from the previous entity", async () => {
    let finishFirst!: (value: unknown) => void;
    const first = new Promise((resolve) => {
      finishFirst = resolve;
    });
    const { api, fetcher } = testApi((url) =>
      url.pathname.includes(entity.id) ? first : { entityId: entities[1]!.id, xero: {}, vwork: {} },
    );
    const view = render(
      <SyncFreshness
        api={api}
        header={header}
        entity={entity}
        profile={profile}
        onAccessDenied={vi.fn()}
      />,
    );
    await waitFor(() => expect(fetcher).toHaveBeenCalled());
    view.rerender(
      <SyncFreshness
        api={api}
        header={header}
        entity={entities[1]!}
        profile={profile}
        onAccessDenied={vi.fn()}
      />,
    );
    const xero = await screen.findByRole("group", { name: "Xero data" });
    expect(within(xero).getByText("Not synced")).toBeInTheDocument();
    finishFirst({ entityId: entity.id, xero: { lastSuccess: run }, vwork: {} });
    await waitFor(() => expect(screen.queryByText("Synced")).not.toBeInTheDocument());
    expect(within(xero).getByText("Not synced")).toBeInTheDocument();
  });
});

describe("UI-ALIGN-02 sync status in the page header", () => {
  const show = (status: object) => {
    const { api } = testApi(() => ({ entityId: entity.id, ...status }));
    render(
      <SyncFreshness
        api={api}
        header={header}
        entity={entity}
        profile={profile}
        onAccessDenied={vi.fn()}
      />,
    );
  };

  it("shows the data-as-at time without a badge when a system is healthy", async () => {
    show({ xero: { latest: run, lastSuccess: run }, vwork: { latest: run, lastSuccess: run } });
    const xero = await screen.findByRole("group", { name: "Xero data" });
    expect(xero).toHaveTextContent(/Xero data as at 20 Nov 2026/);
    expect(xero.querySelector(".badge")).toBeNull();
    expect(screen.queryByText(/did not complete/)).toBeNull();
    expect(screen.getByRole("heading", { level: 1 }).closest("header")).toContainElement(xero);
  });

  it("warns which system failed and that recorded data is still shown", async () => {
    show({ xero: { latest: run, lastSuccess: run }, vwork: { latest: failure } });
    expect(
      await screen.findByText(
        "The latest vWork sync did not complete. Showing the last recorded data.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText(/latest Xero sync did not complete/)).toBeNull();
  });
});

describe("DEF-014 compact sync status", () => {
  const show = (status: object, dashboardUpdatedAt: Date | null = null) => {
    const { api } = testApi(() => ({ entityId: entity.id, ...status }));
    render(
      <SyncFreshness
        api={api}
        header={header}
        entity={entity}
        profile={profile}
        dashboardUpdatedAt={dashboardUpdatedAt}
        onAccessDenied={vi.fn()}
      />,
    );
  };
  const summary = async () => {
    await screen.findByRole("group", { name: "Xero data" });
    return document.querySelector<HTMLElement>(".sync-status summary")!;
  };
  const older = { ...run, finishedAt: "2026-11-18T00:01:00Z" };

  it("is closed by default and gives the older of the two times on one line", async () => {
    show(
      { xero: { latest: run, lastSuccess: run }, vwork: { latest: older, lastSuccess: older } },
      new Date("2026-11-20T02:00:00Z"),
    );
    const line = await summary();
    expect(line.closest("details")).not.toHaveAttribute("open");
    expect(line).toHaveTextContent(/^Data as at 18 Nov 2026/);
    expect(line.querySelector(".badge")).toBeNull();
    expect(line).not.toHaveTextContent(/Latest sync|Dashboard updated/);
    const details = line.closest("details")!;
    expect(details).toHaveTextContent("Dashboard updated");
    expect(details).toHaveTextContent("Latest sync: succeeded");
  });

  it("names a failed system on the closed line and keeps the warning outside it", async () => {
    show({ xero: { latest: run, lastSuccess: run }, vwork: { latest: failure, lastSuccess: run } });
    const line = await summary();
    expect(line).toHaveTextContent("vWork: Sync failed");
    expect(line).not.toHaveTextContent("Xero:");
    expect(warning("vWork").closest("details")).toBeNull();
  });

  it("claims no time while a system has never synced", async () => {
    show({ xero: { latest: run, lastSuccess: run }, vwork: {} });
    const line = await summary();
    expect(line).toHaveTextContent(/^Sync time unknown/);
    expect(line).toHaveTextContent("vWork: Not synced");
  });

  it("still says when the dashboard was read if the sync status is unavailable", async () => {
    const { api } = testApi(() => new Response("{}", { status: 500 }));
    render(
      <SyncFreshness
        api={api}
        header={header}
        entity={entity}
        profile={profile}
        dashboardUpdatedAt={new Date("2026-11-20T02:00:00Z")}
        onAccessDenied={vi.fn()}
      />,
    );
    expect(await screen.findByText("Sync status is unavailable. Try again.")).toBeInTheDocument();
    expect(screen.getByText(/Dashboard updated 20 Nov 2026/)).toBeInTheDocument();
  });
});
