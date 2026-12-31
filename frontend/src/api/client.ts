import type { AuthService } from "../auth/authService";

const messages = {
  DRAFT_QUOTE_IN_PROGRESS: "A quote is already being created for this request. Reload in a moment.",
  QUOTE_CONTACT_REQUIRED: "Link a Xero contact to this request before creating a quote.",
  QUOTE_NOT_ENABLED: "Quotes are not set up for this organisation.",
  SERVICE_REQUEST_HAS_QUOTE: "This request already has a quote. Reload to see it.",
  XERO_ACCESS_REJECTED: "Xero refused access. Ask a Director to reconnect Xero.",
  XERO_QUOTE_ATTEMPT_FAILED: "That attempt failed. Close the form and try again.",
  ADDRESS_LOOKUP_UNAVAILABLE:
    "Address suggestions are unavailable. You can still type the address.",
  XERO_QUOTE_REJECTED: "Xero rejected the quote. Check the lines, then try again.",
  XERO_QUOTE_UNCONFIRMED:
    "An earlier attempt may have created a quote. Check Xero before trying again.",
  QUOTE_ALREADY_IN_XERO: "This request has a quote. Edit the quote instead.",
  QUOTE_CHANGED_IN_XERO: "This quote changed in Xero. Reload it before saving.",
  QUOTE_INVALID: "Check the lines and expiry date, then try again.",
  QUOTE_NOT_EDITABLE: "This quote can no longer be edited here. Reload it to see why.",
  XERO_QUOTE_UPDATE_UNKNOWN:
    "Xero did not confirm the change. Reload the quote and check it before saving again.",
  XERO_QUOTE_UNKNOWN:
    "Xero did not confirm whether the quote was created. Check Xero before trying again.",
  SCHEDULE_CONTACT_CHANGED:
    "The linked contact is unavailable for this entity's current Xero connection. Select it again or remove the link while keeping the copied details.",
  SCHEDULE_INVALID: "Check the schedule details, active employees and connected entity.",
  SCHEDULE_CHANGED: "This schedule changed. Close and reopen it before trying again.",
  CREATE_JOB_INVALID: "Complete the required job fields and choose a template for this entity.",
  VWORK_JOB_DETAILS_TOO_LONG:
    "Shorten the combined description, scope and notes before creating the job.",
  VWORK_TEMPLATES_UNAVAILABLE: "vWork templates could not be read. Try again later.",
  SITE_ADDRESS_INVALID: "Enter the physical site address (not a PO Box or Private Bag).",
  VWORK_CUSTOMER_FAILED:
    "The vWork customer could not be saved, so no job was created. Go back to the job and retry.",
  VWORK_ASSET_FAILED:
    "The vWork site asset could not be checked or created, so no job was created. Go back to the job and retry.",
  VWORK_ASSET_DISABLED:
    "The vWork asset for this site is disabled. Enable it in vWork, then go back to the job and retry.",
  VWORK_CAPABILITY_UNVERIFIED: "Job creation is unavailable until vWork templates are verified.",
  VWORK_SEARCH_UNAVAILABLE:
    "The vWork job could not be checked. Return to the job before trying again.",
  VWORK_SEARCH_UNVERIFIED:
    "No matching vWork job was confirmed. The previous creation attempt remains on hold for review.",
  VWORK_MULTIPLE_MATCHES:
    "Multiple vWork jobs match this reference. Review them before continuing.",
  VWORK_LINK_UNVERIFIED:
    "The matching vWork job could not be safely linked. Review its reference and group.",
  EXTERNAL_OUTCOME_UNKNOWN: "The outcome needs review before trying again.",
  QUOTE_ACCEPT_UNAVAILABLE: "Accepting quotes in Xero is unavailable for this connection.",
  QUOTE_ACCEPT_RECORD_FAILED:
    "Xero accepted the quote, but the dashboard could not record it. Review the job before trying again.",
  OPERATION_ALREADY_EXISTS: "Review the existing job operation before trying again.",
  SYNC_IN_PROGRESS: "A sync is already running for this entity.",
  SYNC_RATE_LIMITED: "Wait one minute before syncing this entity again.",
  QUOTE_SYNC_COMPLETENESS_UNVERIFIED:
    "Xero refresh could not confirm that all quotes were returned.",
  QUOTE_SYNC_INVOICE_CHECK_REQUIRED:
    "Xero refresh needs a confirmed invoice check before it can finish.",
  INVOICE_SYNC_PARTIAL:
    "Some invoice checks could not be completed. Retry or ask an administrator to review.",
  INVOICE_STATUS_PARTIAL: "Some invoices could not be checked in Xero. Try again shortly.",
  INVOICE_STATUS_REMAINING: "Not all invoices were checked. The rest are checked on the next sync.",
  INVOICE_STATUS_CHECK_FAILED: "Invoice statuses were not checked. Try again.",
  GREEN_LINE_DISABLED: "The workflow is not enabled for this entity.",
  XERO_DAILY_BUDGET_RESERVED: "Xero's daily request allowance is nearly used. Try again later.",
  XERO_DAILY_BUDGET_UNAVAILABLE:
    "Xero's remaining request allowance could not be checked. Try again later.",
  XERO_SCOPE_REQUIRED: "Xero permissions need attention from a Director in Settings.",
  FORECAST_PERIOD_INVALID: "Choose the current month or one of the previous 12 months.",
  FORECAST_INPUT_INVALID: "Check the highlighted forecast fields.",
  FORECAST_RECORD_UNAVAILABLE: "This forecast record is unavailable for the selected entity.",
  FORECAST_DOCUMENT_NOT_OUTSTANDING: "This document is no longer outstanding. Refresh its details.",
  FORECAST_SPLIT_SUM_MISMATCH: "Split amounts must add up to the outstanding balance.",
  FORECAST_EXCLUSION_REASON_REQUIRED: "Enter an exclusion reason of 1–500 characters.",
  FORECAST_TEMPLATE_INVALID: "Choose a standard v1 .xlsx workbook no larger than 5 MiB.",
  FORECAST_TEMPLATE_CAPACITY: "The workbook supports at most 200 contributions on each Xero sheet.",
  FORECAST_FORMULA_UNSUPPORTED:
    "The workbook contains unsupported formulas. Check the listed cells.",
  FORECAST_SYNC_IN_PROGRESS:
    "A forecast sync is already running. Check History before requesting another.",
  FORECAST_SYNC_TOO_MANY_CHANGES:
    "More than 200 settlement checks are needed. Ask an administrator to review and rerun sync.",
  FORECAST_SYNC_EXPIRED: "This sync expired. Check History and request a new run.",
  FORECAST_SYNC_FAILED: "Sync did not complete. Check History before retrying.",
  FORECAST_SYNC_REQUIRED: "Run Sync Workflows before creating a forecast.",
  FORECAST_CURRENCY_UNSUPPORTED:
    "Foreign-currency documents need an approved conversion rule before this forecast can be shown.",
  FORECAST_TENANT_CHANGED:
    "The Xero organisation changed. Ask an administrator to review the forecast mapping.",
  FORECAST_CONFLICT_UNAVAILABLE: "This conflict was already resolved. Refresh the document.",
  SESSION_ENDED: "Your session has ended. Sign in again.",
  ACCESS_DENIED: "Your access has changed. Check your permissions or contact a Director.",
  INVALID_REQUEST: "Check the entered values and try again.",
  INVALID_RESPONSE: "This section returned an incomplete response. Try again.",
  RECORD_UNAVAILABLE: "This record is no longer available. Refresh the list.",
  RECORD_CHANGED: "This record changed. Refresh its details before trying again.",
  WORK_ITEM_CHANGED: "This job changed. Refresh its details before trying again.",
  OPERATION_IN_PROGRESS: "Resolve the existing operation before closing this job.",
  WORK_ITEM_NOT_FOUND: "This job is no longer available. Refresh the list.",
  STAGE_ACTION_NOT_ALLOWED: "This action is no longer available. Refresh the job.",
  REASON_REQUIRED: "Enter a reason of 1–500 characters.",
  RECORD_CONFLICT: "These details conflict with an existing record. Refresh and check them.",
  REQUEST_FAILED: "The request could not be completed. Try again.",
  REQUEST_TIMEOUT: "The request timed out. Try again.",
  NETWORK_ERROR: "Could not reach the dashboard. Check your connection and try again.",
  REQUEST_RATE_LIMITED: "Requests are limited. Wait before retrying.",
  XERO_NOT_CONNECTED:
    "This entity is not connected to Xero. Ask a Director to connect it in Settings.",
  VWORK_KEY_REJECTED: "vWork rejected this key. Check it and try again.",
  VWORK_KEY_INVALID: "Enter a valid vWork API key.",
  VWORK_KEY_NOT_CONFIGURED: "The vWork encryption setup needs attention from the setup owner.",
  VWORK_NOT_CONFIGURED: "The vWork integration is not configured.",
  VWORK_CONNECTION_CHANGED: "The vWork connection changed. Refresh and try again.",
  VWORK_VERIFICATION_FAILED: "The vWork connection could not be verified. Try again.",
  VWORK_TEMPLATE_IN_USE: "A template is already assigned to another entity. Check the references.",
  VWORK_GROUP_REQUIRED: "Choose this entity's vWork group in Settings first.",
  VWORK_WORKERS_UNAVAILABLE: "vWork could not list its workers. Check the connection and retry.",
  VWORK_WORKER_IN_USE: "This vWork worker is assigned to another employee in this entity.",
  VWORK_WORKER_INVALID: "Choose an active employee and a worker from this entity's vWork group.",
  VWORK_TEMPLATES_INVALID: "Enter unique template references and choose one default.",
  XERO_RECONNECT_REQUIRED: "Xero access needs to be reconnected by a Director in Settings.",
  XERO_ORGANISATION_ACCESS_DENIED:
    "Xero refused access to this entity. Ask a Director to check its connection.",
  XERO_RATE_LIMITED: "Xero has limited requests. Wait before retrying.",
  XERO_PROVIDER_FAILED: "Xero could not confirm this request. Retry or check the connection.",
  XERO_UNAVAILABLE: "Xero is unavailable. Retry when the connection is restored.",
  XERO_INVALID_RESPONSE: "Xero returned incomplete data. Retry this request.",
  XERO_INVOICE_REJECTED: "Xero rejected the draft invoice. Check its details and retry.",
  XERO_INVOICE_VALIDATION_FAILED:
    "Xero rejected the draft invoice. Correct the invoice details and try again.",
  XERO_CONFIGURATION_ERROR: "The Xero setup needs attention from the setup owner.",
  XERO_CONNECTION_CHANGED: "This entity's connection changed. Refresh before trying again.",
  XERO_TENANT_CHANGED:
    "This entity's Xero connection changed. Ask a Director to review its jobs before continuing.",
  XERO_CONNECTION_CONFLICT:
    "This Xero organisation is already connected or the request changed. Refresh Settings.",
  XERO_AUTH_EXPIRED: "This authorisation attempt expired. Connect Xero again.",
  XERO_CONSENT_DENIED: "Xero permission was not granted. You can connect again when ready.",
  XERO_AUTHORIZATION_FAILED: "Xero authorisation could not be confirmed. Connect again.",
  XERO_TENANT_NOT_AUTHORISED: "Choose a currently authorised Xero organisation.",
  XERO_TENANT_MISMATCH:
    "Xero authorised a different organisation. Reconnect again to use the organisation already linked to this entity.",
  XERO_DOCUMENT_UNAVAILABLE: "Xero could not find this document. Refresh the list.",
  ATTACHMENT_UNAVAILABLE: "This attachment is no longer available. Refresh the document.",
  ATTACHMENT_TOO_LARGE: "This attachment exceeds the 25 MiB download limit.",
  ASSIGNEE_UNAVAILABLE: "Choose a currently active dashboard user.",
  USER_CHANGED: "The user changed during the request. Refresh their details.",
  USER_CONFLICT: "These user details conflict with an existing or pending account. Refresh Users.",
  USER_UNAVAILABLE: "This user is no longer available. Refresh Users.",
  VWORK_JOB_NOT_FOUND: "This vWork job is no longer available. Refresh the list.",
  VWORK_JOB_CHANGED: "This job changed. Refresh it before trying again.",
  VWORK_JOB_UNMAPPED: "This job is no longer in a vWork group mapped to this entity.",
  VWORK_NOT_CONNECTED: "vWork is not connected. Ask a Director to check the connection.",
  VWORK_RATE_LIMITED: "vWork has limited requests. Wait before retrying.",
  VWORK_NOTE_FAILED: "vWork did not accept the note yet. It will be retried.",
  NOTE_NOT_FOUND: "This note is no longer available. Refresh the job.",
  INVALID_VWORK_JOB: "This vWork job is not valid.",
  INVALID_VWORK_JOB_QUERY: "Check the search and page limits.",
  INVALID_SELECTION: "Select between 1 and 100 jobs.",
  JOB_NOT_COMPLETED: "Only a completed vWork job can be invoiced or linked.",
  INVOICE_ALREADY_LINKED: "This job already has an invoice. Unlink it first.",
  INVOICE_LINKED_ELSEWHERE: "That invoice is already linked to another vWork job.",
  INVOICE_NOT_FOUND: "That sales invoice was not found in this entity's Xero organisation.",
  INVOICE_NOT_LINKABLE: "A voided or deleted invoice cannot be linked.",
  INVOICE_CONTACT_MISMATCH: "That invoice is for a different Xero contact than the job's quote.",
  NO_INVOICE_LINKED: "This job has no linked invoice.",
  NO_INVOICE_NEEDED: "This job is marked as needing no invoice.",
  INVOICE_LOOKUP_UNAVAILABLE: "Existing Xero invoices could not be checked. Try again shortly.",
  INVOICE_CREATE_UNAVAILABLE: "Invoice creation is unavailable for this connection.",
  INVOICE_BILLING_REQUIRED: "Enter the billing details for this job.",
  INVOICE_BILLING_INCOMPLETE:
    "Enter the contact, currency and every line with quantity, unit amount, account code and tax type.",
  QUOTE_NOT_ACCEPTED: "The linked quote must be accepted in Xero before it can be invoiced.",
  QUOTE_INVOICE_DATA_INCOMPLETE: "The quote is missing information needed to prepare an invoice.",
  CONTACT_SEARCH_INVALID: "Search for 2 to 100 characters.",
  OWNER_UNAVAILABLE: "Choose an active Director or Financial Admin.",
  SERVICE_REQUEST_ALREADY_LINKED:
    "That record, or one connected to it, is already on another request.",
  SERVICE_REQUEST_CHANGED: "This request changed. Reload it before continuing.",
  SERVICE_REQUEST_CLOSED: "This request is closed. Reopen it before making changes.",
  SERVICE_REQUEST_INVALID: "Check the request details and try again.",
  SERVICE_REQUEST_VISIT_INVOICE_LOCKED:
    "This visit must stay on its original request. Ask finance to check the invoice status.",
  SERVICE_REQUEST_LINKED_THROUGH:
    "This record follows its quote or job. Remove that record instead.",
  SERVICE_REQUEST_NOT_DELETABLE: "This request now has linked records, so it cannot be deleted.",
  SERVICE_REQUEST_RECORD_UNUSABLE:
    "That record is cancelled, deleted or from a different Xero organisation.",
  SERVICE_REQUEST_UNFINISHED_WORK:
    "A linked job is not finished. A Director can confirm that the request should close anyway.",
  XERO_CONTACT_ATTEMPT_LIMIT: "Too many attempts. Create the contact in Xero, then link it.",
  XERO_CONTACT_CREATE_DISABLED:
    "Creating Xero contacts is switched off. Create the contact in Xero, then link it.",
  XERO_CONTACT_IN_PROGRESS: "A contact with this name is already being created. Reload shortly.",
  XERO_CONTACT_REJECTED:
    "Xero refused to create this contact. Check whether it already exists in Xero.",
  XERO_CONTACT_UNCONFIRMED:
    "The last attempt was not confirmed. Wait ten minutes, then try again; Xero is searched first.",
  XERO_CONTACT_UNKNOWN:
    "Xero did not confirm whether the contact was created. Try again in ten minutes.",
  STATUS_ACTION_NOT_ALLOWED: "This action is not available for this job now. Refresh it.",
} as const;
type Code = keyof typeof messages;

/** Deliberately contains no raw body, request URL, token or provider exception cause. */
export class ApiError extends Error {
  readonly retryAt: number | undefined;
  constructor(
    readonly status: number,
    readonly code: Code,
    readonly upstreamStatus?: number,
    readonly retryAfterSeconds?: number,
    readonly problems: TemplateProblem[] = [],
    readonly fieldErrors: Record<string, string> = {},
    message?: string,
  ) {
    super(message ?? messages[code]);
    this.retryAt =
      retryAfterSeconds === undefined ? undefined : Date.now() + retryAfterSeconds * 1000;
  }
}
export interface TemplateProblem {
  sheet: string;
  cell: string;
  expected: string;
}
export interface ForecastFile {
  blob: Blob;
  filename: string;
  reconciled: boolean;
  warnings: string[];
  generatedAt: string;
}
export function apiMessage(error: unknown): string {
  return error instanceof ApiError ? error.message : messages.REQUEST_FAILED;
}
export function isAccessFailure(error: unknown): boolean {
  return error instanceof ApiError && (error.status === 401 || error.status === 403);
}
export function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

type JsonOptions = {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  body?: unknown;
  timeoutMs?: number;
};
const binaryTypes = new Set([
  "application/octet-stream",
  "application/pdf",
  "image/png",
  "image/jpeg",
  "image/gif",
  "image/webp",
]);

/** Shared transport; feature adapters supply generated types plus boundary validators. */
export class ApiClient {
  private readonly baseUrl: string;
  constructor(
    baseUrl: string,
    private readonly auth: AuthService,
    private readonly fetcher: typeof fetch = fetch,
  ) {
    this.baseUrl = baseUrl.replace(/\/+$/, "");
    if (this.baseUrl) {
      try {
        const url = new URL(this.baseUrl);
        const loopback = ["localhost", "127.0.0.1", "[::1]"].includes(url.hostname);
        if (
          (url.protocol !== "https:" && !(url.protocol === "http:" && loopback)) ||
          url.username ||
          url.password ||
          url.search ||
          url.hash ||
          url.pathname !== "/"
        )
          throw new Error();
      } catch {
        throw new ApiError(0, "INVALID_REQUEST");
      }
    }
  }

  json<T>(
    path: string,
    validate: (value: unknown) => value is T,
    signal?: AbortSignal,
    options: JsonOptions = {},
  ): Promise<T> {
    return this.execute(path, signal, options, "application/json", async (response) => {
      const type = response.headers.get("Content-Type")?.split(";")[0]?.trim().toLowerCase();
      if (type !== "application/json" && !type?.endsWith("+json"))
        throw new ApiError(502, "INVALID_RESPONSE");
      let value: unknown;
      try {
        value = await response.json();
      } catch {
        throw new ApiError(502, "INVALID_RESPONSE");
      }
      if (!validate(value)) throw new ApiError(502, "INVALID_RESPONSE");
      return value;
    });
  }

  download(path: string, signal?: AbortSignal): Promise<Blob> {
    return this.execute(path, signal, {}, "application/octet-stream", async (response) => {
      const type = response.headers.get("Content-Type")?.split(";")[0]?.trim().toLowerCase();
      if (!type || !binaryTypes.has(type)) throw new ApiError(502, "INVALID_RESPONSE");
      const length = response.headers.get("Content-Length");
      if (length && Number(length) > 25 * 1024 * 1024)
        throw new ApiError(413, "ATTACHMENT_TOO_LARGE");
      const blob = await response.blob();
      if (blob.size > 25 * 1024 * 1024) throw new ApiError(413, "ATTACHMENT_TOO_LARGE");
      return blob;
    });
  }

  forecastExport(path: string, signal?: AbortSignal): Promise<ForecastFile> {
    return this.execute(
      path,
      signal,
      { method: "POST" },
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      async (response) => {
        if (
          response.headers.get("Content-Type")?.split(";")[0] !==
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        )
          throw new ApiError(502, "INVALID_RESPONSE");
        const filename = /filename="([^"]+)"/.exec(
          response.headers.get("Content-Disposition") ?? "",
        )?.[1];
        const reconciled = response.headers.get("X-Forecast-Reconciled");
        const generatedAt = response.headers.get("X-Forecast-Generated-At");
        if (
          !filename ||
          !/^forecast-[a-z0-9][a-z0-9_-]{0,79}-\d{4}-\d{2}-\d{8}-\d{4}\.xlsx$/.test(filename) ||
          !["true", "false"].includes(reconciled ?? "") ||
          !generatedAt ||
          !Number.isFinite(Date.parse(generatedAt))
        )
          throw new ApiError(502, "INVALID_RESPONSE");
        let warnings: unknown;
        try {
          warnings = JSON.parse(
            decodeURIComponent(
              (response.headers.get("X-Forecast-Warnings") ?? "%5B%5D").replace(/\+/g, "%20"),
            ),
          );
        } catch {
          throw new ApiError(502, "INVALID_RESPONSE");
        }
        if (
          !Array.isArray(warnings) ||
          !warnings.every((w: unknown) => typeof w === "string" && w.length < 2000)
        )
          throw new ApiError(502, "INVALID_RESPONSE");
        const blob = await response.blob();
        if (blob.size > 25 * 1024 * 1024) throw new ApiError(502, "INVALID_RESPONSE");
        return { blob, filename, reconciled: reconciled === "true", warnings, generatedAt };
      },
    );
  }

  /** For commands that succeed with 204 No Content; any other success response is rejected. */
  noContent(path: string, signal?: AbortSignal, options: JsonOptions = {}): Promise<void> {
    return this.execute(path, signal, options, "application/json", async (response) => {
      if (response.status !== 204) throw new ApiError(502, "INVALID_RESPONSE");
      await response.body?.cancel();
    });
  }

  private async execute<T>(
    path: string,
    signal: AbortSignal | undefined,
    options: JsonOptions,
    accept: string,
    consume: (response: Response) => Promise<T>,
  ): Promise<T> {
    if (!path.startsWith("/api/v1/") || path.split("?")[0]?.includes("//"))
      throw new ApiError(400, "INVALID_REQUEST");
    const controller = new AbortController();
    const cancel = () => controller.abort();
    signal?.addEventListener("abort", cancel, { once: true });
    if (signal?.aborted) cancel();
    let timedOut = false;
    const timer = setTimeout(() => {
      timedOut = true;
      controller.abort();
    }, options.timeoutMs ?? 90000);
    try {
      controller.signal.throwIfAborted();
      const token = await abortable(this.auth.getAccessToken(), controller.signal);
      controller.signal.throwIfAborted();
      if (!token) throw new ApiError(401, "SESSION_ENDED");
      const headers: Record<string, string> = { Authorization: `Bearer ${token}`, Accept: accept };
      const body = options.body;
      const multipart = body instanceof FormData;
      if (body !== undefined && !multipart) headers["Content-Type"] = "application/json";
      // Native Window.fetch rejects an arbitrary object as its receiver.
      const fetcher = this.fetcher;
      const response = await fetcher(`${this.baseUrl}${path}`, {
        method: options.method ?? "GET",
        headers,
        credentials: "omit",
        cache: "no-store",
        signal: controller.signal,
        ...(body !== undefined ? { body: multipart ? body : JSON.stringify(body) } : {}),
      });
      controller.signal.throwIfAborted();
      if (!response.ok) throw await problem(response);
      const result = await consume(response);
      controller.signal.throwIfAborted();
      return result;
    } catch (error) {
      if (signal?.aborted) throw new DOMException("Request cancelled", "AbortError");
      if (timedOut) throw new ApiError(0, "REQUEST_TIMEOUT");
      throw error instanceof ApiError ? error : new ApiError(0, "NETWORK_ERROR");
    } finally {
      clearTimeout(timer);
      signal?.removeEventListener("abort", cancel);
    }
  }
}

function abortable<T>(promise: Promise<T>, signal: AbortSignal): Promise<T> {
  return new Promise((resolve, reject) => {
    const cancel = () => {
      reject(new DOMException("Request cancelled", "AbortError"));
      signal.removeEventListener("abort", cancel);
    };
    signal.addEventListener("abort", cancel, { once: true });
    if (signal.aborted) cancel();
    promise.then(
      (value) => {
        signal.removeEventListener("abort", cancel);
        resolve(value);
      },
      (error) => {
        signal.removeEventListener("abort", cancel);
        reject(error);
      },
    );
  });
}

async function problem(response: Response): Promise<ApiError> {
  let body: unknown;
  try {
    body = await response.json();
  } catch {
    body = null;
  }
  const values = isRecord(body) ? body : {};
  const knownCode =
    typeof values.code === "string" && Object.hasOwn(messages, values.code)
      ? (values.code as Code)
      : undefined;
  const code: Code =
    response.status === 401
      ? "SESSION_ENDED"
      : response.status === 403
        ? "ACCESS_DENIED"
        : (knownCode ??
          (response.status === 400
            ? "INVALID_REQUEST"
            : response.status === 404
              ? "RECORD_UNAVAILABLE"
              : response.status === 409
                ? "RECORD_CHANGED"
                : response.status === 413
                  ? "ATTACHMENT_TOO_LARGE"
                  : response.status === 429
                    ? "REQUEST_RATE_LIMITED"
                    : "REQUEST_FAILED"));
  const upstream =
    typeof values.upstreamStatus === "number" &&
    Number.isInteger(values.upstreamStatus) &&
    values.upstreamStatus >= 0 &&
    values.upstreamStatus <= 599
      ? values.upstreamStatus
      : undefined;
  const detail =
    knownCode === "XERO_INVOICE_VALIDATION_FAILED" && typeof values.detail === "string"
      ? values.detail.replace(/\s+/g, " ").trim().slice(0, 1000)
      : undefined;
  const retry =
    typeof values.retryAfterSeconds === "number"
      ? values.retryAfterSeconds
      : Number(response.headers.get("Retry-After") ?? NaN);
  return new ApiError(
    response.status,
    code,
    upstream,
    Number.isInteger(retry) && retry >= 0 && retry <= 2147483647 ? retry : undefined,
    Array.isArray(values.problems)
      ? values.problems
          .filter(
            (p: unknown): p is TemplateProblem =>
              isRecord(p) &&
              typeof p.sheet === "string" &&
              typeof p.cell === "string" &&
              typeof p.expected === "string",
          )
          .slice(0, 200)
      : [],
    isRecord(values.fieldErrors)
      ? Object.fromEntries(
          Object.entries(values.fieldErrors).filter(
            (entry): entry is [string, string] => typeof entry[1] === "string",
          ),
        )
      : {},
    detail,
  );
}
