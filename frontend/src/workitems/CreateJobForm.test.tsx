import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { entities, profile } from "../test/fixtures";
import { testApi } from "../test/api";
import { CreateJobForm } from "./CreateJobForm";

const entity = entities[0]!;
const item = "00000000-0000-4000-8000-000000000010";
const templates = {
  templates: [
    { id: "1", name: "Installation" },
    { id: "2", name: "Service" },
  ],
};
async function selectTemplate() {
  fireEvent.change(await screen.findByLabelText("vWork template"), { target: { value: "1" } });
  fireEvent.click(screen.getByRole("button", { name: "Continue" }));
}
const draft = {
  entityId: entity.id,
  itemId: item,
  version: 3,
  reference: "J-1",
  quoteNumber: "Q-1",
  customer: "Synthetic customer",
  contactPerson: "Alex",
  phone: "555123",
  contactDetails: {
    email: "alex@example.test",
    mobile: "021 0012345",
    fax: "00123",
    billingAddress: "PO Box 001",
    additionalDetails: "DDI: 00999",
  },
  scope: [{ description: "Install", quantity: "1" }],
  templates: [{ templateRef: "template-a", isDefault: true }],
  defaultTemplate: "template-a",
  missingFields: ["siteAddress"],
};
describe("GL-12 create job", () => {
  it("DEF-097 preselects the template already chosen for the quote and lets the person change it", async () => {
    const { api } = testApi((url) =>
      url.pathname.endsWith("/vwork-templates") ? { ...templates, preferredTemplate: "2" } : {},
    );
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    const select = await screen.findByLabelText("vWork template");
    await waitFor(() => expect(select).toHaveValue("2"));
    fireEvent.change(select, { target: { value: "1" } });
    expect(select).toHaveValue("1");
    expect(screen.getByRole("button", { name: "Continue" })).toBeEnabled();
  });

  it("GL-VJ-CONTACT preserves email, extra details and phone text on submission", async () => {
    let submitted: unknown;
    const { api } = testApi((url, init) => {
      if (url.pathname.endsWith("/vwork-templates")) return templates;
      if (init?.method === "POST") {
        submitted = JSON.parse(String(init.body));
        return { operationId: "00000000-0000-4000-8000-000000000011", outcome: "CREATED" };
      }
      return { ...draft, phone: "+64 02 0012345", siteAddress: "6 Sample Avenue" };
    });
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await selectTemplate();
    expect(await screen.findByLabelText("Email address")).toHaveValue("alex@example.test");
    expect(screen.queryByLabelText("Fax")).not.toBeInTheDocument();
    expect(screen.getByLabelText("Phone")).toHaveAttribute("type", "tel");
    expect(screen.getByLabelText("Phone")).toHaveValue("+64 02 0012345");
    fireEvent.click(screen.getByRole("button", { name: "Create job" }));
    await waitFor(() =>
      expect(submitted).toMatchObject({
        phone: "+64 02 0012345",
        contactDetails: draft.contactDetails,
      }),
    );
  });
  it("shows the minimum quote-derived fields without a separate scope editor", async () => {
    const { api } = testApi((url) =>
      url.pathname.endsWith("/vwork-templates") ? templates : draft,
    );
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await selectTemplate();
    expect(await screen.findByLabelText("Customer")).toHaveValue("Synthetic customer");
    expect(screen.getByLabelText("Contact person")).toHaveValue("Alex");
    expect(screen.getByLabelText("Job description")).toHaveValue("Install");
    expect(screen.queryByText("Scope")).not.toBeInTheDocument();
  });
  it("keeps job details when the user changes the selected template", async () => {
    let submitted: unknown;
    const { api } = testApi((url, init) => {
      if (url.pathname.endsWith("/vwork-templates")) return templates;
      if (init?.method === "POST") {
        submitted = JSON.parse(String(init.body));
        return { operationId: "00000000-0000-4000-8000-000000000011", outcome: "CREATED" };
      }
      return draft;
    });
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await selectTemplate();
    fireEvent.change(await screen.findByLabelText("Site address"), {
      target: { value: "Example Street" },
    });
    fireEvent.change(screen.getByLabelText("vWork template"), { target: { value: "2" } });
    fireEvent.click(screen.getByRole("button", { name: "Create job" }));
    await waitFor(() =>
      expect(submitted).toMatchObject({ templateId: "2", siteAddress: "Example Street" }),
    );
  });
  it("explains when no templates are available", async () => {
    const { api } = testApi(() => ({ templates: [] }));
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    expect(await screen.findByText(/No vWork templates are available/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Continue" })).not.toBeInTheDocument();
  });
  it("requires the site and submits a price-free entity-scoped request", async () => {
    let submitted: unknown;
    const { api } = testApi((url, init) => {
      if (url.pathname.endsWith("/vwork-templates")) return templates;
      if (init?.method === "POST") {
        submitted = JSON.parse(String(init.body));
        return { operationId: "00000000-0000-4000-8000-000000000011", outcome: "CREATED" };
      }
      return draft;
    });
    const completed = vi.fn();
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={completed}
        onAccessDenied={vi.fn()}
      />,
    );
    expect(await screen.findByLabelText("vWork template")).toBeInTheDocument();
    expect(screen.queryByLabelText("Site address")).not.toBeInTheDocument();
    await selectTemplate();
    expect(await screen.findByLabelText("Job description")).toHaveValue("Install");
    expect(screen.getByRole("button", { name: "Create job" })).toBeDisabled();
    fireEvent.change(screen.getByLabelText("Site address"), {
      target: { value: "Example Street" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Create job" }));
    await waitFor(() => expect(completed).toHaveBeenCalledOnce());
    expect(submitted).toMatchObject({
      version: 3,
      reference: "J-1",
      templateId: "1",
      siteAddress: "Example Street",
      scope: [{ description: "Install", quantity: "1" }],
    });
    expect(JSON.stringify(submitted)).not.toMatch(/unitAmount|lineAmount|tax|discount/);
  });
  it("retains entered values when creation fails", async () => {
    const { api } = testApi((url, init) =>
      url.pathname.endsWith("/vwork-templates")
        ? templates
        : init?.method === "POST"
          ? new Response(JSON.stringify({ code: "EXTERNAL_OUTCOME_UNKNOWN" }), {
              status: 502,
              headers: { "Content-Type": "application/problem+json" },
            })
          : draft,
    );
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await selectTemplate();
    fireEvent.change(await screen.findByLabelText("Site address"), {
      target: { value: "Example Street" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Create job" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("vWork could not confirm the job");
    expect(screen.getByLabelText("Site address")).toHaveValue("Example Street");
    expect(screen.getByRole("button", { name: "Create job" })).toBeDisabled();
  });
  it("holds the form when the connection is lost during submission", async () => {
    let attempts = 0;
    const { api } = testApi((url, init) => {
      if (url.pathname.endsWith("/vwork-templates")) return templates;
      if (init?.method === "POST") {
        attempts++;
        throw new TypeError("network unavailable");
      }
      return draft;
    });
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await selectTemplate();
    fireEvent.change(await screen.findByLabelText("Site address"), {
      target: { value: "Example Street" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Create job" }));
    expect(await screen.findByText(/may have been created/i)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Create job" })).toBeDisabled();
    expect(screen.getByLabelText("Site address")).toHaveValue("Example Street");
    expect(attempts).toBe(1);
  });
  it("explains a pre-write lookup failure without claiming a job may exist", async () => {
    const { api } = testApi((url, init) =>
      url.pathname.endsWith("/vwork-templates")
        ? templates
        : init?.method === "POST"
          ? new Response(JSON.stringify({ code: "VWORK_SEARCH_UNAVAILABLE" }), {
              status: 502,
              headers: { "Content-Type": "application/json" },
            })
          : draft,
    );
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await selectTemplate();
    fireEvent.change(await screen.findByLabelText("Site address"), {
      target: { value: "Example Street" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Create job" }));
    expect(await screen.findByText(/vWork job could not be checked/i)).toBeInTheDocument();
    expect(screen.queryByText(/may have been created/i)).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Create job" })).toBeDisabled();
  });
  it("explains when the combined job details are too long", async () => {
    const { api } = testApi((url, init) =>
      url.pathname.endsWith("/vwork-templates")
        ? templates
        : init?.method === "POST"
          ? new Response(JSON.stringify({ code: "VWORK_JOB_DETAILS_TOO_LONG" }), {
              status: 400,
              headers: { "Content-Type": "application/json" },
            })
          : draft,
    );
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await selectTemplate();
    fireEvent.change(await screen.findByLabelText("Site address"), {
      target: { value: "Example Street" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Create job" }));
    expect(await screen.findByText(/shorten the combined/i)).toBeInTheDocument();
  });
  it("rejects a draft from a different entity", async () => {
    const { api } = testApi((url) =>
      url.pathname.endsWith("/vwork-templates")
        ? templates
        : { ...draft, entityId: entities[1]!.id },
    );
    render(
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={item}
        profile={profile}
        onDirty={vi.fn()}
        onCancel={vi.fn()}
        onCompleted={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await selectTemplate();
    expect(await screen.findByRole("alert")).toHaveTextContent("incomplete response");
    expect(screen.queryByRole("button", { name: "Create job" })).not.toBeInTheDocument();
  });
});
