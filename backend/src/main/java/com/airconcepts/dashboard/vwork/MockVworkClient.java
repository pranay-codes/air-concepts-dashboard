package com.airconcepts.dashboard.vwork;

import java.time.Instant;
import java.util.*;

/** Deterministic in-memory test provider; its template and group IDs are synthetic, not provider evidence. */
public final class MockVworkClient implements VworkClient {
  private static final int PAGE_SIZE = 50;
  private static final int SEARCH_PAGE_SIZE = 200;
  private static final List<Group> GROUPS = List.of(new Group("9001", "Synthetic group A"), new Group("9002", "Synthetic group B"),
      new Group("9003", "Synthetic group C"));
  private final Map<String, Job> jobs = new LinkedHashMap<>();
  private final Map<String, Instant> updated = new HashMap<>();
  private int nextId = 1;
  private final Map<String, Customer> customers = new LinkedHashMap<>();
  private VworkFailure noteFailure;
  private boolean noteAppliedDespiteFailure;
  private int noteCalls;
  private final VworkEnvironment environment;
  public MockVworkClient() { this(VworkEnvironment.UNSEPARATED); }
  public MockVworkClient(VworkEnvironment environment) { this.environment = Objects.requireNonNull(environment); }
  @Override public boolean ignores(Job job) { return environment.ignores(job); }

  @Override public synchronized List<Customer> customers(VworkCredential credential) {
    Objects.requireNonNull(credential, "credential");
    return List.copyOf(customers.values());
  }

  @Override public synchronized Customer createCustomer(VworkCredential credential, String name, String thirdPartyId,
      String contact, String phone, String address) {
    Objects.requireNonNull(credential, "credential");
    if (blank(name)) throw failure("VWORK_INVALID_REQUEST", "Check the customer details.", 400);
    var customer = new Customer(Integer.toString(customers.size() + 1), name);
    customers.put(customer.id(), customer);
    return customer;
  }

  @Override public synchronized Job create(VworkCredential credential, NewJob draft) {
    Objects.requireNonNull(credential, "credential");
    if (draft == null || blank(draft.reference()) || draft.reference().length() > 256 || blank(draft.templateId())
        || blank(draft.description())) throw failure("VWORK_INVALID_REQUEST", "Check the job details.", 400);
    if (jobs.values().stream().anyMatch(job -> draft.reference().equals(job.reference())))
      throw failure("VWORK_DUPLICATE_REFERENCE", "A job already uses this reference.", 409);
    return put(new Job(nextId(), draft.reference(), draft.templateId(), null, Status.UNASSIGNED, null, null, null,
        draft.groupId() == null ? Set.of() : Set.of(draft.groupId()),
        environment == VworkEnvironment.TEST ? List.of(VworkEnvironment.MARKER) : List.of()));
  }
  @Override public synchronized void updateCustomer(VworkCredential credential, String customerId, NewJob draft) {
    Objects.requireNonNull(credential, "credential");
    if (!customers.containsKey(customerId)) throw failure("VWORK_CUSTOMER_NOT_FOUND", "Customer unavailable.", 404);
  }
  /** A job created by hand in vWork: no third-party ID, so any reference is in its notes (GL-COMPLETE-04). */
  public synchronized Job manualJob(Set<String> groupIds, List<String> notes) {
    return put(new Job(nextId(), null, null, null, Status.UNASSIGNED, null, null, null, groupIds, notes));
  }
  @Override public synchronized Job job(VworkCredential credential, String id) {
    Objects.requireNonNull(credential, "credential");
    var result = jobs.get(id);
    if (result == null) throw failure("VWORK_JOB_NOT_FOUND", "The job is unavailable.", 404);
    return result;
  }
  @Override public synchronized Page jobs(VworkCredential credential, int page) {
    Objects.requireNonNull(credential, "credential");
    return page(List.copyOf(jobs.values()), page, PAGE_SIZE);
  }
  @Override public synchronized Page updatedSince(VworkCredential credential, Set<String> groupIds, Instant after, int page) {
    Objects.requireNonNull(credential, "credential");
    if (groupIds == null || groupIds.isEmpty() || after == null) throw new IllegalArgumentException("Groups and time are required");
    var matching = jobs.values().stream()
        .filter(job -> job.groupIds().stream().anyMatch(groupIds::contains) && updated.get(job.id()).isAfter(after))
        .sorted(Comparator.comparing(job -> updated.get(job.id()))).toList();
    return page(matching, page, SEARCH_PAGE_SIZE);
  }
  @Override public List<Group> groups(VworkCredential credential) {
    Objects.requireNonNull(credential, "credential");
    return GROUPS;
  }
  @Override public List<Template> templates(VworkCredential credential) {
    Objects.requireNonNull(credential, "credential");
    return List.of(new Template("1", "Synthetic installation"), new Template("2", "Synthetic service"));
  }
  private final Map<String, Asset> assets = new LinkedHashMap<>();
  @Override public synchronized List<Asset> assets(VworkCredential credential) {
    Objects.requireNonNull(credential, "credential");
    return List.copyOf(assets.values());
  }
  @Override public synchronized Asset createAsset(VworkCredential credential, String name, String address, String groupId) {
    Objects.requireNonNull(credential, "credential");
    if (blank(name) || blank(address)) throw failure("VWORK_INVALID_REQUEST", "Check the asset details.", 422);
    if (assets.values().stream().anyMatch(asset -> asset.name().equalsIgnoreCase(name)))
      throw failure("VWORK_DUPLICATE_ASSET", "An asset already uses this name.", 422);
    return addAsset(new Asset(Integer.toString(assets.size() + 1), name, address, Set.of(groupId), null, true));
  }
  /** Test hook: an asset as someone set it up in vWork. */
  public synchronized Asset addAsset(Asset asset) { assets.put(asset.id(), asset); return asset; }
  @Override public List<String> templateSteps(VworkCredential credential, String templateId) {
    Objects.requireNonNull(credential, "credential");
    return VworkJobSteps.REQUIRED;
  }
  @Override public synchronized List<Job> findByReference(VworkCredential credential, String reference) {
    Objects.requireNonNull(credential, "credential");
    return jobs.values().stream().filter(job -> Objects.equals(job.reference(), reference) && !ignores(job)).toList();
  }
  /** Test hook: the next note call fails; with applied=true the note is still stored, as when a response is lost. */
  public synchronized void failNextNote(VworkFailure failure, boolean applied) { noteFailure = failure; noteAppliedDespiteFailure = applied; }
  public synchronized int noteCalls() { return noteCalls; }
  /** Test hook: the job as vWork would report it after a person completed it, with a customer and description. */
  public synchronized void describe(String id, String customerName, String description) {
    var c = get(id);
    put(new Job(id, c.reference(), c.templateId(), c.templateName(), c.status(), c.workerName(), c.plannedStart(), c.completedAt(),
        c.groupIds(), c.notes(), customerName, description));
  }
  @Override public synchronized void addNote(VworkCredential credential, String jobId, String body) {
    Objects.requireNonNull(credential, "credential");
    noteCalls++;
    var c = get(jobId);
    if (blank(body)) throw failure("VWORK_INVALID_REQUEST", "Check the note.", 422);
    if (noteFailure != null) {
      var failure = noteFailure;
      noteFailure = null;
      if (noteAppliedDespiteFailure) store(c, body);
      throw failure;
    }
    store(c, body);
  }
  private void store(Job c, String body) {
    var notes = new ArrayList<>(c.notes());
    notes.add(body);
    put(new Job(c.id(), c.reference(), c.templateId(), c.templateName(), c.status(), c.workerName(), c.plannedStart(), c.completedAt(),
        c.groupIds(), notes, c.customerName(), c.description(), c.siteAddress(), c.contactDetails(), c.workerId()));
  }
  private final Map<String, Long> plannedDurations = new HashMap<>();
  private VworkFailure planFailure;
  private int planCalls;
  /** Test hook: the next planned-time update fails. */
  public synchronized void failNextPlannedTime(VworkFailure failure) { planFailure = failure; }
  public synchronized int plannedTimeCalls() { return planCalls; }
  public synchronized Long plannedDuration(String id) { return plannedDurations.get(id); }
  @Override public List<Worker> workers(VworkCredential credential, Set<String> groupIds) {
    Objects.requireNonNull(credential, "credential");
    return List.of(new Worker("41", "Synthetic worker one"), new Worker("42", "Synthetic worker two"));
  }
  @Override public boolean workerInGroup(VworkCredential credential, String group, String worker) {
    return worker.matches("[1-9][0-9]{0,31}");
  }
  @Override public synchronized void assignPeriod(VworkCredential credential, String jobId, Instant start, long seconds, String worker) {
    updatePlannedTime(credential, jobId, start, seconds);
    var c = get(jobId);
    put(new Job(jobId, c.reference(), c.templateId(), c.templateName(), Status.ASSIGNED, "Worker " + worker, start, c.completedAt(),
        c.groupIds(), c.notes(), c.customerName(), c.description(), c.siteAddress(), c.contactDetails(), worker));
  }
  @Override public synchronized void updatePlannedTime(VworkCredential credential, String jobId, Instant plannedStart, long durationSeconds) {
    Objects.requireNonNull(credential, "credential");
    planCalls++;
    var c = get(jobId);
    if (plannedStart == null || durationSeconds <= 0) throw failure("VWORK_INVALID_REQUEST", "Check the planned time.", 422);
    if (planFailure != null) { var failure = planFailure; planFailure = null; throw failure; }
    plannedDurations.put(jobId, durationSeconds);
    put(new Job(jobId, c.reference(), c.templateId(), c.templateName(), c.status(), c.workerName(), plannedStart, c.completedAt(),
        c.groupIds(), c.notes(), c.customerName(), c.description(), c.siteAddress(), c.contactDetails(), c.workerId()));
  }
  public synchronized void assignGroups(String id, Set<String> groupIds) {
    var c = get(id);
    put(new Job(id, c.reference(), c.templateId(), c.templateName(), c.status(), c.workerName(), c.plannedStart(), c.completedAt(), groupIds, c.notes(), c.customerName(), c.description(), c.siteAddress(), c.contactDetails(), c.workerId()));
  }
  public synchronized void schedule(String id, String worker, Instant start) {
    if (blank(worker) || start == null) throw new IllegalArgumentException("Worker and start are required");
    var c = get(id);
    put(new Job(id, c.reference(), c.templateId(), c.templateName(), Status.ASSIGNED, worker, start, null, c.groupIds(), c.notes(), c.customerName(), c.description(), c.siteAddress(), c.contactDetails(), c.workerId()));
  }
  public synchronized void complete(String id, Instant completedAt) {
    Objects.requireNonNull(completedAt, "completedAt");
    var c = get(id);
    put(new Job(id, c.reference(), c.templateId(), c.templateName(), Status.COMPLETED, c.workerName(), c.plannedStart(), completedAt,
        c.groupIds(), c.notes(), c.customerName(), c.description(), c.siteAddress(), c.contactDetails(), c.workerId()));
  }
  private Job put(Job job) {
    jobs.put(job.id(), job);
    var now = Instant.now();
    var previous = updated.get(job.id());
    updated.put(job.id(), previous != null && !now.isAfter(previous) ? previous.plusNanos(1000) : now);
    return job;
  }
  private String nextId() { return "mock-" + String.format(Locale.ROOT, "%06d", nextId++); }
  private static Page page(List<Job> all, int page, int size) {
    if (page < 1) throw new IllegalArgumentException("Page must be positive");
    long offset = (long) (page - 1) * size;
    int start = (int) Math.min(all.size(), offset);
    int end = Math.min(all.size(), start + size);
    return new Page(all.subList(start, end), page, size, (all.size() + size - 1) / size, all.size());
  }
  private Job get(String id) {
    var result = jobs.get(id);
    if (result == null) throw failure("VWORK_JOB_NOT_FOUND", "The job is unavailable.", 404);
    return result;
  }
  private static boolean blank(String value) { return value == null || value.isBlank(); }
  private static VworkFailure failure(String code, String message, int status) { return new VworkFailure(code, message, status, null); }
}
