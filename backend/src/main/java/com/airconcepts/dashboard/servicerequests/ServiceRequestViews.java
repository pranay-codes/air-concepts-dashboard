package com.airconcepts.dashboard.servicerequests;

import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Service request API contracts (SR-FR-01..30). No tenant IDs, tokens or provider payloads. */
public final class ServiceRequestViews {
  private ServiceRequestViews() {}

  public enum ServiceRequestStatus { NEW, ASSESSMENT_SCHEDULED, AWAITING_QUOTE, QUOTE_OUT, QUOTE_DECISION, JOB_TO_CREATE,
    JOB_TO_SCHEDULE, JOB_SCHEDULED, READY_TO_INVOICE, INVOICE_DRAFT, INVOICED, CLOSURE_TO_CONFIRM, CLOSED, PAID }
  public enum ServiceRequestAction { ARRANGE_ASSESSMENT, BOOK_VISIT, COMPLETE_VISIT, PREPARE_QUOTE, FOLLOW_UP_QUOTE,
    DECIDE_QUOTE, CREATE_JOB, SCHEDULE_JOB, COMPLETE_JOB, CREATE_INVOICE, REVIEW_INVOICE, SEND_INVOICE, AWAIT_PAYMENT,
    CONFIRM_CLOSE, NONE, CLOSE_REQUEST }
  /** OVERDUE is derived from today's date when read; the others are stored. */
  public enum ServiceRequestFlag { UNASSIGNED, QUOTE_DECISION_NEEDED, CHARGEABLE_VISIT, INVOICE_NEEDS_REVIEW,
    VWORK_JOB_CANCELLED, OVERDUE }
  public enum ServiceRequestCloseReason { PAID, RESOLVED, NO_QUOTE_NEEDED, CUSTOMER_DECLINED, LOST, DUPLICATE, OTHER }
  public enum ServiceRequestSource { PHONE, EMAIL, WALK_IN, OTHER }
  public enum ServiceRequestRecordType { APPOINTMENT, QUOTE, JOB }
  public enum ServiceRequestFilter { OPEN, NEEDS_ME, UNASSIGNED, OVERDUE, CLOSED, ALL, UNSCHEDULED }
  /** WAITING is the time in the current status, so descending puts the longest wait first. */
  public enum ServiceRequestSort { WAITING, CUSTOMER, REFERENCE }
  public enum ServiceRequestSortDirection { ASC, DESC }
  public enum ServiceRequestTaskKind { REQUEST, QUOTE_FOLLOW_UP, JOB, INVOICE }
  public enum ServiceRequestContactOutcome { CREATED, LINKED_EXISTING, MATCHES_FOUND, UNAVAILABLE }

  public record ServiceRequestPerson(UUID id, String name, boolean active) {}

  public record ServiceRequestSummary(UUID id, UUID entityId, String entityName, String reference, String customerName,
      String siteAddress, String issueDescription, ServiceRequestStatus status, ServiceRequestAction nextAction,
      ServiceRequestPerson owner, ServiceRequestPerson actionOwner, List<ServiceRequestFlag> flags, int otherQuotes,
      int otherJobs, Instant statusEnteredAt, int daysInStatus, Instant createdAt, int version) {}

  public record ServiceRequestCounts(int open, int needsMe, int unassigned, int overdue) {}

  public record ServiceRequestPage(List<ServiceRequestSummary> items, int page, boolean more, ServiceRequestCounts counts) {}

  /** All four are empty on requests recorded before they were held separately. */
  public record ServiceRequestContactFields(@Size(max = 255) String name, @Size(max = 255) String email,
      @Size(max = 50) String phone, @Size(max = 50) String mobile) {
    public static final ServiceRequestContactFields EMPTY = new ServiceRequestContactFields("", "", "", "");

    public ServiceRequestContactFields {
      name = name == null ? "" : name.strip();
      email = email == null ? "" : email.strip();
      phone = phone == null ? "" : phone.strip();
      mobile = mobile == null ? "" : mobile.strip();
    }

    boolean empty() { return equals(EMPTY); }

    /** The readable summary used wherever contact details are shown or copied as one block of text. */
    String summary() {
      var lines = new java.util.ArrayList<String>();
      if (!name.isEmpty()) lines.add(name);
      if (!email.isEmpty()) lines.add(email);
      if (!phone.isEmpty()) lines.add("Phone: " + phone);
      if (!mobile.isEmpty()) lines.add("Mobile: " + mobile);
      return String.join("\n", lines);
    }

    @Override public String toString() { return "ServiceRequestContactFields[redacted]"; }
  }

  /**
   * version -1 creates. The client supplies the ID, so an uncertain create can be retried safely. When any contact field
   * is filled, contactDetails is built from them; otherwise it keeps the text of an older request.
   */
  public record ServiceRequestDraft(@NotNull UUID entityId, @Size(max = 500) String customerName,
      @Size(max = 2000) String contactDetails, @Size(max = 2000) String siteAddress,
      @Size(max = 4000) String issueDescription, @Size(max = 4000) String notes, ServiceRequestSource source,
      @Size(max = 500) String equipmentNote, LocalDate preferredDate, UUID ownerId, UUID xeroContactId,
      @Min(-1) int version, @Valid ServiceRequestContactFields contactFields) {
    public ServiceRequestDraft {
      contactFields = contactFields == null ? ServiceRequestContactFields.EMPTY : contactFields;
    }

    public ServiceRequestDraft(UUID entityId, String customerName, String contactDetails, String siteAddress,
        String issueDescription, String notes, ServiceRequestSource source, String equipmentNote, LocalDate preferredDate,
        UUID ownerId, UUID xeroContactId, int version) {
      this(entityId, customerName, contactDetails, siteAddress, issueDescription, notes, source, equipmentNote, preferredDate,
          ownerId, xeroContactId, version, null);
    }
  }

  public record ServiceRequestAppointment(UUID id, String kind, String status, Instant startsAt, Instant endsAt,
      ServiceRequestPerson responsible, List<String> employeeNames, String outcome, String findings, boolean chargeable,
      UUID quoteItemId, UUID jobId, String syncStatus, String syncError, String jobType, UUID bookingId, String bookingStatus,
      ServiceRequestVisitInvoice invoice) {
    public ServiceRequestAppointment withInvoice(ServiceRequestVisitInvoice value) {
      return new ServiceRequestAppointment(id, kind, status, startsAt, endsAt, responsible, employeeNames, outcome, findings,
          chargeable, quoteItemId, jobId, syncStatus, syncError, jobType, bookingId, bookingStatus, value);
    }
  }

  /** BUG-02: the draft invoice of a chargeable visit resolved on site. state is QUEUED, PENDING, CREATED, UNKNOWN or FAILED. */
  public record ServiceRequestVisitInvoice(String state, String errorCode, UUID invoiceId, String invoiceNumber,
      String invoiceStatus, String invoiceUrl) {}

  /** total and currency are omitted for Standard Users. */
  public record ServiceRequestQuote(UUID id, String quoteNumber, String xeroStatus, String stage, LocalDate expiryDate,
      boolean expired, LocalDate followUpDate, ServiceRequestPerson owner, String total, String currency, String xeroUrl,
      boolean removed, boolean archived, String vworkJobIssue,
      String description) {}

  public record ServiceRequestJob(UUID id, String vworkJobId, String reference, String vworkStatus, String invoicingStatus,
      boolean scheduled, String workerName, String invoiceNumber, String invoiceStatus, String invoiceUrl, UUID invoiceId) {

    public ServiceRequestJob(UUID id, String vworkJobId, String reference, String vworkStatus, String invoicingStatus,
        boolean scheduled, String workerName, String invoiceNumber, String invoiceStatus, String invoiceUrl) {
      this(id, vworkJobId, reference, vworkStatus, invoicingStatus, scheduled, workerName, invoiceNumber, invoiceStatus,
          invoiceUrl, null);
    }

    /** The invoice ID is the entity's own current Xero invoice for the job, so the dashboard page can open it (INV-NAV-01). */
    ServiceRequestJob withInvoice(String url, UUID invoice) {
      return new ServiceRequestJob(id, vworkJobId, reference, vworkStatus, invoicingStatus, scheduled, workerName,
          invoiceNumber, invoiceStatus, url, invoice);
    }
  }

  public record ServiceRequestContact(UUID id, String name, String xeroUrl) {}

  public record ServiceRequestHistoryItem(UUID id, String reference, String issueDescription, ServiceRequestStatus status,
      Instant createdAt) {}

  public record ServiceRequestCapabilities(boolean edit, boolean link, boolean unlink, boolean close, boolean reopen,
      boolean createContact, boolean delete) {}

  /** DEF-010: blockers are sentences for the person; empty when the request can be deleted. */
  public enum ServiceRequestDraftQuoteProgress { NONE, IN_PROGRESS, FAILED, UNCONFIRMED }

  /** DEF-096: whether a draft quote can be created here, and what happened to the last attempt. */
  public record ServiceRequestDraftQuote(boolean canCreate, String blockedReason, ServiceRequestDraftQuoteProgress progress,
      String errorCode, boolean confirmationRequired, LocalDate defaultExpiryDate, BigDecimal salesTaxRate,
      String suggestedVworkTemplateRef, List<String> jobReadiness) {
    /** DEF-097: suggestedVworkTemplateRef is the template chosen on the request's latest quoting visit; jobReadiness lists
     * SITE_ADDRESS or PHONE when the request lacks what the automatic vWork job needs. */
    public ServiceRequestDraftQuote { jobReadiness = jobReadiness == null ? List.of() : List.copyOf(jobReadiness); }
  }

  /** unitAmount excludes GST. */
  public record ServiceRequestDraftQuoteLine(@NotBlank @Size(max = 4000) String description,
      @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 7, fraction = 4) BigDecimal quantity,
      @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal unitAmount) {}

  public record ServiceRequestDraftQuoteCreate(@NotNull UUID operationId, @Min(0) int version, @NotNull LocalDate expiryDate,
      @NotEmpty @Size(max = 50) List<@NotNull @Valid ServiceRequestDraftQuoteLine> lines, boolean confirmNoQuoteInXero,
      @Size(max = 100) List<@NotNull UUID> preparationEntryIds,
      @Size(max = 32) @Pattern(regexp = "[0-9]{1,32}") String vworkTemplateRef) {
    public ServiceRequestDraftQuoteCreate(UUID operationId, int version, LocalDate expiryDate,
        List<ServiceRequestDraftQuoteLine> lines, boolean confirmNoQuoteInXero) {
      this(operationId, version, expiryDate, lines, confirmNoQuoteInXero, List.of(), null);
    }
    public ServiceRequestDraftQuoteCreate(UUID operationId, int version, LocalDate expiryDate,
        List<ServiceRequestDraftQuoteLine> lines, boolean confirmNoQuoteInXero, List<UUID> preparationEntryIds) {
      this(operationId, version, expiryDate, lines, confirmNoQuoteInXero, preparationEntryIds, null);
    }
  }

  public record ServiceRequestDeletion(String reference, int version, boolean deletable, List<String> blockers) {}

  public record ServiceRequestDetail(ServiceRequestSummary summary, String contactDetails, String notes,
      ServiceRequestSource source, String equipmentNote, LocalDate preferredDate, ServiceRequestContact contact,
      ServiceRequestCloseReason closeReason, String closingNote, Instant closedAt,
      List<ServiceRequestAppointment> appointments, List<ServiceRequestQuote> quotes, List<ServiceRequestJob> jobs,
      List<ServiceRequestHistoryItem> customerHistory, ServiceRequestCapabilities capabilities,
      ServiceRequestContactFields contactFields, ServiceRequestDraftQuote draftQuote,
      List<com.airconcepts.dashboard.scheduling.ScheduleViews.QuotePreparation> quotePreparations) {
    /** draftQuote and quotePreparations are added by the controller, according to the caller's access. */
    public ServiceRequestDetail(ServiceRequestSummary summary, String contactDetails, String notes,
        ServiceRequestSource source, String equipmentNote, LocalDate preferredDate, ServiceRequestContact contact,
        ServiceRequestCloseReason closeReason, String closingNote, Instant closedAt,
        List<ServiceRequestAppointment> appointments, List<ServiceRequestQuote> quotes, List<ServiceRequestJob> jobs,
        List<ServiceRequestHistoryItem> customerHistory, ServiceRequestCapabilities capabilities,
        ServiceRequestContactFields contactFields) {
      this(summary, contactDetails, notes, source, equipmentNote, preferredDate, contact, closeReason, closingNote, closedAt,
          appointments, quotes, jobs, customerHistory, capabilities, contactFields, null, List.of());
    }
  }

  /** recordType is REQUEST, APPOINTMENT, QUOTE or JOB. */
  public record ServiceRequestTimelineEntry(Instant at, String recordType, String eventType, String actorName,
      String recordLabel) {}

  public record ServiceRequestTimeline(List<ServiceRequestTimelineEntry> items, boolean truncated) {}

  public record ServiceRequestDuplicate(UUID id, String reference, String customerName, String siteAddress,
      ServiceRequestStatus status) {}

  public record ServiceRequestChoice(UUID id, String label, String customerName, String detail) {}

  public record ServiceRequestChoices(List<ServiceRequestChoice> items, boolean more) {}

  public record ServiceRequestLinkAction(@Min(0) int version, @NotNull ServiceRequestRecordType type, @NotNull UUID recordId) {}

  public record ServiceRequestClose(@Min(0) int version, @NotNull ServiceRequestCloseReason reason,
      @NotBlank @Size(max = 500) String note, boolean confirmUnfinishedWork) {}

  public record ServiceRequestReopen(@Min(0) int version) {}

  /** Who the request is with. It holds until the request moves to its next step. */
  public record ServiceRequestAssign(@Min(0) int version, @NotNull UUID assigneeId) {}

  /**
   * Which request a quote, job or appointment belongs to, for chips and My Work. externalId is the vWork job ID for a
   * job and otherwise repeats recordId. The request fields are null when the record is not on a request.
   */
  public record ServiceRequestRecordLink(UUID recordId, String externalId, ServiceRequestRecordType type, UUID requestId,
      String reference, String customerName, boolean canLink) {}

  /** items: requests waiting on the user. links: quotes and jobs on open requests, to label other My Work rows. */
  public record ServiceRequestMyWork(List<ServiceRequestSummary> items, List<ServiceRequestRecordLink> links,
      boolean truncated) {}

  public record ServiceRequestSettings(UUID entityId, int overdueWorkingDays, String xeroShortCode,
      boolean canCreate, boolean canManage, List<ServiceRequestPerson> staff,
      UUID serviceManagerId, int quoteExpiryDays) {}

  public record ServiceRequestSettingsUpdate(@NotNull UUID entityId, @Min(1) @Max(60) int overdueWorkingDays,
      @Size(max = 33) String xeroShortCode, @Min(1) @Max(365) Integer quoteExpiryDays) {
    /** A save without quoteExpiryDays leaves it as it is. */
    public ServiceRequestSettingsUpdate(UUID entityId, int overdueWorkingDays, String xeroShortCode) {
      this(entityId, overdueWorkingDays, xeroShortCode, null);
    }
  }

  /** confirmNew creates even though similar names exist. An exact name match is always offered instead. */
  public record ServiceRequestContactCreate(@Min(0) int version, boolean confirmNew) {}
  /** The billing address typed on the new-request form for a customer that has no Xero contact yet; optional. */
  public record ServiceRequestContactResolve(@Size(max = 2000) String billingAddress) {}

  public record ServiceRequestContactMatch(UUID id, String name) {}

  public record ServiceRequestContactResult(ServiceRequestContactOutcome outcome, List<ServiceRequestContactMatch> matches,
      UUID contactId) {}

  public record ServiceRequestStatusCount(ServiceRequestStatus status, int count) {}

  /** externalId is the vWork job ID for a job or invoice task, so it can be opened. */
  public record ServiceRequestTask(ServiceRequestTaskKind kind, UUID id, UUID entityId, String entityName, String label,
      String customerName, String action, int ageDays, boolean overdue, UUID requestId, String requestReference,
      String externalId) {}

  /** A null person is the unassigned group. */
  public record ServiceRequestPersonWorkload(ServiceRequestPerson person, int requests, int quotes, int jobs, int invoices,
      int overdue, List<ServiceRequestTask> tasks) {}

  public record ServiceRequestWorkload(Instant generatedAt, List<ServiceRequestStatusCount> byStatus, int open,
      int unassigned, int overdue, List<ServiceRequestPersonWorkload> people, boolean truncated) {}
}
