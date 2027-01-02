import { describe, expect, it } from "vitest";
import {
  ENTITY_PALETTE,
  NEUTRAL_COLOUR,
  PRESET_COLOURS,
  colourFromHex,
  entityColours,
  initials,
} from "./calendarColours";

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
const entity = (id: string, displayName: string, calendarColour: string | null = null) => ({
  id,
  displayName,
  calendarColour,
});

describe("SCHED-CAL-03 entity colours", () => {
  it("uses the design specification's colour for each named entity", () => {
    const colours = entityColours([
      entity("1", "Air Concepts Services"),
      entity("2", "Commercial"),
      entity("3", "HotAS"),
    ]);
    expect(colours.get("1")).toMatchObject({ solid: "#245e9b", surface: "#eaf1fb" });
    expect(colours.get("2")).toMatchObject({ solid: "#7046a6", surface: "#f1ebf9" });
    expect(colours.get("3")).toMatchObject({ solid: "#9a4b10", surface: "#fbefe5" });
  });
  it("gives any other entity a stable, different colour whatever the order", () => {
    const list = [entity("1", "Services"), entity("x", "North"), entity("y", "South")];
    const forward = entityColours(list);
    const reverse = entityColours([...list].reverse());
    for (const { id } of list) expect(reverse.get(id)).toBe(forward.get(id));
    expect(new Set(forward.values()).size).toBe(3);
  });
  it("still colours every entity beyond the palette", () => {
    const many = Array.from({ length: 20 }, (_, i) => entity(`id-${i}`, `Org ${i}`));
    expect(entityColours(many).size).toBe(20);
  });
  it("uses accessible text contrast for every colour", () => {
    const named = entityColours([
      entity("1", "Services"),
      entity("2", "Commercial"),
      entity("3", "HotAS"),
    ]);
    for (const colour of [...named.values(), ...ENTITY_PALETTE, NEUTRAL_COLOUR]) {
      expect(contrast(colour.solid, "#ffffff"), colour.name).toBeGreaterThanOrEqual(4.5);
      expect(contrast(colour.ink, colour.surface), colour.name).toBeGreaterThanOrEqual(4.5);
      expect(contrast(colour.ink, "#ffffff"), colour.name).toBeGreaterThanOrEqual(4.5);
    }
  });
  it("uses a saved colour ahead of the name rules", () => {
    const colours = entityColours([
      entity("1", "Services", "#7046a6"),
      entity("2", "North", "#123456"),
    ]);
    expect(colours.get("1")).toMatchObject({ solid: "#7046a6", surface: "#f1ebf9" });
    expect(colours.get("2")?.solid).toBe("#123456");
  });
  it("offers the nine existing colours as presets, unchanged", () => {
    expect(PRESET_COLOURS).toHaveLength(9);
    for (const preset of PRESET_COLOURS) expect(colourFromHex(preset.solid)).toBe(preset);
  });
  it("keeps any picked colour readable", () => {
    for (const hex of [
      "#ffffff",
      "#ffff00",
      "#000000",
      "#00ff00",
      "#ff00ff",
      "#808080",
      "#fefefe",
    ]) {
      const colour = colourFromHex(hex);
      expect(contrast(colour.solid, "#ffffff"), hex).toBeGreaterThanOrEqual(4.5);
      expect(contrast(colour.ink, colour.surface), hex).toBeGreaterThanOrEqual(4.5);
      expect(contrast(colour.ink, "#ffffff"), hex).toBeGreaterThanOrEqual(4.5);
    }
  });
  it("derives initials for each employee", () => {
    expect(initials("Alex Example")).toBe("AE");
    expect(initials("Priya")).toBe("PR");
    expect(initials("  mere   ana tane ")).toBe("MT");
    expect(initials("")).toBe("?");
  });
});
