import type { Entity } from "../api/contracts";

/**
 * SCHED-CAL-03: accessible entity calendar colours. `solid` carries white text (≥ 4.5:1), `ink` is
 * readable on `surface` (≥ 4.5:1). Colour is never the only cue: cards also name the entity.
 */
export type CalendarColour = { name: string; solid: string; surface: string; ink: string };

/** The design specification's badge colours for the current organisations, matched by name. */
const NAMED: readonly [RegExp, CalendarColour][] = [
  [/hotas/i, { name: "Orange", solid: "#9a4b10", surface: "#fbefe5", ink: "#5c2806" }],
  [/commercial/i, { name: "Purple", solid: "#7046a6", surface: "#f1ebf9", ink: "#3a1f5a" }],
  [/services/i, { name: "Blue", solid: "#245e9b", surface: "#eaf1fb", ink: "#0d3260" }],
];

/** For any other organisation; colours repeat only beyond this palette. */
export const ENTITY_PALETTE: readonly CalendarColour[] = [
  { name: "Teal", solid: "#0f766e", surface: "#ddf3f1", ink: "#083d39" },
  { name: "Green", solid: "#1e7b34", surface: "#e2f3e6", ink: "#0f3d1a" },
  { name: "Pink", solid: "#b3266b", surface: "#fae3ee", ink: "#5e1236" },
  { name: "Olive", solid: "#5b6b12", surface: "#eef2d9", ink: "#2f380a" },
  { name: "Red", solid: "#b42318", surface: "#fce5e3", ink: "#5c120c" },
  { name: "Cyan", solid: "#0b6e99", surface: "#ddf0f8", ink: "#063a52" },
];

/** FNV-1a: a stable preferred palette slot for an entity ID. */
function preferredSlot(id: string): number {
  let hash = 0x811c9dc5;
  for (let i = 0; i < id.length; i++) {
    hash ^= id.charCodeAt(i);
    hash = Math.imul(hash, 0x01000193);
  }
  return (hash >>> 0) % ENTITY_PALETTE.length;
}

/** Named organisations keep their own colour; the rest take a palette slot in ID order. */
export function entityColours(entities: readonly Entity[]): Map<string, CalendarColour> {
  const used = new Set<number>();
  const result = new Map<string, CalendarColour>();
  for (const { id, displayName } of [...entities].sort((a, b) => a.id.localeCompare(b.id))) {
    const named = NAMED.find(([pattern]) => pattern.test(displayName));
    if (named) {
      result.set(id, named[1]);
      continue;
    }
    let slot = preferredSlot(id);
    if (used.size < ENTITY_PALETTE.length)
      while (used.has(slot)) slot = (slot + 1) % ENTITY_PALETTE.length;
    used.add(slot);
    result.set(id, ENTITY_PALETTE[slot]!);
  }
  return result;
}

export const NEUTRAL_COLOUR: CalendarColour = {
  name: "Grey",
  solid: "#52616b",
  surface: "#eef1f4",
  ink: "#17242e",
};

export function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean);
  if (!words.length) return "?";
  const first = words[0]!.charAt(0);
  const last = words.length > 1 ? words.at(-1)!.charAt(0) : (words[0]!.charAt(1) ?? "");
  return (first + last).toUpperCase();
}
