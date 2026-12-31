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
      String customerName, String description, String siteAddress, String contactDetails, String workerId) {
    public Job(String id, String reference, String templateId, String templateName, Status status, String workerName,
        Instant plannedStart, Instant completedAt, Set<String> groupIds, List<String> notes, String customerName, String description) {
      this(id, reference, templateId, templateName, status, workerName, plannedStart, completedAt, groupIds, notes, customerName, description, null, null, null);
    }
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
  /** DEF-006: a vWork user who can be given work, listed so a Director can choose them by name. */
  @io.swagger.v3.oas.annotations.media.Schema(name = "VworkAvailableWorker", requiredProperties = {"id", "name"})
  record Worker(String id, String name) {
    @Override public String toString() { return "VworkWorker[redacted]"; }
  }
  record Customer(String id, String name) {
    @Override public String toString() { return "VworkCustomer[redacted]"; }
  }
  @io.swagger.v3.oas.annotations.media.Schema(name = "VworkAvailableTemplate", requiredProperties = {"id", "name"})
  record Template(String id, String name) {}
  record Page(List<Job> jobs, int page, int perPage, int totalPages, int totalEntries) {
    public Page { jobs = List.copyOf(jobs); }
  }
  /** DEF-085: a vWork asset is a physical site. */
  record Asset(String id, String name, String address, Set<String> groupIds, String customerId, boolean enabled) {
    public Asset {
      name = name == null ? "" : name;
      groupIds = groupIds == null ? Set.of() : Set.copyOf(groupIds);
    }
    @Override public String toString() { return "VworkAsset[redacted]"; }
  }
  /** No financial fields are accepted by the job-creation boundary. */
  record ScopeLine(String description, String quantity) {}
  /** The server uses customerThirdPartyId for the Xero contact, then replaces it with the resolved vWork ID before posting. */
  record NewJob(String reference, String templateId, String description, List<ScopeLine> scope,
      String customer, String contactPerson, String phone, String siteAddress, String notes, String customerThirdPartyId, String groupId,
      VworkContactDetails contactDetails, String assetId, List<String> siteSteps) {
    public NewJob(String reference, String templateId, String description, List<ScopeLine> scope,
        String customer, String contactPerson, String phone, String siteAddress, String notes, String customerThirdPartyId, String groupId,
        VworkContactDetails contactDetails) {
      this(reference, templateId, description, scope, customer, contactPerson, phone, siteAddress, notes, customerThirdPartyId, groupId,
          contactDetails, null, List.of());
    }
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
    public NewJob { scope = List.copyOf(scope); siteSteps = List.copyOf(siteSteps); }
    public NewJob withCustomerThirdPartyId(String id) {
      return new NewJob(reference, templateId, description, scope, customer, contactPerson, phone,
          siteAddress, notes, id, groupId, contactDetails, assetId, siteSteps);
    }
    public NewJob withReference(String value) {
      return new NewJob(value, templateId, description, scope, customer, contactPerson, phone,
          siteAddress, notes, customerThirdPartyId, groupId, contactDetails, assetId, siteSteps);
    }
    public NewJob withGroupId(String id) {
      return new NewJob(reference, templateId, description, scope, customer, contactPerson, phone,
          siteAddress, notes, customerThirdPartyId, id, contactDetails, assetId, siteSteps);
    }
    public NewJob withContactDetails(VworkContactDetails value) {
      return new NewJob(reference, templateId, description, scope, customer, contactPerson, phone,
          siteAddress, notes, customerThirdPartyId, groupId, value, assetId, siteSteps);
    }
    public NewJob withAssetId(String value) {
      return new NewJob(reference, templateId, description, scope, customer, contactPerson, phone,
          siteAddress, notes, customerThirdPartyId, groupId, contactDetails, value, siteSteps);
    }
    public NewJob withSiteSteps(List<String> value) {
      return new NewJob(reference, templateId, description, scope, customer, contactPerson, phone,
          siteAddress, notes, customerThirdPartyId, groupId, contactDetails, assetId, value);
    }
    public NewJob withNotes(String value) {
      return new NewJob(reference, templateId, description, scope, customer, contactPerson, phone,
          siteAddress, value, customerThirdPartyId, groupId, contactDetails, assetId, siteSteps);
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
  /** The complete asset list; a partial or malformed list is not a negative lookup. */
  default List<Asset> assets(VworkCredential credential) {
    throw new UnsupportedOperationException("This vWork provider cannot list assets");
  }
  default Asset createAsset(VworkCredential credential, String name, String address, String groupId) {
    throw new UnsupportedOperationException("This vWork provider cannot create assets");
  }
  /** The step names of one template, in order. */
  default List<String> templateSteps(VworkCredential credential, String templateId) {
    throw new UnsupportedOperationException("This vWork provider cannot read template steps");
  }
  List<Job> findByReference(VworkCredential credential, String reference);
  /** ENV-VWORK-01: true when the job belongs to the other environment sharing this vWork account. */
  default boolean ignores(Job job) { return false; }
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
  /** DEF-006: members of any of the groups who can use the vWork mobile app (docs/spikes/vwork-worker-list.md). */
  default List<Worker> workers(VworkCredential credential, Set<String> groupIds) {
    throw new UnsupportedOperationException("This vWork provider cannot list workers");
  }
  default boolean workerInGroup(VworkCredential credential, String group, String worker) { return false; }
  default void assignPeriod(VworkCredential credential, String jobId, Instant start, long seconds, String worker) {
    throw new UnsupportedOperationException("Worker dispatch unavailable");
  }
  default void updatePlannedTime(VworkCredential credential, String jobId, Instant plannedStart, long durationSeconds) {
    throw new UnsupportedOperationException("This vWork provider cannot update planned times");
  }
}
