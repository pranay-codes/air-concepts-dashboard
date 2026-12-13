package com.airconcepts.dashboard.vwork;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Server-only boundary; templateId is null unless independently established by the adapter. */
public interface VworkClient {
  enum Status { UNASSIGNED, UNPUBLISHED, DRAFT, PENDING, DECLINED, ASSIGNED, POSTPONED, STARTED, PAUSED, CANCELED, COMPLETED }
  /**
   * groupIds identify the owning entity (GL-COMPLETE-02). notes may carry the quote reference on jobs created by hand
   * (GL-COMPLETE-04). completedAt is the latest step completion, because vWork documents no job-level completion time.
   */
  record Job(String id, String reference, String templateId, String templateName, Status status,
      String workerName, Instant plannedStart, Instant completedAt, Set<String> groupIds, List<String> notes,
      String customerName, String description) {
    public Job {
      groupIds = groupIds == null ? Set.of() : Set.copyOf(groupIds);
      notes = notes == null ? List.of() : List.copyOf(notes);
    }
    public Job(String id, String reference, String templateId, String templateName, Status status,
        String workerName, Instant plannedStart, Instant completedAt, Set<String> groupIds, List<String> notes) {
      this(id, reference, templateId, templateName, status, workerName, plannedStart, completedAt, groupIds, notes, null, null);
    }
    public Job(String id, String reference, String templateId, String templateName, Status status,
        String workerName, Instant plannedStart, Instant completedAt) {
      this(id, reference, templateId, templateName, status, workerName, plannedStart, completedAt, Set.of(), List.of());
    }
    @Override public String toString() { return "VworkJob[redacted]"; }
  }
  record Group(String id, String name) {}
  record Customer(String id, String name) {
    @Override public String toString() { return "VworkCustomer[redacted]"; }
  }
  @io.swagger.v3.oas.annotations.media.Schema(name = "VworkAvailableTemplate", requiredProperties = {"id", "name"})
  record Template(String id, String name) {}
  record Page(List<Job> jobs, int page, int perPage, int totalPages, int totalEntries) {
    public Page { jobs = List.copyOf(jobs); }
  }
  /** No financial fields are accepted by the job-creation boundary. */
  record ScopeLine(String description, String quantity) {}
  /** The server uses customerThirdPartyId for the Xero contact, then replaces it with the resolved vWork ID before posting. */
  record NewJob(String reference, String templateId, String description, List<ScopeLine> scope,
      String customer, String contactPerson, String phone, String siteAddress, String notes, String customerThirdPartyId, String groupId,
      VworkContactDetails contactDetails) {
    public NewJob(String reference, String templateId, String description, List<ScopeLine> scope,
        String customer, String contactPerson, String phone, String siteAddress, String notes, String customerThirdPartyId, String groupId) {
      this(reference, templateId, description, scope, customer, contactPerson, phone, siteAddress, notes, customerThirdPartyId, groupId, null);
    }
    public NewJob(String reference, String templateId, String description, List<ScopeLine> scope,
        String customer, String contactPerson, String phone, String siteAddress, String notes, String customerThirdPartyId) {
      this(reference, templateId, description, scope, customer, contactPerson, phone, siteAddress, notes, customerThirdPartyId, null);
    }
    public NewJob(String reference, String templateId, String description, List<ScopeLine> scope,
        String customer, String contactPerson, String phone, String siteAddress, String notes) {
      this(reference, templateId, description, scope, customer, contactPerson, phone, siteAddress, notes, null);
    }
    public NewJob(String reference, String templateId, String description, List<ScopeLine> scope) {
      this(reference, templateId, description, scope, null, null, null, null, null, null);
    }
    public NewJob { scope = List.copyOf(scope); }
    public NewJob withCustomerThirdPartyId(String id) {
      return new NewJob(reference, templateId, description, scope, customer, contactPerson, phone, siteAddress, notes, id, groupId, contactDetails);
    }
    public NewJob withReference(String value) {
      return new NewJob(value, templateId, description, scope, customer, contactPerson, phone, siteAddress, notes, customerThirdPartyId, groupId, contactDetails);
    }
    public NewJob withGroupId(String id) {
      return new NewJob(reference, templateId, description, scope, customer, contactPerson, phone, siteAddress, notes, customerThirdPartyId, id, contactDetails);
    }
    public NewJob withContactDetails(VworkContactDetails value) {
      return new NewJob(reference, templateId, description, scope, customer, contactPerson, phone, siteAddress, notes, customerThirdPartyId, groupId, value);
    }
    @Override public String toString() { return "VworkNewJob[redacted]"; }
  }
  Job job(VworkCredential credential, String id);
  default VworkJobSheet jobSheet(VworkCredential credential, String id, java.util.function.Predicate<Set<String>> permitted) {
    var job = job(credential, id);
    if (!permitted.test(job.groupIds())) throw new VworkFailure("VWORK_JOB_OWNERSHIP_CHANGED", "Job ownership changed.", 422, null);
    return new VworkJobSheet(id, List.of(new VworkJobSheet.Line("Job information", "Status", job.status().name())), List.of());
  }
  Page jobs(VworkCredential credential, int page);
  /** Jobs in any of the groups updated after the given time, oldest change first (GL-COMPLETE-03). */
  Page updatedSince(VworkCredential credential, Set<String> groupIds, Instant after, int page);
  List<Group> groups(VworkCredential credential);
  List<Template> templates(VworkCredential credential);
  List<Customer> customers(VworkCredential credential);
  Customer createCustomer(VworkCredential credential, String name, String thirdPartyId, String contact, String phone, String address);
  default Customer createCustomer(VworkCredential credential, NewJob draft) {
    return createCustomer(credential, draft.customer(), draft.customerThirdPartyId(), draft.contactPerson(), draft.phone(), draft.siteAddress());
  }
  default void updateCustomer(VworkCredential credential, String customerId, NewJob draft) {
    throw new UnsupportedOperationException("Customer updates are unavailable");
  }
  List<Job> findByReference(VworkCredential credential, String reference);
  Job create(VworkCredential credential, NewJob draft);
  /**
   * Appends one note to an existing job without touching its other fields (documented `PUT /v5/jobs/{id}.xml`). A failure
   * whose upstream status is 0 or 5xx leaves the outcome unknown; the caller re-reads the job before trying again.
   */
  default void addNote(VworkCredential credential, String jobId, String body) {
    throw new UnsupportedOperationException("This vWork provider cannot add notes");
  }
  /**
   * DEF-006: sets an existing job's planned start and planned duration (seconds) with the documented job update, without
   * sending a worker (docs/spikes/scheduling-vwork-planned-start.md).
   */
  default void updatePlannedTime(VworkCredential credential, String jobId, Instant plannedStart, long durationSeconds) {
    throw new UnsupportedOperationException("This vWork provider cannot update planned times");
  }
}
