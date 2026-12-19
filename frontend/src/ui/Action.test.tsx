import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { Button, Link } from "./Action";

it("UI-001 prevents accidental submission and blocks busy actions", () => {
  const click = vi.fn();
  render(
    <form>
      <Button>Cancel</Button>
      <Button type="submit" busy onClick={click}>
        Saving…
      </Button>
    </form>,
  );
  expect(screen.getByText("Cancel")).toHaveAttribute("type", "button");
  const save = screen.getByText("Saving…");
  expect(save).toHaveAttribute("type", "submit");
  expect(save).toBeDisabled();
  expect(save).toHaveAttribute("aria-busy", "true");
  fireEvent.click(save);
  expect(click).not.toHaveBeenCalled();
});

it("UI-001 preserves native modified clicks and delegates ordinary navigation", () => {
  const go = vi.fn();
  render(
    <Link href="#record" onNavigate={go}>
      Record
    </Link>,
  );
  const link = screen.getByRole("link");
  expect(link).toHaveAttribute("href", "#record");
  expect(fireEvent.click(link, { ctrlKey: true })).toBe(true);
  expect(go).not.toHaveBeenCalled();
  expect(fireEvent.click(link)).toBe(false);
  expect(go).toHaveBeenCalledOnce();
});
