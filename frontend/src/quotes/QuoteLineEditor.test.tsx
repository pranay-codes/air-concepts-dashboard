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
  fireEvent.click(screen.getByRole("button", { name: "Move down line 1" }));
  fireEvent.click(screen.getByRole("button", { name: "Duplicate line 1" }));
  fireEvent.click(screen.getByRole("button", { name: "Remove line 3" }));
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
