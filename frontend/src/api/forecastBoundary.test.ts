import { expect, it, vi } from "vitest";
import { ApiClient } from "./client";
import { DashboardApi } from "./dashboard";
const a = "10000000-0000-4000-8000-000000000001",
  b = "10000000-0000-4000-8000-000000000002";
it("FR-UC04-21 sends no workbook upload for the selected grid export", async () => {
  const fetcher = vi.fn(
    async () =>
      new Response(new Blob(["workbook"]), {
        headers: {
          "Content-Type": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
          "Content-Disposition":
            'attachment; filename="forecast-services-2026-11-20261128-1200.xlsx"',
          "X-Forecast-Reconciled": "true",
          "X-Forecast-Generated-At": "2026-11-28T00:00:00Z",
        },
      }),
  );
  const client = new ApiClient(
    "",
    {
      getAccessToken: async () => "synthetic",
      requestCode: vi.fn(),
      verifyCode: vi.fn(),
      signOut: vi.fn(),
      onSessionChange: () => () => {},
    },
    fetcher,
  );
  await new DashboardApi(client).exportForecastGrid(a, "2026-11");
  expect(fetcher).toHaveBeenCalledWith(
    `/api/v1/entities/${a}/forecast/grid-export?startMonth=2026-11`,
    expect.not.objectContaining({ body: expect.anything() }),
  );
});
const months = () =>
  Array.from({ length: 12 }, (_, i) => ({
    month: new Date(Date.UTC(2026, 3 + i, 1)).toISOString().slice(0, 7),
    state: "GENERATED" as const,
    generatable: false,
    generatedAt: null,
    pendingNewItems: 0,
    opening: "100.00",
    closing: "100.00",
    receipts: "0.00",
    payments: "0.00",
    net: "0.00",
    receiptCount: 0,
    paymentCount: 0,
    containsOverdue: false,
  }));
function api(body: unknown) {
  return new DashboardApi(
    new ApiClient(
      "",
      {
        getAccessToken: async () => "synthetic",
        requestCode: vi.fn(),
        verifyCode: vi.fn(),
        signOut: vi.fn(),
        onSessionChange: () => () => {},
      },
      async () =>
        new Response(JSON.stringify(body), { headers: { "Content-Type": "application/json" } }),
    ),
  );
}
it("FR-UC04-13 rejects a duplicate entity summary instead of silently omitting an authorised entity", async () => {
  const summary = {
    entityId: a,
    entityName: "Synthetic",
    months: months(),
    exceptions: [],
    complete: true,
  };
  await expect(
    api({
      financialYearStart: "2026-04",
      financialYearLabel: "2026-2027",
      months: months(),
      entities: [summary, summary],
      complete: true,
    }).combinedForecast([a, b], 2026),
  ).rejects.toMatchObject({ code: "INVALID_RESPONSE" });
});
it("FR-UC04-05 rejects month rows that do not match the selected 12-month period", async () => {
  const rows = months();
  rows[0] = { ...rows[0]!, month: "2026-10" };
  const body = {
    entityId: a,
    entityName: "Synthetic",
    financialYearStart: "2026-04",
    financialYearLabel: "2026-2027",
    months: rows,
    totals: { receipts: "0.00", payments: "0.00", closing: "100.00" },
    beyondWindow: { receipts: "0.00", payments: "0.00" },
    exceptions: [],
    exclusions: [],
    lastSuccessfulSyncAt: null,
    lastRun: null,
    syncStale: true,
    openingBalanceSource: null,
  };
  await expect(api(body).forecast(a, 2026)).rejects.toMatchObject({
    code: "INVALID_RESPONSE",
  });
});
