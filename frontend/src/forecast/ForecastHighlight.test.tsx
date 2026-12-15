import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ApiClient, ApiError } from "../api/client";
import { DashboardApi, type ForecastGrid as Grid } from "../api/dashboard";
import { currentMonth } from "./ForecastHeader";
import { ForecastGrid } from "./ForecastGrid";

const entity = "10000000-0000-4000-8000-000000000001";
const document = "11111111-1111-4111-8111-111111111111";
const month = currentMonth();

function setup(highlights: Grid["highlights"] = {}) {
  const api = new DashboardApi(
    new ApiClient("", {
      getAccessToken: async () => null,
      requestCode: vi.fn(),
      verifyCode: vi.fn(),
      signOut: vi.fn(),
      onSessionChange: () => () => {},
    }),
  );
  const load = vi.spyOn(api, "forecastGrid").mockResolvedValue({
    entityId: entity,
    companyNotes: {},
    highlights,
    months: [
      {
        month,
        available: true,
        generatedAt: null,
        moneyIn: "160.00",
        moneyOut: "0.00",
        staffingExpenses: "0.00",
        opening: null,
        closing: "160.00",
        openingSource: null,
        openingNote: null,
      },
    ],
    rows: [
      {
        direction: "IN",
        source: "DOCUMENT",
        contact: "Acme - 1",
        company: "Acme",
        documentId: document,
        amounts: { [month]: "160.00" },
        companyAmounts: {},
        paidAmounts: {},
        positionBefore: null,
        note: null,
        overdue: false,
        settled: false,
      },
    ],
  });
  const save = vi.spyOn(api, "saveForecastGridHighlight").mockResolvedValue({ saved: true });
  const denied = vi.fn();
  render(
    <ForecastGrid
      api={api}
      entityId={entity}
      subject="user"
      revision={0}
      onAccessDenied={denied}
      onChanged={vi.fn()}
    />,
  );
  return { load, save, denied };
}
const trigger = (name: RegExp) => screen.findByRole("button", { name });

describe("DEF-018 forecast number highlighting", () => {
  it("offers only no colour, red, yellow and green, with no colour as the default", async () => {
    setup();
    const button = await trigger(/^Highlight Acme - 1 amount for .*: No colour$/);
    expect(button.closest("td")).not.toHaveAttribute("data-highlight");
    fireEvent.click(button);
    const group = screen.getByRole("group", { name: /Highlight colour for Acme - 1 amount/ });
    const options = [...group.querySelectorAll("button")];
    // Swatches only: the names are for screen readers and the hover tip, not visible text.
    expect(options.map((option) => option.getAttribute("aria-label"))).toEqual([
      "No colour",
      "Red",
      "Yellow",
      "Green",
    ]);
    expect(options.map((option) => option.textContent)).toEqual(["", "", "", ""]);
    expect(options[0]).toHaveAttribute("aria-pressed", "true");
    expect(options[0]).toHaveFocus();
  });

  it("saves a colour for that number and shows it without reloading the grid", async () => {
    const { load, save } = setup();
    fireEvent.click(await trigger(/^Highlight Acme - 1 amount/));
    fireEvent.click(screen.getByRole("button", { name: "Yellow" }));
    const coloured = await trigger(/^Highlight Acme - 1 amount for .*: Yellow$/);
    expect(coloured.closest("td")).toHaveAttribute("data-highlight", "YELLOW");
    expect(save).toHaveBeenCalledWith(
      entity,
      { month, rowKey: `DOCUMENT:IN:${document}`, colour: "YELLOW" },
      expect.any(AbortSignal),
    );
    expect(screen.queryByRole("group", { name: /Highlight colour/ })).not.toBeInTheDocument();
    await waitFor(() => expect(coloured).toHaveFocus());
    expect(load).toHaveBeenCalledTimes(1);
  });

  it("shows saved colours and clears one back to no colour", async () => {
    const { save } = setup({ CLOSING: { [month]: "RED" }, "TOTAL:IN": { [month]: "GREEN" } });
    const closing = await trigger(/^Highlight Closing balance for .*: Red$/);
    expect(closing.closest("td")).toHaveAttribute("data-highlight", "RED");
    expect((await trigger(/^Highlight Total Money In .*: Green$/)).closest("td")).toHaveAttribute(
      "data-highlight",
      "GREEN",
    );
    fireEvent.click(closing);
    fireEvent.click(screen.getByRole("button", { name: "No colour" }));
    const cleared = await trigger(/^Highlight Closing balance for .*: No colour$/);
    expect(cleared.closest("td")).not.toHaveAttribute("data-highlight");
    expect(save).toHaveBeenCalledWith(
      entity,
      { month, rowKey: "CLOSING", colour: "NONE" },
      expect.any(AbortSignal),
    );
  });

  it("offers no control where there is no number", async () => {
    setup();
    await trigger(/^Highlight Acme - 1 amount/);
    expect(
      screen.queryByRole("button", { name: /^Highlight Opening balance/ }),
    ).not.toBeInTheDocument();
  });

  it("closes on Escape without saving", async () => {
    const { save } = setup();
    const button = await trigger(/^Highlight Staffing Expenses/);
    fireEvent.click(button);
    fireEvent.keyDown(screen.getByRole("button", { name: "Red" }), { key: "Escape" });
    expect(screen.queryByRole("group", { name: /Highlight colour/ })).not.toBeInTheDocument();
    await waitFor(() => expect(button).toHaveFocus());
    expect(save).not.toHaveBeenCalled();
  });

  it("keeps the old colour and the choices after a failed save", async () => {
    const { save } = setup();
    save.mockRejectedValueOnce(new ApiError(500, "RECORD_UNAVAILABLE"));
    fireEvent.click(await trigger(/^Highlight Acme - 1 amount/));
    fireEvent.click(screen.getByRole("button", { name: "Red" }));
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.getByRole("group", { name: /Highlight colour/ })).toBeInTheDocument();
    expect(await trigger(/^Highlight Acme - 1 amount for .*: No colour$/)).toBeInTheDocument();
  });

  it("reports a refused save as lost access", async () => {
    const { save, denied } = setup();
    save.mockRejectedValueOnce(new ApiError(403, "ACCESS_DENIED"));
    fireEvent.click(await trigger(/^Highlight Acme - 1 amount/));
    fireEvent.click(screen.getByRole("button", { name: "Red" }));
    await waitFor(() => expect(denied).toHaveBeenCalled());
  });
});
