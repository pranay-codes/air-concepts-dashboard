package com.airconcepts.dashboard.security;

import java.util.Set;

/** Central request classification. Unrecognised routes are not granted. */
public final class RequestAccessPolicy {
  public record Requirement(String module, boolean write) {}
  private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
  private RequestAccessPolicy() {}
  public static Requirement classify(String method, String path) {
    if (!METHODS.contains(method) || path == null || !path.startsWith("/api/v1/")) return null;
    if (!RequestRoutes.contains(method,path)) return null;
    boolean write = !method.equals("GET");
    if (path.equals("/api/v1/me") || path.equals("/api/v1/permissions/modules")
        || (path.equals("/api/v1/entities") && !write)) return new Requirement("bootstrap", false);
    if (path.equals("/api/v1/permissions") || path.startsWith("/api/v1/users")
        || path.startsWith("/api/v1/xero/") || path.startsWith("/api/v1/vwork-connection")
        || path.equals("/api/v1/vwork/groups")) return new Requirement("settings", write);
    // DEF-087 follow-up: the combined sync accepts either of two write grants, so it is not a single module.
    if (path.matches("/api/v1/entities/[^/]+/sync")) return new Requirement("sync", write);
    // DEF-096: creating a draft quote is a quotes write; seeing the request is checked as a cross-module grant.
    if (path.matches("/api/v1/service-requests/[^/]+/draft-quote")) return new Requirement("quotes", true);
    if (path.startsWith("/api/v1/service-requests")) return new Requirement("requests", write);
    if (path.startsWith("/api/v1/scheduling"))
      return new Requirement("scheduling", write && !path.equals("/api/v1/scheduling/contacts/resolve"));
    if (path.equals("/api/v1/work-items/overview")) return new Requirement("overview", write);
    if (path.equals("/api/v1/work-items/my-work")) return new Requirement("mywork", write);
    if (path.equals("/api/v1/work-items")) return new Requirement("quotes", write);
    if (path.startsWith("/api/v1/forecast/")) return new Requirement("forecast", write);
    if (path.equals("/api/v1/staff")) return new Requirement("bootstrap", false);
    if (path.matches("/api/v1/entities/[^/]+/forecast(?:/.*)?"))
      return new Requirement("forecast", write && !path.endsWith("/grid-export"));
    if (path.matches("/api/v1/entities/[^/]+/invoices(?:/.*)?")) return new Requirement("invoices", write);
    if (path.matches("/api/v1/entities/[^/]+/vwork-jobs(?:/.*)?")) return new Requirement("vwork_jobs", write);
    if (path.matches("/api/v1/entities/[^/]+/work-items/[^/]+(?:/.*)?")) return new Requirement("quotes", write);
    if (path.matches("/api/v1/entities/[^/]+(?:/.*)?") || path.equals("/api/v1/entities"))
      return new Requirement("settings", write);
    return null;
  }
  /** Sync Workflows is open to write access to Service Requests or Financial Forecasting. */
  public static boolean maySync(ModulePermissionService permissions, CurrentUser user) {
    return permissions.effective(user, "requests").allowsWrite() || permissions.effective(user, "forecast").allowsWrite();
  }
  /** Additional grants for operations that cross module boundaries. */
  public static Requirement crossModule(String method, String path) {
    if (method == null || path == null || !RequestRoutes.contains(method, path)) return null;
    if (method.equals("POST") && path.matches("/api/v1/service-requests/[^/]+/draft-quote"))
      return new Requirement("requests", false);
    if (method.equals("POST") && (path.matches("/api/v1/entities/[^/]+/vwork-jobs/mark-invoiced")
        || path.matches("/api/v1/entities/[^/]+/vwork-jobs/[^/]+/(no-invoice-needed|reopen-invoicing)")))
      return new Requirement("invoices", true);
    if (method.equals("POST") && (path.matches("/api/v1/entities/[^/]+/vwork-jobs/[^/]+/refresh")
        || path.matches("/api/v1/entities/[^/]+/vwork-jobs/[^/]+/notes/[^/]+/retry")))
      return new Requirement("invoices", false);
    if (path.matches("/api/v1/entities/[^/]+/vwork-jobs/[^/]+/quote-link") && method.equals("POST"))
      return new Requirement("quotes", false);
    if (path.matches("/api/v1/entities/[^/]+/vwork-jobs/[^/]+/(invoice|job-sheet|job-sheet/retry)") && method.equals("POST"))
      return new Requirement("invoices", true);
    if (path.matches("/api/v1/entities/[^/]+/vwork-jobs/[^/]+/(invoice-review|invoice-link|invoice-unlink|xero-contacts)")
        && (method.equals("POST") || method.equals("GET"))) return new Requirement("invoices", false);
    if (path.matches("/api/v1/entities/[^/]+/work-items/[^/]+/vwork-job") && method.equals("POST"))
      return new Requirement("vwork_jobs", true);
    if (path.matches("/api/v1/scheduling/[^/]+/quote") && method.equals("POST"))
      return new Requirement("quotes", false);
    return null;
  }
}
