package com.airconcepts.dashboard.security;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Explicit inventory of published operations. New endpoints must be added and classified. */
final class RequestRoutes {
  private record Route(List<String> methods, Pattern path) {}
  private static final String INVENTORY = """
      GET,POST /api/v1/entities
      GET,PATCH /api/v1/entities/{entityId}
      POST /api/v1/entities/{entityId}/archive
      PUT /api/v1/entities/{entityId}/calendar-colour
      GET /api/v1/entities/{entityId}/forecast
      GET /api/v1/entities/{entityId}/forecast/audit
      PUT /api/v1/entities/{entityId}/forecast/company-note
      GET /api/v1/entities/{entityId}/forecast/documents
      GET /api/v1/entities/{entityId}/forecast/documents/{id}
      PUT /api/v1/entities/{entityId}/forecast/documents/{id}/adjustment
      POST /api/v1/entities/{entityId}/forecast/documents/{id}/conflict
      PUT /api/v1/entities/{entityId}/forecast/documents/{id}/splits
      GET /api/v1/entities/{entityId}/forecast/grid
      POST /api/v1/entities/{entityId}/forecast/grid-export
      PUT /api/v1/entities/{entityId}/forecast/grid/amount
      PUT /api/v1/entities/{entityId}/forecast/grid/highlight
      GET,POST /api/v1/entities/{entityId}/forecast/manual-items
      POST /api/v1/entities/{entityId}/forecast/manual-items/grid
      PATCH /api/v1/entities/{entityId}/forecast/manual-items/{id}
      POST /api/v1/entities/{entityId}/forecast/manual-items/{id}/deactivate
      POST /api/v1/entities/{entityId}/forecast/months/{month}/generate
      GET /api/v1/entities/{entityId}/forecast/months/{month}/items
      GET,PUT /api/v1/entities/{entityId}/forecast/periods/{month}/opening-balance
      GET,POST /api/v1/entities/{entityId}/forecast/staffing
      PATCH /api/v1/entities/{entityId}/forecast/staffing/{id}
      POST /api/v1/entities/{entityId}/forecast/staffing/{id}/deactivate
      GET,POST /api/v1/entities/{entityId}/forecast/sync
      PUT /api/v1/entities/{entityId}/forecast/transactions/{source}/{sourceId}/note
      GET,PUT /api/v1/entities/{entityId}/green-line/settings
      GET,POST /api/v1/entities/{entityId}/green-line/sync
      GET /api/v1/entities/{entityId}/invoices
      GET /api/v1/entities/{entityId}/invoices/{invoiceId}
      PUT /api/v1/entities/{entityId}/invoices/{invoiceId}/assignment
      GET /api/v1/entities/{entityId}/invoices/{invoiceId}/attachments
      GET /api/v1/entities/{entityId}/invoices/{invoiceId}/attachments/{attachmentId}/file
      GET,POST /api/v1/entities/{entityId}/sync
      GET,PUT /api/v1/entities/{entityId}/vwork-groups
      GET /api/v1/entities/{entityId}/vwork-jobs
      POST /api/v1/entities/{entityId}/vwork-jobs/mark-invoiced
      GET /api/v1/entities/{entityId}/vwork-jobs/{jobId}
      PATCH /api/v1/entities/{entityId}/vwork-jobs/{jobId}/assignment
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/invoice
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/invoice-link
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/invoice-review
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/invoice-unlink
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/job-sheet
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/job-sheet/retry
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/no-invoice-needed
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/notes/{noteId}/retry
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/quote-link
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/refresh
      POST /api/v1/entities/{entityId}/vwork-jobs/{jobId}/reopen-invoicing
      GET /api/v1/entities/{entityId}/vwork-jobs/{jobId}/xero-contacts
      GET /api/v1/entities/{entityId}/vwork-catalogue
      GET,PUT /api/v1/entities/{entityId}/vwork-workers
      GET /api/v1/entities/{entityId}/vwork-workers/available
      GET,PUT /api/v1/entities/{entityId}/vwork-job-type-templates
      GET,PUT /api/v1/entities/{entityId}/vwork-templates
      GET,PATCH /api/v1/entities/{entityId}/work-items/{itemId}
      POST /api/v1/entities/{entityId}/work-items/{itemId}/archive
      POST /api/v1/entities/{entityId}/work-items/{itemId}/close-lost
      GET /api/v1/entities/{entityId}/work-items/{itemId}/job-draft
      POST /api/v1/entities/{entityId}/work-items/{itemId}/mark-accepted
      POST /api/v1/entities/{entityId}/work-items/{itemId}/operations/{operationId}/lookup
      POST /api/v1/entities/{entityId}/work-items/{itemId}/operations/{operationId}/retry
      GET,PUT /api/v1/entities/{entityId}/work-items/{itemId}/quote-document
      POST /api/v1/entities/{entityId}/work-items/{itemId}/restore
      POST /api/v1/entities/{entityId}/work-items/{itemId}/vwork-job
      GET /api/v1/entities/{entityId}/work-items/{itemId}/vwork-templates
      GET /api/v1/entities/{entityId}/xero
      POST /api/v1/entities/{entityId}/xero/authorization
      GET /api/v1/forecast/combined
      GET /api/v1/me
      GET,PUT /api/v1/permissions
      GET /api/v1/permissions/modules
      GET /api/v1/scheduling
      GET /api/v1/scheduling/assigned
      GET /api/v1/scheduling/choices
      GET /api/v1/scheduling/contacts
      POST /api/v1/scheduling/contacts/resolve
      GET /api/v1/scheduling/preparation-tasks
      GET /api/v1/scheduling/vwork-templates
      GET,PUT /api/v1/scheduling/{id}
      POST /api/v1/scheduling/{id}/cancel
      POST /api/v1/scheduling/{id}/complete
      POST /api/v1/scheduling/{id}/quote
      GET,PUT /api/v1/scheduling/{id}/quote-preparation
      POST /api/v1/scheduling/{id}/vwork-job
      GET /api/v1/service-requests
      GET /api/v1/service-requests/addresses
      GET /api/v1/service-requests/choices
      GET /api/v1/service-requests/duplicates
      GET /api/v1/service-requests/needs-me
      GET /api/v1/service-requests/record-link
      GET,PUT /api/v1/service-requests/settings
      GET /api/v1/service-requests/workload
      DELETE,GET,PUT /api/v1/service-requests/{id}
      POST /api/v1/service-requests/{id}/assignee
      POST /api/v1/service-requests/{id}/close
      POST /api/v1/service-requests/{id}/draft-quote
      PUT /api/v1/service-requests/{id}/quote-preparations/{entryId}
      GET /api/v1/service-requests/{id}/deletion
      POST /api/v1/service-requests/{id}/links
      POST /api/v1/service-requests/{id}/reopen
      GET /api/v1/service-requests/{id}/timeline
      POST /api/v1/service-requests/{id}/unlink
      POST /api/v1/service-requests/{id}/xero-contact
      POST /api/v1/service-requests/{id}/xero-contact/resolve
      GET /api/v1/staff
      GET,POST /api/v1/users
      GET,PATCH /api/v1/users/{userId}
      DELETE,GET,PUT /api/v1/vwork-connection
      GET /api/v1/vwork/groups
      GET /api/v1/work-items
      GET /api/v1/work-items/my-work
      GET /api/v1/work-items/overview
      GET /api/v1/xero/attempts/{attemptId}
      PUT /api/v1/xero/attempts/{attemptId}/connection
      GET /api/v1/xero/callback
      """;
  private static final List<Route> ROUTES = INVENTORY.lines().map(String::strip).filter(line -> !line.isEmpty())
      .map(line -> {
        var pieces=line.split(" ",2);
        var regex=pieces[1].replaceAll("\\{[^}]+}","[^/]+");
        return new Route(Arrays.asList(pieces[0].split(",")),Pattern.compile("^"+regex+"$"));
      }).toList();
  private RequestRoutes() {}
  static boolean contains(String method,String path) {
    return ROUTES.stream().anyMatch(route -> route.methods().contains(method) && route.path().matcher(path).matches());
  }
}
