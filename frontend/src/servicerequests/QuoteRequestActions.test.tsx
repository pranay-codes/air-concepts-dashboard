import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { test, expect, vi } from "vitest";
import { QuoteRequestActions } from "./QuoteRequestActions";
import { director, entityA, fakeApi, standard } from "./testData";

test("QUOTE-UER-01 links an unlinked quote to a chosen same-entity request", async () => {
  const { api, serviceRequests } = fakeApi({
    recordLink: vi.fn().mockResolvedValue({
      recordId: "q1",
      externalId: "q1",
      type: "QUOTE",
      requestId: null,
      reference: null,
      customerName: "Kiwi Cafe",
      canLink: true,
    }),
  });
  render(
    <QuoteRequestActions
      api={api}
      entity={entityA}
      profile={director}
      quoteId="q1"
      customerName="Kiwi Cafe"
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
    />,
  );
  fireEvent.click(await screen.findByRole("button", { name: "Link existing request" }));
  fireEvent.click(await screen.findByRole("button", { name: /SR-0001.*Kiwi Cafe/ }));
  await waitFor(() => expect(serviceRequests.link).toHaveBeenCalledWith("r1", 3, "QUOTE", "q1"));
});

test("QUOTE-UER-01 does not offer linking when the quote is already linked", async () => {
  const { api } = fakeApi({
    recordLink: vi.fn().mockResolvedValue({
      recordId: "q1",
      externalId: "q1",
      type: "QUOTE",
      requestId: "r1",
      reference: "SR-0001",
      customerName: "Kiwi Cafe",
      canLink: false,
    }),
  });
  render(
    <QuoteRequestActions
      api={api}
      entity={entityA}
      profile={director}
      quoteId="q1"
      customerName="Kiwi Cafe"
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
    />,
  );
  await waitFor(() => expect(api.serviceRequests!.recordLink).toHaveBeenCalled());
  expect(screen.queryByRole("button", { name: "Link existing request" })).not.toBeInTheDocument();
});

test("QUOTE-UER-01 a service manager can link but is not offered request creation", async () => {
  const { api } = fakeApi({
    recordLink: vi.fn().mockResolvedValue({
      recordId: "q1",
      externalId: "q1",
      type: "QUOTE",
      requestId: null,
      reference: null,
      customerName: "Kiwi Cafe",
      canLink: true,
    }),
  });
  render(
    <QuoteRequestActions
      api={api}
      entity={entityA}
      profile={standard}
      quoteId="q1"
      customerName="Kiwi Cafe"
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
    />,
  );
  expect(await screen.findByRole("button", { name: "Link existing request" })).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Create service request" })).not.toBeInTheDocument();
});
