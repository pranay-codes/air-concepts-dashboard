import { describe, expect, it } from "vitest";
import { EMPLOYEE_PALETTE, NEUTRAL_COLOUR, allocateColours, initials } from "./employeeColours";

function luminance(hex: string) {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r! + 0.7152 * g! + 0.0722 * b!;
}
const contrast = (a: string, b: string) => {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (hi! + 0.05) / (lo! + 0.05);
};

describe("SCHED-CAL-03 employee colours", () => {
  it("uses accessible text contrast for every palette colour", () => {
    for (const colour of [...EMPLOYEE_PALETTE, NEUTRAL_COLOUR]) {
      expect(contrast(colour.solid, "#ffffff"), colour.name).toBeGreaterThanOrEqual(4.5);
      expect(contrast(colour.ink, colour.surface), colour.name).toBeGreaterThanOrEqual(4.5);
      expect(contrast(colour.ink, "#ffffff"), colour.name).toBeGreaterThanOrEqual(4.5);
    }
  });
  it("is consistent whatever order or subset of the roster is loaded", () => {
    const ids = Array.from({ length: 10 }, (_, i) => `employee-${i}`);
    const forward = allocateColours(ids);
    const reverse = allocateColours([...ids].reverse());
    for (const id of ids) expect(reverse.get(id)).toBe(forward.get(id));
  });
  it("gives up to twelve employees distinct colours and repeats only beyond the palette", () => {
    const ids = Array.from({ length: 12 }, (_, i) => `00000000-0000-4000-8000-0000000009${i}`);
    expect(new Set(allocateColours(ids).values()).size).toBe(12);
    const more = allocateColours([...ids, "extra-1", "extra-2"]);
    expect(more.size).toBe(14);
  });
  it("keeps most existing colours when a new employee becomes available", () => {
    const ids = Array.from({ length: 6 }, (_, i) => `person-${i}`);
    const before = allocateColours(ids);
    const after = allocateColours([...ids, "person-new"]);
    const kept = ids.filter((id) => before.get(id) === after.get(id));
    expect(kept.length).toBeGreaterThanOrEqual(5);
  });
  it("derives initials so colour is never the only cue", () => {
    expect(initials("Alex Example")).toBe("AE");
    expect(initials("Priya")).toBe("PR");
    expect(initials("  mere   ana tane ")).toBe("MT");
    expect(initials("")).toBe("?");
  });
});
