import { render, screen, within } from "@testing-library/react";
import { expect, test } from "vitest";
import { RequestProgress } from "./RequestProgress";
import type { RequestStatus } from "./contracts";

const cases: [RequestStatus, string][] = [
  ["NEW", "Assess"],
  ["ASSESSMENT_SCHEDULED", "Assess"],
  ["AWAITING_QUOTE", "Quote"],
  ["QUOTE_OUT", "Quote"],
  ["QUOTE_DECISION", "Quote"],
  ["JOB_TO_CREATE", "Job"],
  ["JOB_TO_SCHEDULE", "Job"],
  ["JOB_SCHEDULED", "Job"],
  ["READY_TO_INVOICE", "Invoice"],
  ["INVOICE_DRAFT", "Invoice"],
  ["INVOICED", "Invoice"],
  ["CLOSURE_TO_CONFIRM", "Invoice"],
  ["PAID", "Paid"],
  ["CLOSED", "Closed"],
];
test.each(cases)("DEF-021 shows %s at %s", (status, stage) => {
  render(<RequestProgress status={status} closeReason={null} />);
  const list = screen.getByRole("list", { name: "Request progress" });
  expect(within(list).getAllByRole("listitem")).toHaveLength(6);
  expect(within(list).getByText(stage).closest("li")).toHaveAttribute("aria-current", "step");
});
test.each(["LOST", "RESOLVED", null] as const)(
  "DEF-021 unpaid closure %s does not mark paid",
  (reason) => {
    render(<RequestProgress status="CLOSED" closeReason={reason} />);
    expect(screen.getByText("Paid").closest("li")).not.toHaveClass("complete");
    expect(screen.getByText("Closed").closest("li")).toHaveAttribute("aria-current", "step");
  },
);
test("DEF-021 paid closure identifies payment and closure separately", () => {
  render(<RequestProgress status="CLOSED" closeReason="PAID" />);
  expect(screen.getByText("Paid").closest("li")).toHaveClass("complete");
  expect(screen.getByText("Closed").closest("li")).toHaveAttribute("aria-current", "step");
});
