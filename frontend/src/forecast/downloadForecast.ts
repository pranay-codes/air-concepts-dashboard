import type { ForecastFile } from "../api/client";

export function downloadForecast(file: ForecastFile) {
  const url = URL.createObjectURL(file.blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = file.filename;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 30_000);
}
