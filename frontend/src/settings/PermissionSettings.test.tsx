import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { PermissionSettings } from "./PermissionSettings";

it("DEF-087 saves an individual grant while Director access remains locked", async () => {
  const { api } = testApi(() => new Promise(() => {}));
  const module = { id: "scheduling", label: "Scheduling", group: "Service" };
  const matrix = {
    modules: [module],
    users: [
      {
        id: "director",
        displayName: "Director",
        role: "DIRECTOR",
        active: true,
        modules: [{ ...module, level: "READ_WRITE" as const }],
      },
      {
        id: "user",
        displayName: "Employee",
        role: "STANDARD_USER",
        active: true,
        modules: [{ ...module, level: "NO_ACCESS" as const }],
      },
    ],
  };
  vi.spyOn(api, "permissions").mockResolvedValue(matrix);
  const save = vi.spyOn(api, "savePermissions").mockResolvedValue(matrix);
  const onDirty = vi.fn();
  render(<PermissionSettings api={api} onDirty={onDirty} />);
  const cell = await screen.findByRole("combobox", { name: "Scheduling permission for Employee" });
  expect(
    screen.queryByRole("combobox", { name: "Scheduling permission for Director" }),
  ).not.toBeInTheDocument();
  fireEvent.change(cell, { target: { value: "READ_ONLY" } });
  expect(screen.getByRole("status")).toHaveTextContent("Unsaved changes");
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
  await waitFor(() =>
    expect(save).toHaveBeenCalledWith([
      { userId: "user", moduleId: "scheduling", previous: "NO_ACCESS", level: "READ_ONLY" },
    ]),
  );
  expect(await screen.findByText("Permissions saved.")).toBeInTheDocument();
  expect(onDirty).toHaveBeenLastCalledWith(false);
});
