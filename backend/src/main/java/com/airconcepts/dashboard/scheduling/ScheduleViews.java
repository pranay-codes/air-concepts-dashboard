package com.airconcepts.dashboard.scheduling;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

/** Local calendar contracts. No financial values or provider credentials. */
public final class ScheduleViews {
  private ScheduleViews() {}
  public record ScheduleDraft(@NotNull UUID entityId, @NotNull String kind, UUID jobId,
      @Size(max=500) String customerName, @Size(max=2000) String contactDetails,
      @Size(max=2000) String siteAddress, @Size(max=4000) String description, @Size(max=4000) String notes,
      @NotNull Instant startsAt, @NotNull Instant endsAt,
      @NotEmpty @Size(max=100) List<@NotNull UUID> employeeIds, UUID responsibleId,
      @Min(-1) int version, @Size(max=64) String acknowledgement, UUID xeroContactId,
      // Omitted when absent, so the create fingerprint of an entry without a request is unchanged (SR-FR-10).
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID serviceRequestId,
      // FR-01: BREAKDOWN, MAINTENANCE or SUPPLY_INSTALLATION on a work period. Omitted when absent for the same reason.
      @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max=40) String jobType,
      // FR-01: the first day of the booking this day belongs to.
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID bookingId) {
    public ScheduleDraft(UUID entityId,String kind,UUID jobId,String customerName,String contactDetails,String siteAddress,String description,String notes,Instant startsAt,Instant endsAt,List<UUID> employeeIds,UUID responsibleId,int version,String acknowledgement,UUID xeroContactId,UUID serviceRequestId){this(entityId,kind,jobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,employeeIds,responsibleId,version,acknowledgement,xeroContactId,serviceRequestId,null,null);}
    public ScheduleDraft(UUID entityId,String kind,UUID jobId,String customerName,String contactDetails,String siteAddress,String description,String notes,Instant startsAt,Instant endsAt,List<UUID> employeeIds,UUID responsibleId,int version,String acknowledgement){this(entityId,kind,jobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,employeeIds,responsibleId,version,acknowledgement,null,null);}
    public ScheduleDraft(UUID entityId,String kind,UUID jobId,String customerName,String contactDetails,String siteAddress,String description,String notes,Instant startsAt,Instant endsAt,List<UUID> employeeIds,UUID responsibleId,int version,String acknowledgement,UUID xeroContactId){this(entityId,kind,jobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,employeeIds,responsibleId,version,acknowledgement,xeroContactId,null);}
  }
  public record ScheduleEntry(UUID id, UUID entityId, String entityName, String kind, UUID jobId,
      String externalJobId, String customerName, String contactDetails, String siteAddress, String description,
      String notes, Instant startsAt, Instant endsAt, List<UUID> employeeIds, UUID responsibleId,
      String status, UUID quoteItemId, String syncStatus, String syncError, Instant lastSyncedAt, String externalRef, int version, String quoteNumber, UUID xeroQuoteId, String jobStatus, UUID xeroContactId,String xeroContactName,
      UUID serviceRequestId, String serviceRequestReference, String outcome, String findings, boolean chargeable,
      String vworkTemplateRef, String jobReference,
      // FR-01: jobType is null on quoting appointments and on work periods recorded before job types. bookingStatus is the
      // progress of the booking's one vWork job.
      String jobType, UUID bookingId, String bookingStatus) {
    public ScheduleEntry(UUID id, UUID entityId, String entityName, String kind, UUID jobId,
        String externalJobId, String customerName, String contactDetails, String siteAddress, String description,
        String notes, Instant startsAt, Instant endsAt, List<UUID> employeeIds, UUID responsibleId,
        String status, UUID quoteItemId, String syncStatus, String syncError, Instant lastSyncedAt, String externalRef, int version, String quoteNumber, UUID xeroQuoteId, String jobStatus, UUID xeroContactId,String xeroContactName,
        UUID serviceRequestId, String serviceRequestReference, String outcome, String findings, boolean chargeable,
        String vworkTemplateRef, String jobReference) {
      this(id,entityId,entityName,kind,jobId,externalJobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,
          employeeIds,responsibleId,status,quoteItemId,syncStatus,syncError,lastSyncedAt,externalRef,version,quoteNumber,xeroQuoteId,
          jobStatus,xeroContactId,xeroContactName,serviceRequestId,serviceRequestReference,outcome,findings,chargeable,vworkTemplateRef,
          jobReference,null,null,null);
    }
    public ScheduleEntry(UUID id, UUID entityId, String entityName, String kind, UUID jobId,
        String externalJobId, String customerName, String contactDetails, String siteAddress, String description,
        String notes, Instant startsAt, Instant endsAt, List<UUID> employeeIds, UUID responsibleId,
        String status, UUID quoteItemId, String syncStatus, String syncError, Instant lastSyncedAt, String externalRef, int version, String quoteNumber, UUID xeroQuoteId, String jobStatus, UUID xeroContactId,String xeroContactName,
        UUID serviceRequestId, String serviceRequestReference, String outcome, String findings, boolean chargeable) {
      this(id,entityId,entityName,kind,jobId,externalJobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,
          employeeIds,responsibleId,status,quoteItemId,syncStatus,syncError,lastSyncedAt,externalRef,version,quoteNumber,xeroQuoteId,
          jobStatus,xeroContactId,xeroContactName,serviceRequestId,serviceRequestReference,outcome,findings,chargeable,null,null);
    }
    public ScheduleEntry(UUID id, UUID entityId, String entityName, String kind, UUID jobId, String externalJobId, String customerName,
        String contactDetails, String siteAddress, String description, String notes, Instant startsAt, Instant endsAt,
        List<UUID> employeeIds, UUID responsibleId, String status, UUID quoteItemId, String syncStatus, String syncError,
        Instant lastSyncedAt, String externalRef, int version, String quoteNumber, UUID xeroQuoteId, String jobStatus,
        UUID xeroContactId, String xeroContactName) {
      this(id,entityId,entityName,kind,jobId,externalJobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,
          employeeIds,responsibleId,status,quoteItemId,syncStatus,syncError,lastSyncedAt,externalRef,version,quoteNumber,xeroQuoteId,
          jobStatus,xeroContactId,xeroContactName,null,null,null,"",false);
    }
    /** DEF-004: a Standard User sees the quote number but not the Xero quote ID that would open it in Xero. */
    public ScheduleEntry forRole(com.airconcepts.dashboard.security.Role role) {
      if (role != com.airconcepts.dashboard.security.Role.STANDARD_USER || xeroQuoteId == null) return this;
      return new ScheduleEntry(id,entityId,entityName,kind,jobId,externalJobId,customerName,contactDetails,siteAddress,description,notes,
          startsAt,endsAt,employeeIds,responsibleId,status,quoteItemId,syncStatus,syncError,lastSyncedAt,externalRef,version,quoteNumber,
          null,jobStatus,xeroContactId,xeroContactName,serviceRequestId,serviceRequestReference,outcome,findings,chargeable,vworkTemplateRef,jobReference,
          jobType,bookingId,bookingStatus);
    }
    /** Remove linked module identifiers when their underlying records are not accessible. */
    public ScheduleEntry forModules(boolean quotes, boolean requests, boolean jobs) {
      return new ScheduleEntry(id,entityId,entityName,kind,jobs ? jobId : null,
          jobs ? externalJobId : null,customerName,contactDetails,siteAddress,description,notes,
          startsAt,endsAt,employeeIds,responsibleId,status,quotes ? quoteItemId : null,syncStatus,syncError,
          lastSyncedAt,jobs ? externalRef : null,version,quotes ? quoteNumber : null,quotes ? xeroQuoteId : null,
          jobs ? jobStatus : null,quotes ? xeroContactId : null,quotes ? xeroContactName : null,requests ? serviceRequestId : null,
          requests ? serviceRequestReference : null,requests ? outcome : null,requests ? findings : null,
          requests && chargeable,jobs ? vworkTemplateRef : null,jobs ? jobReference : null,jobType,bookingId,bookingStatus);
    }
  }
  public record ScheduleConflict(UUID entryId, UUID employeeId, String employeeName, String activity,
      Instant startsAt, Instant endsAt, int version) {}
  public record ScheduleSave(boolean saved, ScheduleEntry entry, List<ScheduleConflict> conflicts, String acknowledgement) {}
  public record ScheduleEmployee(UUID id, String name, boolean active) {}
  /** serviceManagerEntityIds: entities where the caller is the designated Service Manager (SR-FR-26). */
  public record ScheduleCalendar(List<ScheduleEntry> entries, List<ScheduleEmployee> employees, boolean truncated,
      List<UUID> serviceManagerEntityIds) {
    public ScheduleCalendar(List<ScheduleEntry> entries, List<ScheduleEmployee> employees, boolean truncated) {
      this(entries,employees,truncated,List.of());
    }
  }
  public record ScheduleChoice(UUID id, UUID entityId, String label, String customerName, String description, String schedulingStatus,
      String siteAddress, String contactDetails) {
    public ScheduleChoice(UUID id, UUID entityId, String label, String customerName, String description, String schedulingStatus) {
      this(id,entityId,label,customerName,description,schedulingStatus,null,null);
    }
  }
  public record ScheduleChoices(List<ScheduleChoice> items, int page, boolean more) {}
  public record PreparationTask(UUID entryId, UUID entityId, String entityName, String customerName, String description,
      Instant startsAt, String draftQuoteStatus, String draftQuoteError, String requestReference, String draftQuoteNumber,
      UUID serviceRequestId) {}
  /** outcome, findings and chargeable apply to completing a visit; the outcome is required for a visit on a request. */
  /** QP-02: a quote line captured on site. Quantity and price may be unknown until review; the price excludes GST. */
  public record QuoteLineDraft(@NotBlank @Size(max=4000) String description,
      @DecimalMin(value="0",inclusive=false) @Digits(integer=7,fraction=4) java.math.BigDecimal quantity,
      @DecimalMin("0") @Digits(integer=10,fraction=2) java.math.BigDecimal unitAmount) {
    @Override public String toString() { return "QuoteLineDraft[redacted]"; }
  }
  /** QP-03: what one visit recorded for its quote. version is -1 when nothing has been saved yet. */
  public record QuotePreparation(UUID entryId, Instant visitStartsAt, List<QuoteLineDraft> lines, int version,
      Instant updatedAt, boolean quoted, UUID quoteItemId, String quoteNumber) {
    public QuotePreparation(UUID entryId, Instant visitStartsAt, List<QuoteLineDraft> lines, int version, Instant updatedAt) {
      this(entryId,visitStartsAt,lines,version,updatedAt,false,null,null);
    }
    /** QV-05: without Quotes access the visit is still known to be quoted, but the quote is not identified. */
    public QuotePreparation forQuoteAccess(boolean quotes) {
      return quotes ? this : new QuotePreparation(entryId,visitStartsAt,lines,version,updatedAt,quoted,null,null);
    }
  }
  public record QuotePreparationSave(@Min(-1) int version,
      @NotNull @Size(max=50) List<@NotNull @Valid QuoteLineDraft> lines) {}
  public record ScheduleAction(@Min(0) int version, UUID quoteItemId, @Size(max=40) String outcome,
      @Size(max=4000) String findings, Boolean chargeable, @Size(max=32) String vworkTemplateRef,
      @Size(max=50) List<@NotNull @Valid QuoteLineDraft> quoteLines) {
    public ScheduleAction(int version, UUID quoteItemId, String outcome, String findings, Boolean chargeable, String vworkTemplateRef) {
      this(version,quoteItemId,outcome,findings,chargeable,vworkTemplateRef,null);
    }
    public ScheduleAction(int version, UUID quoteItemId) { this(version,quoteItemId,null,null,null,null); }
    public ScheduleAction(int version, UUID quoteItemId, String outcome, String findings, Boolean chargeable) {
      this(version,quoteItemId,outcome,findings,chargeable,null);
    }
  }
  /** DEF-005: a vWork template assigned to the entity, offered as the job type when a visit needs a quote. */
  public record ScheduleVworkTemplate(String id, String name, boolean isDefault) {}
}
