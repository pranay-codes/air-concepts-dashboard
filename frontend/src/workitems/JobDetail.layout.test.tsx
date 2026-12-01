import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { entities, profile } from "../test/fixtures";
import { JobDetail } from "./JobDetail";

const ITEM = "00000000-0000-4000-8000-000000000010";
const QUOTE = "00000000-0000-4000-8000-000000000011";
const entity = entities[0]!;

function detail(overrides: {
  version?: number;
  notes?: string;
  followUpDate?: string | null;
  attention?: string[];
  allowedActions?: string[];
  invoice?: Record<string, unknown>;
}) {
  return {
    summary: {
      id: ITEM,
      entityId: entity.id,
      entityName: entity.displayName,
      xeroQuoteId: QUOTE,
      quoteNumber: "Q-100",
      jobId: "J-100",
      customerName: "Example customer",
      xeroQuoteStatus: "SENT",
      quoteTotal: "123.45",
      currency: "NZD",
      stage: "QUOTED",
      stageEnteredAt: "2026-11-19T00:00:00Z",
      daysInStage: 0,
      late: false,
      nextAction: "FOLLOW_UP",
      flags: [],
      attention: overrides.attention ?? [],
      version: overrides.version ?? 0,
      ...(overrides.followUpDate ? { followUpDate: overrides.followUpDate } : {}),
    },
    notes: overrides.notes ?? "Original note",
    vwork: { reportStatus: "NOT_APPLICABLE", searchState: "NOT_CHECKED" },
    invoice: overrides.invoice ?? {},
    links: {},
    events: [{ id: 1, at: "2026-11-19T00:00:00Z", source: "SYSTEM", eventType: "ITEM_CREATED" }],
    operations: [],
    allowedActions: overrides.allowedActions ?? ["EDIT_NOTES", "CLOSE_LOST"],
  };
}

function renderDetail(handler: Parameters<typeof testApi>[0]) {
  const { api, fetcher } = testApi(handler);
  render(
    <JobDetail
      api={api}
      entity={entity}
      profile={profile}
      itemId={ITEM}
      onBack={vi.fn()}
      onDirty={vi.fn()}
      onChanged={vi.fn()}
      onAccessDenied={vi.fn()}
    />,
  );
  return { fetcher };
}

describe("job detail layout", () => {
  it("explains each attention reason in plain language", async () => {
    renderDetail(() => detail({ attention: ["NO_DEFAULT_OWNER", "OPERATION_FAILED"] }));
    const panel = await screen.findByRole("region", { name: "Needs attention" });
    expect(
      within(panel).getByText(
        "No default owner is set for this entity. A Director can set one in Workflow settings.",
      ),
    ).toBeInTheDocument();
    expect(
      within(panel).getByText(
        "The last acceptance in Xero did not apply. Review the quote, then try again.",
      ),
    ).toBeInTheDocument();
  });

  it("does not show an attention panel when nothing needs attention", async () => {
    renderDetail(() => detail({}));
    expect(await screen.findByRole("heading", { name: "Q-100" })).toBeInTheDocument();
    expect(screen.queryByRole("region", { name: "Needs attention" })).toBeNull();
  });

  it("reports unsaved changes, discards them, and confirms a save", async () => {
    const { fetcher } = renderDetail((_url, init) => {
      if (init?.method === "PATCH" || init?.method === "POST") {
        const body = JSON.parse(String(init.body));
        return detail({ version: 1, notes: body.notes, followUpDate: body.followUpDate ?? null });
      }
      return detail({ followUpDate: "2026-12-01" });
    });
    const notes = (await screen.findByLabelText("Notes")) as HTMLTextAreaElement;
    fireEvent.change(notes, { target: { value: "Call back Monday" } });
    expect(await screen.findByText("Unsaved changes")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Discard changes" }));
    expect(notes.value).toBe("Original note");
    expect(screen.getByRole("button", { name: "Save changes" })).toBeDisabled();

    fireEvent.change(notes, { target: { value: "Call back Monday" } });
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
    expect(await screen.findByText("Changes saved.")).toBeInTheDocument();
    const write = fetcher.mock.calls.find(
      ([, init]) => init?.method === "PATCH" || init?.method === "POST",
    );
    expect(write).toBeDefined();
    expect(JSON.parse(String(write?.[1]?.body)).notes).toBe("Call back Monday");
  });

  it("shows a clear empty state when no invoice is linked", async () => {
    renderDetail(() => detail({}));
    expect(await screen.findByText("No invoice is linked to this job yet.")).toBeInTheDocument();
  });

  it("keeps Close as lost visually separate with a destructive style", async () => {
    renderDetail(() => detail({ allowedActions: ["CLOSE_LOST"] }));
    const close = await screen.findByRole("button", { name: "Close as lost" });
    expect(close).toHaveClass("danger");
  });
});

describe("UI-ALIGN job detail matches the forecast screen", () => {
  const writes = (fetcher: ReturnType<typeof renderDetail>["fetcher"]) =>
    fetcher.mock.calls.filter(([, init]) => init?.method === "PATCH");

  it("UI-ALIGN-01 shows the entity, customer and next action in one header", async () => {
    renderDetail(() => detail({ allowedActions: ["MARK_ACCEPTED"] }));
    const header = (await screen.findByRole("heading", { level: 1, name: "Q-100" })).closest(
      "header",
    )!;
    expect(header).toHaveClass("page-header");
    expect(header).toHaveTextContent("First entity · Example customer");
    expect(
      within(header).getByRole("button", { name: "Accept quote in Xero" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Back to jobs" })).toHaveClass("back-button");
  });

  it("UI-ALIGN-06 saves changed notes with Ctrl and Enter, and nothing when unchanged", async () => {
    const { fetcher } = renderDetail((_url, init) =>
      init?.method === "PATCH" ? detail({ version: 1, notes: "Call back Monday" }) : detail({}),
    );
    const notes = await screen.findByLabelText("Notes");
    fireEvent.keyDown(notes, { key: "Enter", ctrlKey: true });
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(writes(fetcher)).toHaveLength(0);
    fireEvent.change(notes, { target: { value: "Call back Monday" } });
    fireEvent.keyDown(notes, { key: "Enter", ctrlKey: true });
    expect(await screen.findByText("Changes saved.")).toBeInTheDocument();
    expect(writes(fetcher)).toHaveLength(1);
  });

  it("UI-ALIGN-06 shows a failed save beside the form, keeps the draft and returns focus", async () => {
    renderDetail((_url, init) =>
      init?.method === "PATCH"
        ? new Response(JSON.stringify({ code: "UNEXPECTED" }), {
            status: 500,
            headers: { "Content-Type": "application/problem+json" },
          })
        : detail({}),
    );
    const notes = await screen.findByLabelText("Notes");
    fireEvent.change(notes, { target: { value: "Keep me" } });
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
    const form = notes.closest("form")!;
    expect(await within(form).findByRole("alert")).toBeInTheDocument();
    expect(notes).toHaveValue("Keep me");
    await waitFor(() => expect(notes).toHaveFocus());
  });

  it("UI-ALIGN-07 shows invoice amounts to two decimal places", async () => {
    renderDetail(() =>
      detail({
        invoice: {
          invoiceId: "00000000-0000-4000-8000-000000000012",
          invoiceNumber: "INV-1",
          status: "AUTHORISED",
          total: "1234.5",
          amountDue: "1000",
        },
      }),
    );
    expect(await screen.findByText("1,234.50")).toBeInTheDocument();
    expect(screen.getByText("1,000.00")).toBeInTheDocument();
  });
});
