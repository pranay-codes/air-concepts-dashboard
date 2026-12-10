package com.airconcepts.dashboard.scheduling;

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
      @Min(-1) int version, @Size(max=64) String acknowledgement, UUID xeroContactId) {
    public ScheduleDraft(UUID entityId,String kind,UUID jobId,String customerName,String contactDetails,String siteAddress,String description,String notes,Instant startsAt,Instant endsAt,List<UUID> employeeIds,UUID responsibleId,int version,String acknowledgement){this(entityId,kind,jobId,customerName,contactDetails,siteAddress,description,notes,startsAt,endsAt,employeeIds,responsibleId,version,acknowledgement,null);}
  }
  public record ScheduleEntry(UUID id, UUID entityId, String entityName, String kind, UUID jobId,
      String externalJobId, String customerName, String contactDetails, String siteAddress, String description,
      String notes, Instant startsAt, Instant endsAt, List<UUID> employeeIds, UUID responsibleId,
      String status, UUID quoteItemId, String syncStatus, String syncError, Instant lastSyncedAt, String externalRef, int version, String quoteNumber, UUID xeroQuoteId, String jobStatus, UUID xeroContactId,String xeroContactName) {}
  public record ScheduleConflict(UUID entryId, UUID employeeId, String employeeName, String activity,
      Instant startsAt, Instant endsAt, int version) {}
  public record ScheduleSave(boolean saved, ScheduleEntry entry, List<ScheduleConflict> conflicts, String acknowledgement) {}
  public record ScheduleEmployee(UUID id, String name, boolean active) {}
  public record ScheduleCalendar(List<ScheduleEntry> entries, List<ScheduleEmployee> employees, boolean truncated) {}
  public record ScheduleChoice(UUID id, UUID entityId, String label, String customerName, String description, String schedulingStatus) {}
  public record ScheduleChoices(List<ScheduleChoice> items, int page, boolean more) {}
  public record PreparationTask(UUID entryId, UUID entityId, String entityName, String customerName, String description, Instant startsAt) {}
  public record ScheduleAction(@Min(0) int version, UUID quoteItemId) {}
}
