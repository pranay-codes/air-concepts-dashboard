import { render, screen } from "@testing-library/react";
import { afterEach, expect, test, vi } from "vitest";
import { Footer } from "./Footer";

afterEach(() => vi.useRealTimers());

test("shows the Auckland year and links to the company website in a new tab", () => {
  // 11:30 UTC on 31 December is already 2027 in Auckland.
  vi.useFakeTimers();
  vi.setSystemTime(new Date("2026-12-31T11:30:00Z"));
  render(<Footer />);
  expect(screen.getByRole("contentinfo")).toHaveTextContent(
    "© 2027 Built by Insyte Technologies Limited",
  );
  const link = screen.getByRole("link", { name: "Insyte Technologies Limited" });
  expect(link).toHaveAttribute("href", "https://insyte-tech.com");
  expect(link).toHaveAttribute("target", "_blank");
  expect(link).toHaveAttribute("rel", "noopener noreferrer");
});
