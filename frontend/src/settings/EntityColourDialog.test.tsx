import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { Entity } from "../api/contracts";
import { testApi } from "../test/api";
import { ENTITY_A, ENTITY_B, profile } from "../test/fixtures";
import Settings from "./Settings";

const list: Entity[] = [
  { id: ENTITY_A, displayName: "North", calendarColour: null },
  { id: ENTITY_B, displayName: "South", calendarColour: "#7046a6" },
];

async function open(fail = false, entities = list) {
  const saved: unknown[] = [];
  const onEntitiesChanged = vi.fn();
  const { api } = testApi((url, init) => {
    if (init?.method === "PUT") {
      expect(url.pathname).toBe(`/api/v1/entities/${ENTITY_A}/calendar-colour`);
      const body = JSON.parse(String(init.body)) as { colour: string | null };
      saved.push(body);
      return fail
        ? new Response("{}", { status: 503, headers: { "Content-Type": "application/json" } })
        : { ...entities[0], calendarColour: body.colour };
    }
    return { entityId: url.pathname.split("/")[4], status: "NOT_CONNECTED" };
  });
  render(
    <Settings
      api={api}
      profile={profile}
      entities={entities}
      onDirty={vi.fn()}
      onEntitiesChanged={onEntitiesChanged}
      onAccessDenied={vi.fn()}
    />,
  );
  fireEvent.click(screen.getByRole("button", { name: "Calendar colour for North" }));
  const dialog = within(screen.getByRole("dialog", { name: "Calendar colour for North" }));
  const save = () => fireEvent.click(dialog.getByRole("button", { name: "Save colour" }));
  return { dialog, save, saved, onEntitiesChanged };
}

describe("SCHED-CAL-03 entity colour picker", () => {
  it("saves a preset and refreshes the entities", async () => {
    const { dialog, save, saved, onEntitiesChanged } = await open();
    expect(dialog.getByRole("button", { name: "Save colour" })).toBeDisabled();
    fireEvent.click(dialog.getByRole("radio", { name: "Teal" }));
    save();
    await waitFor(() => expect(onEntitiesChanged).toHaveBeenCalledOnce());
    expect(saved).toEqual([{ colour: "#0f766e" }]);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("accepts a custom colour from the picker or a typed hex code", async () => {
    const { dialog, save, saved } = await open();
    fireEvent.input(dialog.getByLabelText("Colour picker"), { target: { value: "#123456" } });
    expect(dialog.getByLabelText("Hex code")).toHaveValue("#123456");
    fireEvent.change(dialog.getByLabelText("Hex code"), { target: { value: "ABCD" } });
    expect(dialog.getByText(/six letters or numbers/)).toBeInTheDocument();
    expect(dialog.getByRole("button", { name: "Save colour" })).toBeDisabled();
    fireEvent.change(dialog.getByLabelText("Hex code"), { target: { value: "FFFF00" } });
    expect(dialog.getByText(/darkened/i)).toBeInTheDocument();
    save();
    await waitFor(() => expect(saved).toEqual([{ colour: "#ffff00" }]));
  });

  it("warns, without blocking, when another entity uses the colour", async () => {
    const { dialog } = await open();
    fireEvent.click(dialog.getByRole("radio", { name: "Purple" }));
    expect(dialog.getByText(/South already uses this colour/)).toBeInTheDocument();
    expect(dialog.getByRole("button", { name: "Save colour" })).toBeEnabled();
  });

  it("goes back to the automatic colour", async () => {
    const { dialog, save, saved } = await open(false, [
      { id: ENTITY_A, displayName: "North", calendarColour: "#0f766e" },
    ]);
    expect(dialog.getByRole("radio", { name: "Teal" })).toBeChecked();
    fireEvent.click(dialog.getByRole("button", { name: "Use automatic colour" }));
    save();
    await waitFor(() => expect(saved).toEqual([{ colour: null }]));
  });

  it("keeps the choice when saving fails and confirms before discarding it", async () => {
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
    const { dialog, save, onEntitiesChanged } = await open(true);
    fireEvent.click(dialog.getByRole("radio", { name: "Green" }));
    save();
    expect(await dialog.findByRole("alert")).toBeInTheDocument();
    expect(dialog.getByRole("radio", { name: "Green" })).toBeChecked();
    expect(onEntitiesChanged).not.toHaveBeenCalled();
    fireEvent.click(dialog.getByRole("button", { name: "Cancel" }));
    expect(confirm).toHaveBeenCalled();
    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });
});
