import { fireEvent, render, screen } from "@testing-library/react";
import { useState } from "react";
import { expect, it } from "vitest";
import { QuoteLineEditor } from "./QuoteLineEditor";
import { fromSaved, lineCents, newLine, toDrafts, totals, type LineValue } from "./lines";

function Harness({ start }: { start: LineValue[] }) {
  const [lines, setLines] = useState(start);
  return (
    <>
      <QuoteLineEditor lines={lines} onChange={setLines} taxRate={15} />
      <output data-testid="value">{JSON.stringify(toDrafts(lines))}</output>
    </>
  );
}
const choose = (line: number, action: string) => {
  fireEvent.click(screen.getByRole("button", { name: `Actions for line ${line}` }));
  fireEvent.click(screen.getByRole("button", { name: `${action} line ${line}` }));
};
const value = () => JSON.parse(screen.getByTestId("value").textContent!) as unknown;

it("QP-01 keeps a long multiline description whole and never truncates it", () => {
  render(<Harness start={[newLine([])]} />);
  const field = screen.getByRole("textbox", { name: /^Description/ });
  const text = `Scope of work\n\n${"Install ducting. ".repeat(300)}`;
  fireEvent.change(field, { target: { value: text } });
  expect(field).toHaveValue(text);
  expect(field).not.toHaveAttribute("maxlength");
  expect(screen.getByText(/Shorten the description/)).toBeInTheDocument();
});

it("QP-01 duplicates, reorders and removes lines, keeping their order", () => {
  render(<Harness start={fromSaved([{ description: "A" }, { description: "B", quantity: 2 }])} />);
  choose(1, "Move down");
  choose(1, "Duplicate");
  choose(3, "Remove");
  expect(value()).toEqual([
    { description: "B", quantity: 2, unitAmount: null },
    { description: "B", quantity: 2, unitAmount: null },
  ]);
});

it("QP-07 rounds each line to the cent before adding GST", () => {
  const lines = fromSaved([
    { description: "A", quantity: 1.005, unitAmount: 1 },
    { description: "B", quantity: 3, unitAmount: 33.33 },
  ]);
  expect(lineCents(lines[0]!)).toBe(101);
  expect(totals(lines, 15)).toEqual({ subtotal: 10100, tax: 1515, total: 11615 });
});

it("QUI-01 starts empty, and focuses the description of each line added", () => {
  render(<Harness start={[]} />);
  expect(screen.getByText("No quote items added.")).toBeInTheDocument();
  expect(screen.queryByText(/Subtotal/)).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Add line item" }));
  expect(screen.getByRole("textbox", { name: /^Description.*line 1/ })).toHaveFocus();
  fireEvent.click(screen.getByRole("button", { name: "Add line item" }));
  expect(screen.getByRole("textbox", { name: /^Description.*line 2/ })).toHaveFocus();
});

it("QUI-02 says which subtotal excludes unpriced items, and counts a zero price as priced", () => {
  render(<Harness start={fromSaved([{ description: "A", quantity: 1 }])} />);
  expect(screen.getByText("Not yet priced")).toBeInTheDocument();
  expect(screen.getByText(/Priced items subtotal/)).toBeInTheDocument();
  expect(screen.getByText(/1 item is not yet priced/)).toBeInTheDocument();
  fireEvent.change(screen.getByRole("textbox", { name: /^Unit price/ }), {
    target: { value: "0" },
  });
  expect(screen.queryByText(/not yet priced/i)).not.toBeInTheDocument();
  expect(screen.getByText(/^Subtotal/)).toBeInTheDocument();
});

it("QUI-03 shows the character count only near the limit", () => {
  render(<Harness start={[newLine([])]} />);
  const field = screen.getByRole("textbox", { name: /^Description/ });
  expect(screen.queryByText(/characters/)).not.toBeInTheDocument();
  fireEvent.change(field, { target: { value: "a".repeat(3600) } });
  expect(screen.getByText("3,600 of 4,000 characters")).toBeInTheDocument();
});

it("QUI-04 closes the line actions with Escape and returns focus to their button", () => {
  render(<Harness start={[newLine([])]} />);
  const trigger = screen.getByRole("button", { name: "Actions for line 1" });
  fireEvent.click(trigger);
  expect(screen.getByRole("button", { name: "Move up line 1" })).toBeDisabled();
  fireEvent.keyDown(screen.getByRole("button", { name: "Duplicate line 1" }), { key: "Escape" });
  expect(screen.queryByRole("button", { name: "Duplicate line 1" })).not.toBeInTheDocument();
  expect(trigger).toHaveFocus();
});
