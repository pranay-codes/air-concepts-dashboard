import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { expect, test, vi } from "vitest";
import { testApi } from "../test/api";
import type { QuoteDocumentData } from "./document";
import { QuoteDocument } from "./QuoteDocument";

const document = (over: Partial<QuoteDocumentData> = {}): QuoteDocumentData => ({
  itemId: "q1",
  number: "QU-0064",
  status: "DRAFT",
  customerName: "Kiwi Cafe",
  billingAddress: "PO Box 1, Auckland",
  siteAddress: "1 Queen Street",
  addressesUnavailable: false,
  date: "2026-12-18",
  expiryDate: "2027-01-01",
  appointments: [],
  currency: "NZD",
  lineAmountTypes: "EXCLUSIVE",
  lines: [
    {
      lineItemId: "l1",
      description: "Supply unit\n\nInstall on site",
      quantity: 1,
      unitAmount: 340,
      lineAmount: 340,
    },
  ],
  subTotal: 340,
  totalTax: 51,
  total: 391,
  revision: "2026-12-18T00:00:00Z",
  editable: true,
  visits: [],
  ...over,
});

function setup(value: QuoteDocumentData, save?: () => Response | unknown, startEditing = false) {
  const writes: { lines: unknown[]; revision: string }[] = [];
  const { api } = testApi((_url, init) => {
    if (init?.method === "PUT") {
      writes.push(JSON.parse(String(init.body)) as (typeof writes)[number]);
      return save?.() ?? { ...value, revision: "2026-12-19T00:00:00Z" };
    }
    return value;
  });
  const onDirty = vi.fn();
  render(
    <QuoteDocument
      api={api}
      entityId="e1"
      itemId="q1"
      subject="s"
      startEditing={startEditing}
      onDirty={onDirty}
      onSaved={vi.fn()}
      onAccessDenied={vi.fn()}
    />,
  );
  return { writes, onDirty };
}

test("QV-03 is read-only by default, with line breaks and Xero's totals", async () => {
  setup(document());
  const line = await screen.findByText(/Supply unit/);
  expect(line.textContent).toBe("Supply unit\n\nInstall on site");
  expect(screen.getByText("PO Box 1, Auckland")).toBeInTheDocument();
  expect(screen.getByText(/Total: \$?.*391\.00/)).toBeInTheDocument();
  expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
});

test("QV-04 saves the edited line with its identity and the revision that was read", async () => {
  const { writes } = setup(document());
  fireEvent.click(await screen.findByRole("button", { name: "Edit quote" }));
  fireEvent.change(screen.getByRole("textbox", { name: /Description/ }), {
    target: { value: "New text" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save quote" }));
  expect(await screen.findByText("Quote saved in Xero.")).toBeInTheDocument();
  expect(writes[0]).toMatchObject({
    revision: "2026-12-18T00:00:00Z",
    lines: [{ lineItemId: "l1", description: "New text", quantity: 1, unitAmount: 340 }],
  });
});

test("QV-04 a duplicated line is new to Xero", async () => {
  const { writes } = setup(document(), undefined, true);
  fireEvent.click(await screen.findByRole("button", { name: "Actions for line 1" }));
  fireEvent.click(screen.getByRole("button", { name: "Duplicate line 1" }));
  fireEvent.click(screen.getByRole("button", { name: "Save quote" }));
  await waitFor(() => expect(writes).toHaveLength(1));
  expect(writes[0]!.lines[1]).not.toHaveProperty("lineItemId");
});

test("QV-04 a failed save keeps what was typed and offers a reload when Xero moved on", async () => {
  setup(
    document(),
    () =>
      new Response(
        JSON.stringify({
          code: "QUOTE_CHANGED_IN_XERO",
          detail: "This quote changed in Xero. Reload it before saving.",
        }),
        { status: 409, headers: { "Content-Type": "application/problem+json" } },
      ),
  );
  fireEvent.click(await screen.findByRole("button", { name: "Edit quote" }));
  const description = screen.getByRole("textbox", { name: /Description/ });
  fireEvent.change(description, { target: { value: "Typed and kept" } });
  fireEvent.click(screen.getByRole("button", { name: "Save quote" }));
  expect(await screen.findByRole("alert")).toBeInTheDocument();
  expect(description).toHaveValue("Typed and kept");
  expect(screen.getByRole("button", { name: "Reload quote" })).toBeInTheDocument();
});

test("QV-04 a restricted quote explains why and offers no editing", async () => {
  setup(
    document({
      status: "ACCEPTED",
      editable: false,
      blockedReason: "Only draft quotes can be edited here.",
    }),
  );
  expect(await screen.findByText("Only draft quotes can be edited here.")).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Edit quote" })).not.toBeInTheDocument();
});

test("QV-06 lines from a later visit are added in the editor and written only on Save", async () => {
  const { writes } = setup(
    document({
      visits: [
        {
          entryId: "v2",
          visitStartsAt: "2026-12-24T00:00:00Z",
          version: 0,
          lines: [{ description: "Extra pipe run", quantity: 2, unitAmount: 10 }],
        },
      ],
    }),
  );
  const extra = await screen.findByRole("region", { name: "Visit lines not on this quote" });
  fireEvent.click(within(extra).getByRole("button", { name: "Add to quote" }));
  expect(screen.getAllByRole("textbox", { name: /Description/ })).toHaveLength(2);
  expect(writes).toHaveLength(0);
  fireEvent.click(screen.getByRole("button", { name: "Save quote" }));
  await waitFor(() => expect(writes).toHaveLength(1));
  expect(writes[0]!.lines[1]).toEqual({
    description: "Extra pipe run",
    quantity: 2,
    unitAmount: 10,
  });
});
