import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { entities, profile } from "../test/fixtures";
import { VworkGroupsSection } from "./VworkGroupsSection";

const entity = entities[0]!;
const other = entities[1]!;

function respond(saved: unknown[] = []) {
  return (url: URL, init?: RequestInit) => {
    if (url.pathname.endsWith("/api/v1/vwork/groups"))
      return [
        { groupId: "101", name: "HotAS Heat Pumps" },
        { groupId: "102", name: "Air Concepts Services", entityId: other.id },
        { groupId: "103", name: "Air Concepts (Projects)", entityId: entity.id },
      ];
    if (init?.method === "PUT") return JSON.parse(String(init.body)).groups;
    return saved;
  };
}

describe("GL-COMPLETE-01 vWork groups for an entity", () => {
  it("shows the entity's groups checked and other entities' groups unavailable", async () => {
    const { api } = testApi(respond([{ groupId: "103", name: "Air Concepts (Projects)" }]));
    render(
      <VworkGroupsSection
        api={api}
        entity={entity}
        profile={profile}
        onDirty={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    const form = await screen.findByRole("form", {
      name: `vWork groups for ${entity.displayName}`,
    });
    expect(within(form).getByRole("checkbox", { name: /Air Concepts \(Projects\)/ })).toBeChecked();
    expect(within(form).getByRole("checkbox", { name: /HotAS Heat Pumps/ })).not.toBeChecked();
    const taken = within(form).getByRole("checkbox", { name: /Air Concepts Services/ });
    expect(taken).toBeDisabled();
    expect(within(form).getByText("Mapped to another entity")).toBeInTheDocument();
  });

  it("saves the selected groups for the correct entity after review", async () => {
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(true);
    const dirty = vi.fn();
    const { api, fetcher } = testApi(
      respond([{ groupId: "103", name: "Air Concepts (Projects)" }]),
    );
    render(
      <VworkGroupsSection
        api={api}
        entity={entity}
        profile={profile}
        onDirty={dirty}
        onAccessDenied={vi.fn()}
      />,
    );
    const form = await screen.findByRole("form", {
      name: `vWork groups for ${entity.displayName}`,
    });
    fireEvent.click(within(form).getByRole("checkbox", { name: /HotAS Heat Pumps/ }));
    expect(dirty).toHaveBeenCalledWith(true);
    fireEvent.click(within(form).getByRole("button", { name: "Save vWork groups" }));
    await screen.findByText("vWork groups saved.");
    expect(confirm).toHaveBeenCalled();
    const put = fetcher.mock.calls.find(
      ([, init]) => (init as RequestInit | undefined)?.method === "PUT",
    )!;
    expect(String(put[0])).toContain(`/api/v1/entities/${entity.id}/vwork-groups`);
    expect(JSON.parse(String((put[1] as RequestInit).body))).toEqual({
      groups: [
        { groupId: "101", name: "HotAS Heat Pumps" },
        { groupId: "103", name: "Air Concepts (Projects)" },
      ],
    });
    await waitFor(() => expect(dirty).toHaveBeenLastCalledWith(false));
    confirm.mockRestore();
  });

  it("does not save when the Director cancels the review", async () => {
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
    const { api, fetcher } = testApi(respond());
    render(
      <VworkGroupsSection
        api={api}
        entity={entity}
        profile={profile}
        onDirty={vi.fn()}
        onAccessDenied={vi.fn()}
      />,
    );
    const form = await screen.findByRole("form", {
      name: `vWork groups for ${entity.displayName}`,
    });
    fireEvent.click(within(form).getByRole("checkbox", { name: /HotAS Heat Pumps/ }));
    fireEvent.click(within(form).getByRole("button", { name: "Save vWork groups" }));
    expect(
      fetcher.mock.calls.some(([, init]) => (init as RequestInit | undefined)?.method === "PUT"),
    ).toBe(false);
    confirm.mockRestore();
  });
});
