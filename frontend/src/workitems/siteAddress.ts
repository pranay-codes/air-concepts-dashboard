/** DEF-085: mirrors the backend rule (SiteAddress.java), which stays authoritative. */
export const SITE_ADDRESS_HINT = "Enter the physical site address (not a PO Box or Private Bag).";

const postalOnly = /\b(p\.?\s*o\.?\s*box|post\s+office\s+box|private\s+bag)\b/i;

export function validSiteAddress(value: string): boolean {
  const text = value.trim();
  return text.length >= 5 && value.length <= 2000 && /\p{L}/u.test(text) && !postalOnly.test(text);
}
