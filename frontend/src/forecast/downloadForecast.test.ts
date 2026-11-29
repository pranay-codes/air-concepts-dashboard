import { expect, it, vi } from "vitest";
import { downloadForecast } from "./downloadForecast";

it("FR-UC04-19 downloads the completed workbook with its entity-specific filename", () => {
  vi.useFakeTimers();
  const create = vi.fn(() => "blob:forecast");
  const revoke = vi.fn();
  vi.stubGlobal("URL", { createObjectURL: create, revokeObjectURL: revoke });
  const click = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (
    this: HTMLAnchorElement,
  ) {
    expect(this.download).toBe("forecast-services-2026-11-20261110-1000.xlsx");
    expect(this.href).toBe("blob:forecast");
  });
  const blob = new Blob(["synthetic"]);
  downloadForecast({
    blob,
    filename: "forecast-services-2026-11-20261110-1000.xlsx",
    reconciled: true,
    warnings: [],
    generatedAt: "2026-11-10T00:00:00Z",
  });
  expect(create).toHaveBeenCalledWith(blob);
  expect(click).toHaveBeenCalledOnce();
  vi.advanceTimersByTime(30_000);
  expect(revoke).toHaveBeenCalledWith("blob:forecast");
  click.mockRestore();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});
