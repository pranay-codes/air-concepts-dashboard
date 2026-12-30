import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { emptyAssessment, VisitOutcome } from "./VisitOutcome";

it("QP-02 offers Quote needed and Quote details without any Quotes access", () => {
  render(
    <VisitOutcome
      value={{ ...emptyAssessment, outcome: "QUOTE_NEEDED" }}
      disabled={false}
      onRetryTemplates={vi.fn()}
      onChange={vi.fn()}
    />,
  );
  expect(screen.getByRole("radio", { name: "Quote needed" })).toBeChecked();
  expect(screen.getByRole("heading", { name: "Quote details" })).toBeInTheDocument();
});

it("QP-02 shows no Quote details for another outcome", () => {
  render(
    <VisitOutcome
      value={{ ...emptyAssessment, outcome: "NO_QUOTE_NEEDED" }}
      disabled={false}
      onRetryTemplates={vi.fn()}
      onChange={vi.fn()}
    />,
  );
  expect(screen.queryByRole("heading", { name: "Quote details" })).not.toBeInTheDocument();
});

it.each([
  [false, "Completing the visit creates a draft quote in Xero. Pricing can be added later."],
  [true, "Quote items are saved against this visit. The existing Xero quote will not be replaced."],
  [undefined, /unless this request already has one/],
])("QUI-05 explains what completing does when a quote is linked: %s", (quoteLinked, text) => {
  render(
    <VisitOutcome
      value={{ ...emptyAssessment, outcome: "QUOTE_NEEDED" }}
      disabled={false}
      quoteLinked={quoteLinked}
      onRetryTemplates={vi.fn()}
      onChange={vi.fn()}
    />,
  );
  expect(screen.getByText(text)).toBeInTheDocument();
});

it("BUG-02 chargeable starts ticked for Resolved on site only", () => {
  const change = vi.fn();
  const view = (outcome: string, chargeable: boolean) => (
    <VisitOutcome
      value={{ ...emptyAssessment, outcome, chargeable }}
      disabled={false}
      onRetryTemplates={vi.fn()}
      onChange={change}
    />
  );
  const { rerender } = render(view("", false));
  fireEvent.click(screen.getByRole("radio", { name: "Resolved on site" }));
  expect(change).toHaveBeenLastCalledWith(
    expect.objectContaining({ outcome: "RESOLVED_ON_SITE", chargeable: true }),
  );
  rerender(view("RESOLVED_ON_SITE", true));
  expect(screen.getByText(/A draft invoice is created in Xero/)).toBeInTheDocument();
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  expect(change).toHaveBeenLastCalledWith(
    expect.objectContaining({ outcome: "QUOTE_NEEDED", chargeable: false }),
  );
  rerender(view("RESOLVED_ON_SITE", false));
  expect(screen.getByText("No invoice is created for this visit.")).toBeInTheDocument();
});
