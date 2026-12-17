import { expect, it } from "vitest";
import { bulkChanges, groupModules, pendingKey, type PermissionUser } from "./permissionContracts";

const mod = (id: string, group: string) => ({ id, label: id, group, level: "NO_ACCESS" as const });
const user = (role: string, active = true): PermissionUser => ({
  id: "u1",
  displayName: "U",
  role,
  active,
  modules: [mod("a", "G1"), mod("b", "G2")],
});

it("DEF-087 groups modules by category in server order", () => {
  expect(
    groupModules([mod("a", "G1"), mod("b", "G2"), mod("c", "G1")]).map((g) => [
      g.group,
      g.items.length,
    ]),
  ).toEqual([
    ["G1", 2],
    ["G2", 1],
  ]);
});
it("DEF-087 bulk changes skip Directors and inactive users", () => {
  expect(bulkChanges(user("DIRECTOR"), ["a"], "READ_ONLY", new Map())).toEqual([]);
  expect(bulkChanges(user("STANDARD_USER", false), ["a"], "READ_ONLY", new Map())).toEqual([]);
});
it("DEF-087 bulk changes carry the saved previous level and skip unchanged cells", () => {
  const pending = new Map([
    [
      pendingKey("u1", "b"),
      { userId: "u1", moduleId: "b", previous: "NO_ACCESS" as const, level: "READ_ONLY" as const },
    ],
  ]);
  expect(bulkChanges(user("STANDARD_USER"), ["a", "b"], "READ_ONLY", pending)).toEqual([
    { userId: "u1", moduleId: "a", previous: "NO_ACCESS", level: "READ_ONLY" },
  ]);
});
