import { expect, it } from "vitest";
import { hasFullAccess, isFinanceRole, isSchedulable } from "./contracts";

it("ADMIN-ROLE has full access and finance access but is never schedulable", () => {
  expect(hasFullAccess("ADMIN")).toBe(true);
  expect(hasFullAccess("DIRECTOR")).toBe(true);
  expect(hasFullAccess("FINANCIAL_ADMIN")).toBe(false);
  expect(hasFullAccess("STANDARD_USER")).toBe(false);
  expect(isFinanceRole("ADMIN")).toBe(true);
  expect(isFinanceRole("FINANCIAL_ADMIN")).toBe(true);
  expect(isFinanceRole("STANDARD_USER")).toBe(false);
  expect(isSchedulable("ADMIN")).toBe(false);
  expect(isSchedulable("DIRECTOR")).toBe(true);
});
