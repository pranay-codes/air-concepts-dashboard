/**
 * SCHED-CAL-03: accessible employee calendar colours. `solid` carries white text (≥ 4.5:1), `ink` is
 * readable on `surface` (≥ 4.5:1). Colour is never the only cue: cards also carry initials or names.
 */
export type EmployeeColour = { name: string; solid: string; surface: string; ink: string };
export const EMPLOYEE_PALETTE: readonly EmployeeColour[] = [
  { name: "Blue", solid: "#1a5fb4", surface: "#e3edfb", ink: "#0d3260" },
  { name: "Green", solid: "#1e7b34", surface: "#e2f3e6", ink: "#0f3d1a" },
  { name: "Purple", solid: "#6b3fa0", surface: "#eee6f8", ink: "#3a1f5a" },
  { name: "Orange", solid: "#b4510f", surface: "#fbeadc", ink: "#5c2806" },
  { name: "Teal", solid: "#0f766e", surface: "#ddf3f1", ink: "#083d39" },
  { name: "Pink", solid: "#b3266b", surface: "#fae3ee", ink: "#5e1236" },
  { name: "Indigo", solid: "#3f51b5", surface: "#e6e9f8", ink: "#1f2a63" },
  { name: "Brown", solid: "#8a5a14", surface: "#f5ecdc", ink: "#47300a" },
  { name: "Red", solid: "#b42318", surface: "#fce5e3", ink: "#5c120c" },
  { name: "Cyan", solid: "#0b6e99", surface: "#ddf0f8", ink: "#063a52" },
  { name: "Olive", solid: "#5b6b12", surface: "#eef2d9", ink: "#2f380a" },
  { name: "Magenta", solid: "#8e2da0", surface: "#f5e3f8", ink: "#4a1654" },
];

/** FNV-1a: a stable preferred palette slot for an employee ID. */
function preferredSlot(id: string): number {
  let hash = 0x811c9dc5;
  for (let i = 0; i < id.length; i++) {
    hash ^= id.charCodeAt(i);
    hash = Math.imul(hash, 0x01000193);
  }
  return (hash >>> 0) % EMPLOYEE_PALETTE.length;
}

/**
 * Allocates colours from employee IDs alone, so every view, date and device agrees for the same roster.
 * Employees take their preferred slot in ID order, or the next free one; colours repeat only beyond the
 * palette size. A newly available employee takes a free slot without moving most existing colours.
 */
export function allocateColours(employeeIds: readonly string[]): Map<string, EmployeeColour> {
  const ids = [...new Set(employeeIds)].sort();
  const used = new Set<number>();
  const result = new Map<string, EmployeeColour>();
  for (const id of ids) {
    let slot = preferredSlot(id);
    if (used.size < EMPLOYEE_PALETTE.length)
      while (used.has(slot)) slot = (slot + 1) % EMPLOYEE_PALETTE.length;
    used.add(slot);
    result.set(id, EMPLOYEE_PALETTE[slot]!);
  }
  return result;
}

export const NEUTRAL_COLOUR: EmployeeColour = {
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
