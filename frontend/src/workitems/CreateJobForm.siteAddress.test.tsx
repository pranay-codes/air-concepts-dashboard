import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { entities, profile } from "../test/fixtures";
import { testApi } from "../test/api";
import { CreateJobForm } from "./CreateJobForm";
import { validSiteAddress } from "./siteAddress";

const entity = entities[0]!;
const draft = (billingAddress: string) => ({
  entityId: entity.id,
  itemId: "00000000-0000-4000-8000-000000000010",
  version: 3,
  reference: "J-1",
  quoteNumber: "Q-1",
  customer: "Synthetic customer",
  contactPerson: "Alex",
  phone: "555123",
  contactDetails: { billingAddress },
  scope: [{ description: "Install", quantity: "1" }],
  templates: [],
  missingFields: ["siteAddress"],
});

async function open(billingAddress: string, post?: () => unknown) {
  const submitted: unknown[] = [];
  const { api } = testApi((url, init) => {
    if (url.pathname.endsWith("/vwork-templates"))
      return { templates: [{ id: "1", name: "Installation" }] };
    if (init?.method === "POST") {
      submitted.push(JSON.parse(String(init.body)));
      return post
        ? post()
        : { operationId: "00000000-0000-4000-8000-000000000011", outcome: "CREATED" };
    }
    return draft(billingAddress);
  });
  render(
    <CreateJobForm
      api={api}
      entity={entity}
      itemId="00000000-0000-4000-8000-000000000010"
      profile={profile}
      onDirty={vi.fn()}
      onCancel={vi.fn()}
      onCompleted={vi.fn()}
      onAccessDenied={vi.fn()}
    />,
  );
  fireEvent.change(await screen.findByLabelText("vWork template"), { target: { value: "1" } });
  fireEvent.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByLabelText("Site address");
  return submitted;
}
const site = () => screen.getByLabelText("Site address");
const same = () => screen.getByLabelText("Site address is the same as billing address");
const create = () => screen.getByRole("button", { name: "Create job" });

describe("DEF-085 site address on the job form", () => {
  it("accepts only a physical address", () => {
    expect(validSiteAddress("6 Sample Avenue")).toBe(true);
    for (const value of ["", "  ", "1234", "PO Box 001", "Private Bag 9"])
      expect(validSiteAddress(value)).toBe(false);
  });

  it("copies the billing address, follows it, and submits it as the site", async () => {
    const submitted = await open("6 Sample Avenue");
    expect(create()).toBeDisabled();
    fireEvent.click(same());
    expect(site()).toHaveValue("6 Sample Avenue");
    expect(site()).toHaveAttribute("readonly");
    fireEvent.change(screen.getByLabelText("Billing address"), {
      target: { value: "8 Sample Avenue" },
    });
    expect(site()).toHaveValue("8 Sample Avenue");
    fireEvent.click(create());
    await waitFor(() => expect(submitted[0]).toMatchObject({ siteAddress: "8 Sample Avenue" }));
  });

  it("keeps a separate site address when unticked", async () => {
    const submitted = await open("6 Sample Avenue");
    fireEvent.change(site(), { target: { value: "2 Depot Road" } });
    fireEvent.click(create());
    await waitFor(() =>
      expect(submitted[0]).toMatchObject({
        siteAddress: "2 Depot Road",
        contactDetails: { billingAddress: "6 Sample Avenue" },
      }),
    );
  });

  it("does not offer a PO Box as the site and blocks submitting one", async () => {
    await open("PO Box 001");
    expect(same()).toBeDisabled();
    fireEvent.change(site(), { target: { value: "PO Box 001" } });
    expect(site()).toHaveAttribute("aria-invalid", "true");
    expect(create()).toBeDisabled();
  });

  it("stops after a failed site asset, to be retried from the job", async () => {
    await open(
      "6 Sample Avenue",
      () =>
        new Response(JSON.stringify({ code: "VWORK_ASSET_FAILED" }), {
          status: 502,
          headers: { "Content-Type": "application/problem+json" },
        }),
    );
    fireEvent.click(same());
    fireEvent.click(create());
    expect(await screen.findByText(/no job was created/)).toBeInTheDocument();
    expect(screen.queryByText(/may have been created/)).not.toBeInTheDocument();
    expect(create()).toBeDisabled();
  });
});
