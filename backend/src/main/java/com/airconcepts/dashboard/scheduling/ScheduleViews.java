package com.airconcepts.dashboard.scheduling;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.*;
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
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID serviceRequestId) {
    public ScheduleDraft(UUID entityId,String kind,UUID jobId,String customerName,String contactDetails,String siteAddress,String description,String notes,Instant startsAt,Instant endsAt,List<UUID> employeeIds,UUID responsibleId,int version,String acknowledgement){this(entityId,kind,jobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,employeeIds,responsibleId,version,acknowledgement,null,null);}
    public ScheduleDraft(UUID entityId,String kind,UUID jobId,String customerName,String contactDetails,String siteAddress,String description,String notes,Instant startsAt,Instant endsAt,List<UUID> employeeIds,UUID responsibleId,int version,String acknowledgement,UUID xeroContactId){this(entityId,kind,jobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,employeeIds,responsibleId,version,acknowledgement,xeroContactId,null);}
  }
  public record ScheduleEntry(UUID id, UUID entityId, String entityName, String kind, UUID jobId,
      String externalJobId, String customerName, String contactDetails, String siteAddress, String description,
      String notes, Instant startsAt, Instant endsAt, List<UUID> employeeIds, UUID responsibleId,
      String status, UUID quoteItemId, String syncStatus, String syncError, Instant lastSyncedAt, String externalRef, int version, String quoteNumber, UUID xeroQuoteId, String jobStatus, UUID xeroContactId,String xeroContactName,
      UUID serviceRequestId, String serviceRequestReference, String outcome, String findings, boolean chargeable) {
    public ScheduleEntry(UUID id, UUID entityId, String entityName, String kind, UUID jobId, String externalJobId, String customerName,
        String contactDetails, String siteAddress, String description, String notes, Instant startsAt, Instant endsAt,
        List<UUID> employeeIds, UUID responsibleId, String status, UUID quoteItemId, String syncStatus, String syncError,
        Instant lastSyncedAt, String externalRef, int version, String quoteNumber, UUID xeroQuoteId, String jobStatus,
        UUID xeroContactId, String xeroContactName) {
      this(id,entityId,entityName,kind,jobId,externalJobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,
          employeeIds,responsibleId,status,quoteItemId,syncStatus,syncError,lastSyncedAt,externalRef,version,quoteNumber,xeroQuoteId,
          jobStatus,xeroContactId,xeroContactName,null,null,null,"",false);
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
  public record ScheduleChoice(UUID id, UUID entityId, String label, String customerName, String description, String schedulingStatus) {}
  public record ScheduleChoices(List<ScheduleChoice> items, int page, boolean more) {}
  public record PreparationTask(UUID entryId, UUID entityId, String entityName, String customerName, String description,
      Instant startsAt, String draftQuoteStatus, String draftQuoteError, String requestReference, String draftQuoteNumber) {}
  /** outcome, findings and chargeable apply to completing a visit; the outcome is required for a visit on a request. */
  public record ScheduleAction(@Min(0) int version, UUID quoteItemId, @Size(max=40) String outcome,
      @Size(max=4000) String findings, Boolean chargeable) {
    public ScheduleAction(int version, UUID quoteItemId) { this(version,quoteItemId,null,null,null); }
  }
}
