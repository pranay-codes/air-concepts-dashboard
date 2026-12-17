import { render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { emptyAssessment, VisitOutcome } from "./VisitOutcome";

it("DEF-087 hides quote creation when Quotes is not writable", () => {
  render(
    <VisitOutcome
      value={emptyAssessment}
      disabled={false}
      canPrepareQuote={false}
      onRetryTemplates={vi.fn()}
      onChange={vi.fn()}
    />,
  );
  expect(screen.queryByRole("radio", { name: "Quote needed" })).not.toBeInTheDocument();
  expect(screen.getByText("Quote creation requires Quotes write access.")).toBeInTheDocument();
  expect(screen.getByRole("radio", { name: "Resolved on site" })).toBeInTheDocument();
});
