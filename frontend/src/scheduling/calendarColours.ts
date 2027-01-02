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

/** The colours offered in Settings: every hand-tuned set above. */
export const PRESET_COLOURS: readonly CalendarColour[] = [
  ...NAMED.map(([, colour]) => colour).reverse(),
  ...ENTITY_PALETTE,
];

export const HEX_COLOUR = /^#[0-9a-f]{6}$/;

function luminance(hex: string): number {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r! + 0.7152 * g! + 0.0722 * b!;
}
const contrast = (a: string, b: string) => {
  const [x, y] = [luminance(a), luminance(b)];
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
};
/** Blends `hex` towards `target`; 0 keeps the colour and 1 gives the target. */
function mix(hex: string, target: string, amount: number): string {
  return `#${[1, 3, 5]
    .map((i) => {
      const from = parseInt(hex.slice(i, i + 2), 16);
      const to = parseInt(target.slice(i, i + 2), 16);
      return Math.round(from + (to - from) * amount)
        .toString(16)
        .padStart(2, "0");
    })
    .join("")}`;
}
function darkenUntil(hex: string, background: string, ratio: number): string {
  let result = hex;
  for (let step = 1; contrast(result, background) < ratio && step <= 20; step++)
    result = mix(hex, "#000000", step / 20);
  return result;
}

/** An accessible card colour set for any picked colour: pale colours are darkened for text and bars. */
export function colourFromHex(hex: string): CalendarColour {
  const preset = PRESET_COLOURS.find((colour) => colour.solid === hex);
  if (preset) return preset;
  const surface = mix(hex, "#ffffff", 0.9);
  const solid = darkenUntil(hex, "#ffffff", 4.5);
  return {
    name: "Custom",
    solid,
    surface,
    ink: darkenUntil(mix(solid, "#000000", 0.4), surface, 7),
  };
}

/** FNV-1a: a stable preferred palette slot for an entity ID. */
function preferredSlot(id: string): number {
  let hash = 0x811c9dc5;
  for (let i = 0; i < id.length; i++) {
    hash ^= id.charCodeAt(i);
    hash = Math.imul(hash, 0x01000193);
  }
  return (hash >>> 0) % ENTITY_PALETTE.length;
}

/**
 * A colour saved in Settings wins. Otherwise named organisations keep their own colour and the rest take
 * a palette slot in ID order.
 */
export function entityColours(entities: readonly Entity[]): Map<string, CalendarColour> {
  const used = new Set<number>();
  const result = new Map<string, CalendarColour>();
  for (const { id, displayName, calendarColour } of [...entities].sort((a, b) =>
    a.id.localeCompare(b.id),
  )) {
    if (calendarColour && HEX_COLOUR.test(calendarColour)) {
      result.set(id, colourFromHex(calendarColour));
      continue;
    }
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
