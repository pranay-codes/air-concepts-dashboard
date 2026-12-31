import { ApiError } from "../api/client";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { entities, profile } from "../test/fixtures";
import { WorkerMappings } from "./WorkerMappings";
import { VworkTemplatesSection } from "./VworkTemplatesSection";

describe("GL-06 entity vWork templates", () => {
  it("saves the chosen default for the correct entity after review", async () => {
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(true);
    const dirty = vi.fn();
    const { api, fetcher } = testApi((_url, init) =>
      init?.method === "PUT" ? JSON.parse(String(init.body)).templates : [],
    );
    render(
      <VworkTemplatesSection
        api={api}
        entity={entities[0]!}
        profile={profile}
        onDirty={dirty}
        onAccessDenied={vi.fn()}
      />,
    );
    const form = await screen.findByRole("form", {
      name: `vWork templates for ${entities[0]!.displayName}`,
    });
    fireEvent.change(within(form).getByLabelText("Template references"), {
      target: { value: "template-a\ntemplate-b" },
    });
    fireEvent.change(within(form).getByLabelText("Default template"), {
      target: { value: "template-b" },
    });
    expect(dirty).toHaveBeenLastCalledWith(true);
    fireEvent.submit(form);
    expect(await screen.findByText("vWork templates saved.")).toBeInTheDocument();
    const calls = fetcher.mock.calls.filter(([, init]) => init?.method === "PUT");
    expect(calls).toHaveLength(1);
    expect(String(calls[0]![0])).toContain(`/entities/${entities[0]!.id}/vwork-templates`);
    expect(JSON.parse(String(calls[0]![1]?.body))).toEqual({
      templates: [
        { templateRef: "template-a", isDefault: false },
        { templateRef: "template-b", isDefault: true },
      ],
    });
    expect(dirty).toHaveBeenLastCalledWith(false);
    expect(confirm).toHaveBeenCalledOnce();
    confirm.mockRestore();
  });

  it("rejects duplicates and requires an explicit default before writing", async () => {
    const { api, fetcher } = testApi(() => []);
    render(
      <VworkTemplatesSection
        api={api}
        entity={entities[0]!}
        profile={profile}
        onDirty={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    const form = await screen.findByRole("form", {
      name: `vWork templates for ${entities[0]!.displayName}`,
    });
    fireEvent.change(within(form).getByLabelText("Template references"), {
      target: { value: "same\nsame" },
    });
    fireEvent.submit(form);
    expect(await within(form).findByRole("alert")).toHaveTextContent("unique");
    fireEvent.change(within(form).getByLabelText("Template references"), {
      target: { value: "one\ntwo" },
    });
    fireEvent.submit(form);
    expect(within(form).getByRole("alert")).toHaveTextContent("default");
    expect(fetcher.mock.calls.some(([, init]) => init?.method === "PUT")).toBe(false);
  });

  it("keeps the entered values on a cross-entity conflict", async () => {
    vi.spyOn(window, "confirm").mockReturnValue(true);
    const { api } = testApi((_url, init) =>
      init?.method === "PUT"
        ? new Response(JSON.stringify({ code: "VWORK_TEMPLATE_IN_USE" }), {
            status: 409,
            headers: { "Content-Type": "application/problem+json" },
          })
        : [],
    );
    render(
      <VworkTemplatesSection
        api={api}
        entity={entities[0]!}
        profile={profile}
        onDirty={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    const form = await screen.findByRole("form", {
      name: `vWork templates for ${entities[0]!.displayName}`,
    });
    fireEvent.change(within(form).getByLabelText("Template references"), {
      target: { value: "shared" },
    });
    fireEvent.change(within(form).getByLabelText("Default template"), {
      target: { value: "shared" },
    });
    fireEvent.submit(form);
    await waitFor(() =>
      expect(within(form).getByRole("alert")).toHaveTextContent("another entity"),
    );
    expect(within(form).getByLabelText("Template references")).toHaveValue("shared");
    vi.restoreAllMocks();
  });
});

describe("FR-01 breakdown and maintenance templates", () => {
  it("DEF-006 saves the mapping against the selected entity and employee", async () => {
    const employeeId = "00000000-0000-4000-8000-000000000090";
    const { api, fetcher } = testApi((url, init) =>
      String(url).endsWith("/available")
        ? [
            { id: "42", name: "Alex Worker" },
            { id: "43", name: "Jay Worker" },
          ]
        : [
            { employeeId, employeeName: "Alex", workerId: init?.method === "PUT" ? "42" : null },
            { employeeId: "jay", employeeName: "Jay", workerId: "43" },
            { employeeId: "kim", employeeName: "Kim", workerId: "99" },
          ],
    );
    render(
      <WorkerMappings
        api={api}
        entity={entities[0]!}
        profile={profile}
        onDirty={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await screen.findByRole("option", { name: /Alex/ });
    fireEvent.change(screen.getByLabelText("Employee"), { target: { value: "kim" } });
    // A mapped worker vWork no longer lists stays visible, so it can be replaced or removed.
    expect(screen.getByLabelText("vWork worker")).toHaveDisplayValue(/Worker 99 \(not in vWork/);
    fireEvent.change(screen.getByLabelText("Employee"), { target: { value: employeeId } });
    expect(screen.getByRole("option", { name: "Jay Worker (mapped to Jay)" })).toBeDisabled();
    fireEvent.change(screen.getByLabelText("vWork worker"), { target: { value: "42" } });
    fireEvent.click(screen.getByRole("button", { name: "Save worker mapping" }));
    expect(await screen.findByRole("option", { name: "Alex (Alex Worker)" })).toBeInTheDocument();
    const put = fetcher.mock.calls.find(([, init]) => init?.method === "PUT")!;
    expect(String(put[0])).toContain("/entities/" + entities[0]!.id + "/vwork-workers");
    expect(JSON.parse(String(put[1]?.body))).toEqual({ employeeId, workerId: "42" });
  });

  it("DEF-006 explains a worker list that vWork could not supply", async () => {
    const { api } = testApi(() => []);
    vi.spyOn(api, "availableVworkWorkers").mockRejectedValue(
      new ApiError(502, "VWORK_WORKERS_UNAVAILABLE"),
    );
    render(
      <WorkerMappings
        api={api}
        entity={entities[0]!}
        profile={profile}
        onDirty={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    expect(await screen.findByText(/could not list its workers/)).toBeInTheDocument();
  });

  it("FR-01 lists unclaimed provider templates even before any manual IDs exist", async () => {
    const { api } = testApi((url) =>
      String(url).includes("vwork-catalogue")
        ? [{ id: "72", name: "Emergency" }]
        : String(url).includes("job-type")
          ? {}
          : [],
    );
    render(
      <VworkTemplatesSection
        api={api}
        entity={entities[0]!}
        profile={profile}
        onDirty={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    await waitFor(() =>
      expect(screen.getAllByRole("option", { name: /Emergency/ })).toHaveLength(3),
    );
  });

  it("offers only the entity's templates and saves an unchosen type as missing", async () => {
    const dirty = vi.fn();
    const { api, fetcher } = testApi((url, init) =>
      init?.method === "PUT"
        ? JSON.parse(String(init.body))
        : String(url).includes("job-type")
          ? {}
          : [{ templateRef: "101", isDefault: true }],
    );
    render(
      <VworkTemplatesSection
        api={api}
        entity={entities[0]!}
        profile={profile}
        onDirty={dirty}
        onAccessDenied={vi.fn()}
      />,
    );
    const form = await screen.findByRole("form", {
      name: `Job type templates for ${entities[0]!.displayName}`,
    });
    const breakdown = within(form).getByLabelText("Breakdown template");
    expect(breakdown).toHaveValue("");
    expect(within(breakdown).getAllByRole("option")).toHaveLength(2);
    fireEvent.change(breakdown, { target: { value: "101" } });
    expect(dirty).toHaveBeenLastCalledWith(true);
    fireEvent.submit(form);
    expect(await screen.findByText("Job type templates saved.")).toBeInTheDocument();
    expect(dirty).toHaveBeenLastCalledWith(false);
    const put = fetcher.mock.calls.find(([, init]) => init?.method === "PUT")!;
    expect(String(put[0])).toContain(`/entities/${entities[0]!.id}/vwork-job-type-templates`);
    expect(JSON.parse(String(put[1]?.body))).toEqual({ breakdownTemplateRef: "101" });
  });
});
