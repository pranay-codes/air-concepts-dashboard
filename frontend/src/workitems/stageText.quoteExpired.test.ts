import { describe, expect, it } from "vitest";
import { attentionLabel } from "./stageText";

describe("SR-FR-18 expired quote", () => {
  it("explains what to do with an expired quote on a service request", () => {
    expect(attentionLabel("QUOTE_EXPIRED", "QUOTED")).toMatch(/expiry date/);
  });
});
