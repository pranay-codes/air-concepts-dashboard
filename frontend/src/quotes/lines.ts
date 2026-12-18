/** QP-01: quote line values as typed, and the arithmetic shown beside them. Xero calculates the real totals. */
export const DESCRIPTION_MAX = 4000;
export const MAX_LINES = 50;

export type QuoteLineDraft = {
  description: string;
  quantity?: number | null;
  unitAmount?: number | null;
};
export type LineValue = {
  key: number;
  description: string;
  quantity: string;
  unitAmount: string;
  /** The visit the line was captured on, when it was prefilled. */
  visitId?: string;
};

const quantityPattern = /^\d{1,7}(\.\d{1,4})?$/;
const pricePattern = /^\d{1,10}(\.\d{1,2})?$/;

export const nextKey = (lines: LineValue[]) => Math.max(0, ...lines.map((l) => l.key)) + 1;
export const newLine = (lines: LineValue[]): LineValue => ({
  key: nextKey(lines),
  description: "",
  quantity: "1",
  unitAmount: "",
});

export const fromSaved = (lines: QuoteLineDraft[], start = 1, visitId?: string): LineValue[] =>
  lines.map((line, index) => ({
    key: start + index,
    description: line.description,
    quantity: line.quantity == null ? "" : String(line.quantity),
    unitAmount: line.unitAmount == null ? "" : String(line.unitAmount),
    ...(visitId ? { visitId } : {}),
  }));

/** A line nothing was typed into. It is dropped rather than reported. */
export const isBlank = (line: LineValue) => !line.description.trim() && !line.unitAmount.trim();

export const toDrafts = (lines: LineValue[]): QuoteLineDraft[] =>
  lines
    .filter((line) => !isBlank(line))
    .map((line) => ({
      description: line.description.trim(),
      quantity: line.quantity.trim() ? Number(line.quantity) : null,
      unitAmount: line.unitAmount.trim() ? Number(line.unitAmount) : null,
    }));

/** requirePricing: a quote being created needs a quantity and price; details saved on site do not. */
export function lineProblems(line: LineValue, requirePricing: boolean) {
  const quantity = line.quantity.trim();
  const price = line.unitAmount.trim();
  return {
    description: !line.description.trim()
      ? "Enter a description."
      : line.description.trim().length > DESCRIPTION_MAX
        ? `Shorten the description to ${DESCRIPTION_MAX.toLocaleString("en-NZ")} characters, or split it into two lines.`
        : null,
    quantity:
      (!quantity && !requirePricing) || (quantityPattern.test(quantity) && Number(quantity) > 0)
        ? null
        : "Enter a quantity above 0, with up to 4 decimals.",
    unitAmount:
      (!price && !requirePricing) || pricePattern.test(price)
        ? null
        : "Enter a price of 0 or more, with up to 2 decimals.",
  };
}

export const hasProblems = (lines: LineValue[], requirePricing: boolean) =>
  lines.some(
    (line) =>
      (requirePricing || !isBlank(line)) &&
      Object.values(lineProblems(line, requirePricing)).some(Boolean),
  );

/** Whole cents, rounded half up per line as Xero does. Null until both values are valid. */
export function lineCents(line: LineValue): number | null {
  const quantity = line.quantity.trim();
  const price = line.unitAmount.trim();
  if (!quantityPattern.test(quantity) || !pricePattern.test(price)) return null;
  const scaled = (value: string, places: number) => {
    const [whole = "", fraction = ""] = value.split(".");
    return BigInt(whole + fraction.padEnd(places, "0"));
  };
  return Number((scaled(quantity, 4) * scaled(price, 2) + 5000n) / 10000n);
}

export function totals(lines: LineValue[], taxRate?: number) {
  const amounts = lines.map((line) => lineCents(line) ?? 0);
  const subtotal = amounts.reduce((sum, cents) => sum + cents, 0);
  const tax = amounts.reduce((sum, cents) => sum + Math.round((cents * (taxRate ?? 0)) / 100), 0);
  return { subtotal, tax, total: subtotal + tax };
}
