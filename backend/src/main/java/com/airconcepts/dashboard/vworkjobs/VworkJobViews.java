package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.workitems.WorkItemReadService.StaffRef;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Response shapes for the vWork Jobs page and My Work. Provider tokens and payloads never appear here. */
public final class VworkJobViews {
  private VworkJobViews() {}

  /** The one quote a job may have. It comes from the work item linked to the job, so the Xero status is shown unchanged. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  @Schema(name = "VworkJobQuote", requiredProperties = {"workItemId", "xeroQuoteId", "quoteNumber", "xeroQuoteStatus", "workflowStage"})
  public record Quote(UUID workItemId, UUID xeroQuoteId, String quoteNumber, String xeroQuoteStatus, String workflowStage, String url) {}

  /** The one invoice a job may have: a cache of the last Xero read. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  @Schema(name = "VworkJobInvoice", requiredProperties = {"xeroInvoiceId"})
  public record Invoice(UUID xeroInvoiceId, String number, String status, Boolean sentToContact, String total, String amountDue,
      LocalDate invoiceDate, LocalDate dueDate, String reference, String origin, String url, Instant checkedAt) {}

  /** The latest invoiced or draft note written back to vWork. Its status is tracked apart from the invoicing status. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  @Schema(name = "VworkJobNote", requiredProperties = {"id", "kind", "status", "attempts", "body"})
  public record Note(UUID id, String kind, String status, int attempts, String body, String error, Instant postedAt, Instant nextAttemptAt) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  @Schema(name = "VworkJob", requiredProperties = {"id", "entityId", "entityName", "vworkStatus", "invoicingStatus", "historic",
      "deleted", "syncedAt", "version"})
  public record Job(String id, UUID entityId, String entityName, String reference, String customerName, String description,
      String vworkStatus, String workerName, Instant scheduledStart, Instant completedAt, boolean deleted, Quote quote,
      Invoice invoice, String invoicingStatus, String nextAction, String reviewReason, String noInvoiceReason, StaffRef owner,
      boolean historic, Note note, Instant syncedAt, int version, String vworkUrl) {
    public Job withoutQuote() { return forModules(false, true); }
    public Job forModules(boolean quotes, boolean invoices) {
      return new Job(id, entityId, entityName, reference, customerName, description, vworkStatus, workerName,
          scheduledStart, completedAt, deleted, quotes ? quote : null, invoices ? invoice : null,
          invoices ? invoicingStatus : "RESTRICTED", invoices ? nextAction : null, invoices ? reviewReason : null,
          invoices ? noInvoiceReason : null, invoices ? owner : null, historic, invoices ? note : null,
          syncedAt, version, vworkUrl);
    }
  }

  @Schema(name = "VworkJobPage", requiredProperties = {"items", "page", "pageSize", "pageCount", "itemCount", "generatedAt"})
  public record Page(List<Job> items, int page, int pageSize, int pageCount, int itemCount, Instant generatedAt) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  @Schema(name = "VworkJobEvent", requiredProperties = {"id", "at", "source", "eventType"})
  public record Event(long id, Instant at, StaffRef actor, String source, String eventType, String result) {}

  @Schema(name = "VworkJobDetail", requiredProperties = {"job", "events", "notes"})
  public record Detail(Job job, List<Event> events, List<Note> notes, JobSheetRepository.View jobSheet) {}

  /** One job's outcome in a mark-as-invoiced request. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  @Schema(name = "MarkInvoicedResult", requiredProperties = {"jobId", "outcome"})
  public record MarkResult(String jobId, String reference, String outcome, String reason) {}

  @Schema(name = "MarkInvoicedSummary", requiredProperties = {"selected", "updated", "alreadyInvoiced", "needsReview", "failed", "results"})
  public record MarkSummary(int selected, int updated, int alreadyInvoiced, int needsReview, int failed, List<MarkResult> results) {}
}
