import { render, screen } from "@testing-library/react";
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
