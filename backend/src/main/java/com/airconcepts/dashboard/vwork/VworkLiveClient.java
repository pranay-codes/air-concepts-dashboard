package com.airconcepts.dashboard.vwork;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Documented v5 jobs API. Creation uses the Templated Jobs clone endpoint.
 */
public final class VworkLiveClient implements VworkClient {
  /** Documented host for the v5 API (see the v5 API overview and the Templated Jobs OpenAPI servers entry). */
  private static final String HOST = "https://go.vworkapp.com/api/v5";
  private static final String BASE = HOST + "/jobs";
  private static final Logger log = LoggerFactory.getLogger(VworkLiveClient.class);
  private static final int MAX_BYTES = 10 * 1024 * 1024;
  private static final int PAGE_SIZE = 50;
  /** The documented example page size for searches; vWork documents no maximum (GL-COMPLETE-03). */
  private static final int SEARCH_PAGE_SIZE = 200;
  private static final DateTimeFormatter QUERY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx");
  private static final int MAX_NOTES = 8000;
  @FunctionalInterface public interface Transport {
    Response send(URI uri, Map<String, String> headers) throws Exception;
    default Response sendJobSheetRead(URI uri, Map<String, String> headers) throws Exception {
      return send(uri, headers);
    }
    /** Writes need a method and body. Read-only transports keep the default and reject writes. */
    default Response send(String method, URI uri, byte[] body, Map<String, String> headers) throws Exception {
      throw new UnsupportedOperationException("This transport is read-only");
    }
  }
  public record Response(int status, Map<String, String> headers, byte[] body) {
    public Response { headers = Map.copyOf(headers); body = body.clone(); }
    @Override public String toString() { return "VworkResponse[redacted]"; }
  }
  private final Transport transport;
  private final Clock clock;
  private final VworkEnvironment environment;
  public VworkLiveClient(Transport transport, Clock clock) {
    this(transport, clock, VworkEnvironment.UNSEPARATED);
  }
  public VworkLiveClient(Transport transport, Clock clock, VworkEnvironment environment) {
    this.transport = Objects.requireNonNull(transport); this.clock = Objects.requireNonNull(clock);
    this.environment = Objects.requireNonNull(environment);
  }

  @Override public boolean ignores(Job job) { return environment.ignores(job); }

  /** The job as this environment knows it: Test drops its own third-party ID prefix. */
  private Job own(Job job) {
    String reference = environment.inbound(job.reference());
    return Objects.equals(reference, job.reference()) ? job : new Job(job.id(), reference, job.templateId(), job.templateName(),
        job.status(), job.workerName(), job.plannedStart(), job.completedAt(), job.groupIds(), job.notes(), job.customerName(),
        job.description(), job.siteAddress(), job.contactDetails(), job.workerId());
  }

  /** A dedicated HTTP client has no redirects, request logging or shared Xero interceptors. */
  public static VworkLiveClient production(Clock clock, VworkEnvironment environment,
      java.util.function.UnaryOperator<Transport> wrap) {
    HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    Transport transport = new Transport() {
      @Override public Response send(URI uri, Map<String, String> headers) throws Exception {
        return exchange(http, "GET", uri, null, headers);
      }
      @Override public Response sendJobSheetRead(URI uri, Map<String, String> headers) throws Exception {
        var pending = http.sendAsync(buildRequest("GET", uri, null, headers),
            ignored -> HttpResponse.BodySubscribers.limiting(HttpResponse.BodySubscribers.ofByteArray(), MAX_BYTES));
        try {
          var response = pending.get(20, java.util.concurrent.TimeUnit.SECONDS);
          var selected = new HashMap<String, String>();
          response.headers().firstValue("Content-Encoding").ifPresent(v -> selected.put("Content-Encoding", v));
          response.headers().firstValue("Retry-After").ifPresent(v -> selected.put("Retry-After", v));
          return new Response(response.statusCode(), selected, response.body());
        } finally {
          if (!pending.isDone()) pending.cancel(true);
        }
      }
      @Override public Response send(String method, URI uri, byte[] body, Map<String, String> headers) throws Exception {
        return exchange(http, method, uri, body, headers);
      }
    };
    return new VworkLiveClient(wrap.apply(transport), clock, environment);
  }

  private static Response exchange(HttpClient http, String method, URI uri, byte[] body, Map<String, String> headers)
      throws Exception {
    var response = http.send(buildRequest(method, uri, body, headers), HttpResponse.BodyHandlers.ofInputStream());
    try (var stream = response.body()) {
      byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
      if (bytes.length > MAX_BYTES) throw new IOException("Response exceeds limit");
      var selected = new HashMap<String, String>();
      response.headers().firstValue("Content-Encoding").ifPresent(v -> selected.put("Content-Encoding", v));
      response.headers().firstValue("Retry-After").ifPresent(v -> selected.put("Retry-After", v));
      return new Response(response.statusCode(), selected, bytes);
    }
  }

  static HttpRequest buildRequest(String method, URI uri, byte[] body, Map<String, String> headers) {
    var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20));
    request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
    headers.forEach(request::header);
    return request.build();
  }

  @Override public Job job(VworkCredential credential, String id) {
    if (id == null || !id.matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid vWork job ID");
    var result = own(parseJob(request(credential, "/" + id + ".xml", "")));
    if (!id.equals(result.id())) throw malformed();
    return result;
  }

  @Override public VworkJobSheet jobSheet(VworkCredential credential, String id, java.util.function.Predicate<Set<String>> permitted) {
    if (id == null || !id.matches("[0-9]{1,32}")) throw malformed();
    var root = document(jobSheetRead(credential, "/jobs/" + id + ".xml", "application/xml"));
    var job = own(parseJob(root));
    if (!id.equals(job.id()) || !permitted.test(job.groupIds()))
      throw new VworkFailure("VWORK_JOB_OWNERSHIP_CHANGED", "Job ownership changed.", 422, null);
    long deadline = System.nanoTime() + java.time.Duration.ofMinutes(2).toNanos();
    var report = new VworkJobSheetData(path -> {
      if (System.nanoTime() >= deadline) throw unavailable();
      try { return decoded(jobSheetRead(credential, path, "image/jpeg, image/png")); }
      catch (IOException invalid) { throw malformed(); }
    });
    String customerId = child(root, "customer_id"), assetId = child(root, "asset_id");
    if (customerId != null && !customerId.isBlank())
      report.customer(sheetRecord(credential, "customers", "customer", customerId));
    if (assetId != null && !assetId.isBlank()) {
      var asset = sheetRecord(credential, "assets", "asset", assetId);
      var assetGroups = groupIds(child(asset, "group_ids"));
      String assetCustomer = child(asset, "customer_id");
      // DEF-085: a site asset in this entity's group serves every customer at the site. An ungrouped asset cannot be
      // attributed to an entity, so it must still belong to the job's customer.
      if (assetGroups.isEmpty()
          ? assetCustomer == null || assetCustomer.isBlank() || !assetCustomer.equals(customerId)
          : !permitted.test(assetGroups))
        throw new VworkFailure("VWORK_JOB_OWNERSHIP_CHANGED", "Asset ownership could not be verified.", 422, null);
      report.asset(asset);
    }
    return report.read(job, root);
  }

  private Element sheetRecord(VworkCredential credential, String collection, String type, String id) {
    if (!id.matches("[0-9]{1,32}")) throw malformed();
    var record = document(jobSheetRead(credential, "/" + collection + "/" + id + ".xml", "application/xml"));
    if (!type.equals(record.getTagName()) || !id.equals(child(record, "id"))) throw malformed();
    return record;
  }

  private Response jobSheetRead(VworkCredential credential, String path, String accept) {
    var uri = URI.create(HOST + path + "?api_key=" + encode(credential.value()));
    Response response;
    try { response = transport.sendJobSheetRead(uri, Map.of("Accept-Encoding", "gzip", "Accept", accept)); }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw unavailable(); }
    catch (Exception failure) { throw unavailable(); }
    if (response == null) throw unavailable();
    if (response.status() < 200 || response.status() >= 300) throw httpFailure(response);
    return response;
  }

  @Override public List<Job> findByReference(VworkCredential credential, String reference) {
    if (reference == null || reference.isBlank() || reference.length() > 256) throw new IllegalArgumentException("Invalid reference");
    try {
      var root = request(credential, "/" + encode(environment.outbound(reference)) + ".xml", "&use_third_party_id=true");
      var result = own(parseJob(root));
      if (!reference.equals(result.reference())) throw malformed();
      return ignores(result) ? List.of() : List.of(result);
    } catch (VworkFailure failure) {
      if ("VWORK_JOB_NOT_FOUND".equals(failure.code())) return List.of();
      throw failure;
    }
  }

  @Override public Page jobs(VworkCredential credential, int page) {
    if (page < 1) throw new IllegalArgumentException("Page must be positive");
    return own(page(request(credential, ".xml", "&page=" + page + "&per_page=" + PAGE_SIZE), page, PAGE_SIZE));
  }

  /** Documented search filters: group_ids, updated_at (jobs updated after), sort_by, sort_dir, page and per_page. */
  @Override public Page updatedSince(VworkCredential credential, Set<String> groupIds, Instant after, int page) {
    if (page < 1) throw new IllegalArgumentException("Page must be positive");
    Objects.requireNonNull(after, "after");
    if (groupIds == null || groupIds.isEmpty() || groupIds.size() > 20
        || groupIds.stream().anyMatch(id -> id == null || !id.matches("[0-9]{1,32}"))) throw new IllegalArgumentException("Invalid groups");
    String groups = String.join(",", new TreeSet<>(groupIds));
    String since = QUERY_TIME.format(after.atOffset(ZoneOffset.UTC));
    return own(page(request(credential, ".xml", "&group_ids=" + encode(groups) + "&updated_at=" + encode(since)
        + "&sort_by=updated_at&sort_dir=asc&page=" + page + "&per_page=" + SEARCH_PAGE_SIZE), page, SEARCH_PAGE_SIZE));
  }

  private Page own(Page page) {
    return new Page(page.jobs().stream().map(this::own).toList(), page.page(), page.perPage(), page.totalPages(), page.totalEntries());
  }

  /** Documented groups list (GL-COMPLETE-01). Only the ID and name are read. */
  @Override public List<Group> groups(VworkCredential credential) {
    Element root = requestUrl(credential, HOST + "/groups.xml", "");
    if (!"groups".equals(root.getTagName())) throw malformed();
    var result = new ArrayList<Group>();
    var seen = new HashSet<String>();
    var children = root.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      if (children.item(i) instanceof Element element) {
        if (!"group".equals(element.getTagName())) throw malformed();
        String id = child(element, "id"), name = child(element, "name");
        if (id == null || !id.matches("[0-9]{1,32}") || !seen.add(id) || (name != null && name.length() > 160)) throw malformed();
        result.add(new Group(id, name == null ? id : name));
      }
    }
    if (result.size() > 500) throw malformed();
    return List.copyOf(result);
  }

  @Override public List<Template> templates(VworkCredential credential) {
    var result = new ArrayList<Template>();
    var seen = new HashSet<String>();
    int totalPages = -1, totalEntries = -1;
    for (int page = 1; page <= 100; page++) {
      Element root = requestUrl(credential, HOST + "/templates.xml", "&page=" + page + "&per_page=50");
      if (!"templates".equals(root.getTagName())) throw malformed();
      int current = attribute(root, "current_page"), perPage = attribute(root, "per_page");
      int pages = attribute(root, "total_pages"), entries = attribute(root, "total_entries");
      if (current != page || perPage < 1 || perPage > 200 || pages < 0 || pages > 100 || entries < 0 || entries > 5000
          || (page > 1 && (pages != totalPages || entries != totalEntries))) throw malformed();
      totalPages = pages; totalEntries = entries;
      var rows = elements(root, "template");
      if (rows.size() > perPage) throw malformed();
      for (var row : rows) {
        String id = child(row, "id"), name = child(row, "template_name");
        if (id == null || !id.matches("[0-9]{1,32}") || name == null || name.length() > 500 || !seen.add(id)) throw malformed();
        result.add(new Template(id, name));
      }
      if (page >= pages) {
        if (result.size() != entries) throw malformed();
        return List.copyOf(result);
      }
    }
    throw malformed();
  }

  /** Reads the complete paginated customer list; a malformed or inconsistent list is not a negative lookup. */
  @Override public List<Customer> customers(VworkCredential credential) {
    var result = new ArrayList<Customer>();
    var seen = new HashSet<String>();
    int totalPages = -1, totalEntries = -1;
    for (int page = 1; page <= 1000; page++) {
      Element root = requestUrl(credential, HOST + "/customers.xml", "&page=" + page + "&per_page=50");
      if (!"customers".equals(root.getTagName())) throw malformed();
      int current = attribute(root, "current_page"), perPage = attribute(root, "per_page");
      int pages = attribute(root, "total_pages"), entries = attribute(root, "total_entries");
      if (current != page || perPage < 1 || perPage > 200 || pages < 0 || pages > 1000 || entries < 0 || entries > 200000
          || (page > 1 && (pages != totalPages || entries != totalEntries))) throw malformed();
      totalPages = pages; totalEntries = entries;
      var rows = elements(root, "customer");
      if (rows.size() > perPage) throw malformed();
      for (var row : rows) {
        String id = child(row, "id"), name = child(row, "name");
        if (id == null || !id.matches("[0-9]{1,32}") || name == null || name.length() > 500 || !seen.add(id)) throw malformed();
        result.add(new Customer(id, name));
      }
      if (page >= pages) {
        if (result.size() != entries) throw malformed();
        return List.copyOf(result);
      }
    }
    throw malformed();
  }

  @Override public List<Asset> assets(VworkCredential credential) {
    var result = new ArrayList<Asset>();
    var seen = new HashSet<String>();
    int totalPages = -1, totalEntries = -1;
    for (int page = 1; page <= 1000; page++) {
      Element root = requestUrl(credential, HOST + "/assets.xml", "&page=" + page + "&per_page=50");
      if (!"assets".equals(root.getTagName())) throw malformed();
      int current = attribute(root, "current_page"), pages = attribute(root, "total_pages"), entries = attribute(root, "total_entries");
      if (current != page || pages < 0 || pages > 1000 || entries < 0 || entries > 200000
          || (page > 1 && (pages != totalPages || entries != totalEntries))) throw malformed();
      totalPages = pages; totalEntries = entries;
      for (var row : elements(root, "asset")) {
        var asset = asset(row);
        if (!seen.add(asset.id())) throw malformed();
        result.add(asset);
      }
      if (page >= pages) {
        if (result.size() != entries) throw malformed();
        return List.copyOf(result);
      }
    }
    throw malformed();
  }

  /** No customer and no coordinates: the asset is the site itself, visible to the entity's group only. */
  @Override public Asset createAsset(VworkCredential credential, String name, String address, String groupId) {
    if (groupId == null || !groupId.matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid group ID");
    var xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><asset>");
    element(xml, "name", required(name, 500, "asset name"));
    element(xml, "group_ids", groupId);
    xml.append("<location>");
    element(xml, "formatted_address", required(address, 2000, "address"));
    xml.append("</location></asset>");
    URI uri = URI.create(HOST + "/assets.xml?api_key=" + encode(credential.value()));
    Response response;
    try { response = transport.send("POST", uri, xml.toString().getBytes(StandardCharsets.UTF_8),
        Map.of("Accept-Encoding", "gzip", "Accept", "application/xml", "Content-Type", "application/xml; charset=utf-8")); }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw unavailable(); }
    catch (Exception failure) { throw unavailable(); }
    if (response == null) throw unavailable();
    if (response.status() < 200 || response.status() >= 300) throw httpFailure(response);
    var root = document(response);
    if (!"asset".equals(root.getTagName())) throw malformed();
    return asset(root);
  }

  @Override public List<String> templateSteps(VworkCredential credential, String templateId) {
    if (templateId == null || !templateId.matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid template ID");
    Element root = requestUrl(credential, HOST + "/templates/" + templateId + ".xml", "");
    if (!"template".equals(root.getTagName()) || !templateId.equals(child(root, "id"))) throw malformed();
    var steps = element(root, "steps");
    if (steps == null) return List.of();
    return elements(steps, "step").stream().map(step -> child(step, "name")).filter(Objects::nonNull).toList();
  }

  private static Asset asset(Element row) {
    String id = child(row, "id");
    if (id == null || !id.matches("[0-9]{1,32}")) throw rejected("asset id");
    var location = element(row, "location");
    return new Asset(id, child(row, "name"), location == null ? null : child(location, "formatted_address"),
        groupIds(child(row, "group_ids")), child(row, "customer_id"), !"false".equalsIgnoreCase(child(row, "enabled")));
  }

  @Override public Customer createCustomer(VworkCredential credential, String name, String thirdPartyId, String contact, String phone, String address) {
    return createCustomer(credential, new NewJob(null,null,null,List.of(),name,contact,phone,address,null,thirdPartyId));
  }

  @Override public Customer createCustomer(VworkCredential credential, NewJob draft) {
    return writeCustomer(credential, null, draft);
  }

  @Override public void updateCustomer(VworkCredential credential, String customerId, NewJob draft) {
    if (customerId == null || !customerId.matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid customer ID");
    var updated = writeCustomer(credential, customerId, draft);
    if (!customerId.equals(updated.id())) throw malformed();
  }

  private Customer writeCustomer(VworkCredential credential, String customerId, NewJob draft) {
    var details = draft.contactDetails();
    String name=draft.customer(), thirdPartyId=draft.customerThirdPartyId(), contact=draft.contactPerson(), phone=draft.phone();
    String address=details == null ? draft.siteAddress() : details.deliveryAddress();
    String customerName = required(name, 500, "customer name");
    var xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><customer>");
    element(xml, "name", customerName);
    if (customerId == null && thirdPartyId != null && !thirdPartyId.isBlank()) element(xml, "third_party_id", required(thirdPartyId, 64, "third-party ID"));
    if (details != null && details.additionalDetails() != null && !details.additionalDetails().isBlank()) {
      String notes=details.additionalDetails();
      if (customerId != null) {
        String existing=customerNotes(credential,customerId);
        if (existing != null && !existing.isBlank()) notes=existing.contains(notes) ? existing : existing + "\n\n" + notes;
      }
      optional(xml,"notes",notes,MAX_NOTES);
    }
    xml.append("<delivery_contact>");
    String first = contact, last = null;
    if (details != null && Objects.equals(contact, java.util.stream.Stream.of(details.firstName(),details.lastName())
        .filter(value -> value != null && !value.isBlank()).map(String::strip).collect(java.util.stream.Collectors.joining(" ")))) {
      first=details.firstName(); last=details.lastName();
    }
    optional(xml,"first_name",first,500); optional(xml,"last_name",last,500);
    if (phone != null && !phone.isBlank()) element(xml, "phone", required(phone, 40, "phone"));
    if (details != null) contactFields(xml,details);
    if (address != null && !address.isBlank()) {
      xml.append("<location>"); element(xml, "formatted_address", required(address, 2000, "address")); xml.append("</location>");
    }
    xml.append("</delivery_contact>");
    if (details != null) {
      xml.append("<billing_contact>");
      optional(xml,"first_name",details.firstName(),500); optional(xml,"last_name",details.lastName(),500);
      contactFields(xml,details);
      optional(xml,"phone",phone,40);
      if (details.billingAddress() != null && !details.billingAddress().isBlank()) {
        xml.append("<location>"); optional(xml,"formatted_address",details.billingAddress(),2000); xml.append("</location>");
      }
      xml.append("</billing_contact>");
    }
    xml.append("</customer>");
    URI uri = URI.create(HOST + "/customers" + (customerId == null ? "" : "/" + customerId) + ".xml?api_key=" + encode(credential.value()));
    Response response;
    try { response = transport.send(customerId == null ? "POST" : "PUT", uri, xml.toString().getBytes(StandardCharsets.UTF_8),
        Map.of("Accept-Encoding", "gzip", "Accept", "application/xml", "Content-Type", "application/xml; charset=utf-8")); }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw unavailable(); }
    catch (Exception failure) { throw unavailable(); }
    if (response == null) throw unavailable();
    if (response.status() < 200 || response.status() >= 300) throw httpFailure(response);
    var root = document(response);
    if (!"customer".equals(root.getTagName())) throw malformed();
    String id = child(root, "id"), returnedName = child(root, "name");
    if (id == null || !id.matches("[0-9]{1,32}") || returnedName == null || !customerName.equals(returnedName)) throw malformed();
    return new Customer(id, returnedName);
  }

  private static void contactFields(StringBuilder xml, VworkContactDetails details) {
    optional(xml,"email",details.email(),1000); optional(xml,"fax",details.fax(),40);
    // vWork mobile requires country-code digits. Preserve any other source format in phone and notes.
    if (details.mobile() != null && details.mobile().matches("[1-9][0-9]{6,14}")) optional(xml,"mobile",details.mobile(),40);
  }
  private String customerNotes(VworkCredential credential, String customerId) {
    URI uri=URI.create(HOST + "/customers/" + customerId + ".xml?api_key=" + encode(credential.value()));
    Response response;
    try { response=transport.send(uri,Map.of("Accept-Encoding","gzip","Accept","application/xml")); }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw unavailable(); }
    catch (Exception failure) { throw unavailable(); }
    if (response == null) throw unavailable();
    if (response.status() < 200 || response.status() >= 300) throw httpFailure(response);
    var root=document(response);
    if (!"customer".equals(root.getTagName()) || !customerId.equals(child(root,"id"))) throw malformed();
    return child(root,"notes");
  }
  private static void optional(StringBuilder xml, String name, String value, int max) {
    if (value != null && !value.isBlank()) element(xml,name,required(value,max,name));
  }

  /**
   * vWork reports per_page as the number of jobs it returned, which can be fewer than asked for and zero when nothing
   * matches (docs/spikes/gl-vwork-api.md). Later pages are found from total_pages.
   */
  private static Page page(Element root, int page, int requestedSize) {
    if (!"jobs".equals(root.getTagName())) throw rejected("job list root element");
    int current = attribute(root, "current_page"), perPage = attribute(root, "per_page");
    int totalPages = attribute(root, "total_pages"), totalEntries = attribute(root, "total_entries");
    if (current != page || perPage < 0 || perPage > requestedSize || totalPages < 0 || totalEntries < 0)
      throw rejected("job list header: current_page=" + current + " per_page=" + perPage + " total_pages=" + totalPages
          + " total_entries=" + totalEntries + ", asked for page " + page + " of " + requestedSize);
    var jobs = new ArrayList<Job>();
    var seen = new HashSet<String>();
    var children = root.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      if (children.item(i) instanceof Element element) {
        if (!"job".equals(element.getTagName())) throw rejected("job list holds an element that is not a job");
        Job job;
        try { job = parseJob(element); }
        catch (VworkFailure failure) { log.warn("Rejected a vWork reply: job {} in the job list", safeId(element)); throw failure; }
        if (!seen.add(job.id())) throw rejected("job list holds the same job twice");
        jobs.add(job);
      }
    }
    if (jobs.size() > perPage) throw rejected("job list holds more jobs than per_page");
    return new Page(jobs, current, perPage, totalPages, totalEntries);
  }

  /** Creates a job from the entity's template with the reference as third-party ID. */
  @Override public Job create(VworkCredential credential, NewJob draft) {
    Objects.requireNonNull(credential, "credential");
    Objects.requireNonNull(draft, "draft");
    byte[] body = clonePayload(draft, environment);
    URI uri = URI.create(BASE + "/clone.xml?api_key=" + encode(credential.value()));
    Response response;
    try {
      response = transport.send("POST", uri, body, Map.of("Accept-Encoding", "gzip", "Accept", "application/xml",
          "Content-Type", "application/xml; charset=utf-8"));
    }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw unavailable(); }
    catch (Exception failure) { throw unavailable(); }
    if (response == null) throw unavailable();
    if (response.status() < 200 || response.status() >= 300) throw httpFailure(response);
    Element root = document(response);
    Job result = own(parseJob(root));
    if (!draft.reference().equals(result.reference())) throw malformed();
    return result;
  }

  /**
   * The clone payload includes the resolved vWork customer ID and descriptive job notes.
   */
  static byte[] clonePayload(NewJob draft) {
    return clonePayload(draft, VworkEnvironment.UNSEPARATED);
  }

  static byte[] clonePayload(NewJob draft, VworkEnvironment environment) {
    String reference = required(draft.reference(), 255, "reference");
    String template = required(draft.templateId(), 120, "template");
    String customer = required(draft.customerThirdPartyId(), 64, "customer");
    if (!customer.matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid customer ID");
    var xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<job>");
    if (template.matches("[0-9]{1,32}")) element(xml, "template_id", template);
    else element(xml, "template_name", template);
    element(xml, "third_party_id", environment.outbound(reference));
    element(xml, "customer_id", customer);
    if (draft.groupId() != null) {
      if (!draft.groupId().matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid group ID");
      element(xml, "group_ids", draft.groupId());
    }
    if (draft.assetId() != null) {
      if (!draft.assetId().matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid asset ID");
      element(xml, "asset_id", draft.assetId());
    }
    if (!draft.siteSteps().isEmpty()) {
      String site = required(draft.siteAddress(), 2000, "site address");
      xml.append("<steps type=\"array\">");
      for (var step : draft.siteSteps()) {
        xml.append("<step>");
        element(xml, "name", required(step, 500, "step name"));
        xml.append("<location>");
        element(xml, "formatted_address", site);
        xml.append("</location></step>");
      }
      xml.append("</steps>");
    }
    String notes = notesText(draft);
    if (environment == VworkEnvironment.TEST) notes = (VworkEnvironment.MARKER + "\n" + notes).strip();
    if (!notes.isEmpty()) {
      xml.append("<notes type=\"array\"><note>");
      element(xml, "body", notes);
      xml.append("</note></notes>");
    }
    xml.append("</job>");
    return xml.toString().getBytes(StandardCharsets.UTF_8);
  }

  public static String notesText(NewJob draft) {
    String text = new JobNotes().format(draft);
    // Room for the Test marker line is kept in every environment, so a draft that fits here fits when it is sent.
    if (text.length() > MAX_NOTES - VworkEnvironment.MARKER.length() - 1) throw new IllegalArgumentException("Job notes are too long");
    return text;
  }

  private static String required(String value, int max, String field) {
    if (value == null || value.isBlank() || value.length() > max) throw new IllegalArgumentException("Invalid " + field);
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c < 0x20 && c != '\n' && c != '\r' && c != '\t') throw new IllegalArgumentException("Invalid " + field);
    }
    return value.strip();
  }

  private static void element(StringBuilder xml, String name, String value) {
    xml.append('<').append(name).append('>').append(escape(value)).append("</").append(name).append('>');
  }

  static String escape(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;");
  }


  private Element request(VworkCredential credential, String path, String query) {
    return requestUrl(credential, BASE + path, query);
  }

  private Element requestUrl(VworkCredential credential, String url, String query) {
    Objects.requireNonNull(credential, "credential");
    URI uri = URI.create(url + "?api_key=" + encode(credential.value()) + query);
    Response response;
    try { response = transport.send(uri, Map.of("Accept-Encoding", "gzip", "Accept", "application/xml")); }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw unavailable(); }
    catch (Exception failure) { throw unavailable(); }
    if (response == null) throw unavailable();
    if (response.status() < 200 || response.status() >= 300) throw httpFailure(response);
    return document(response);
  }

  private static byte[] decoded(Response response) throws IOException {
      byte[] bytes = response.body();
      if (bytes == null || bytes.length > MAX_BYTES) throw new IOException("Response exceeds limit");
      String encoding = header(response.headers(), "Content-Encoding");
      if (encoding != null && !encoding.isBlank()) {
        if (!encoding.equalsIgnoreCase("gzip")) throw new IOException("Unsupported encoding");
        try (var input = new GZIPInputStream(new ByteArrayInputStream(bytes))) { bytes = input.readNBytes(MAX_BYTES + 1); }
        if (bytes.length > MAX_BYTES) throw new IOException("Response exceeds limit");
      }
      return bytes;
  }

  private static Element document(Response response) {
    try {
      byte[] bytes = decoded(response);
      var factory = DocumentBuilderFactory.newInstance();
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      factory.setXIncludeAware(false); factory.setExpandEntityReferences(false);
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      var parser = factory.newDocumentBuilder();
      parser.setErrorHandler(new DefaultHandler() {
        @Override public void error(SAXParseException error) throws SAXException { throw error; }
        @Override public void fatalError(SAXParseException error) throws SAXException { throw error; }
      });
      return parser.parse(new ByteArrayInputStream(bytes)).getDocumentElement();
    } catch (Exception failure) { throw rejected("body is not readable XML within the size limit"); }
  }

  private static Job parseJob(Element root) {
    if (root == null || !"job".equals(root.getTagName())) throw rejected("job element missing");
    String id = child(root, "id"), rawStatus = child(root, "status");
    if (id == null || !id.matches("[0-9]{1,32}") || rawStatus == null) throw rejected("job id or status");
    Status status;
    try { status = Status.valueOf(rawStatus.toUpperCase(Locale.ROOT)); }
    catch (IllegalArgumentException invalid) { throw rejected("unknown job status"); }
    Instant planned = time(child(root, "planned_start_at"));
    // The documented free-text template_name is not proof of a stable template ID.
    return new Job(id, child(root, "third_party_id"), null, child(root, "template_name"), status,
        child(root, "worker_name"), planned, completedAt(root), groupIds(child(root, "group_ids")), notes(root),
        limited(child(root, "customer_name"), 500), limited(child(root, "description"), 2000), workSite(root),
        jobContact(root), child(root,"worker_id"));
  }

  private static String jobContact(Element root) {
    var lines = new LinkedHashSet<String>();
    for (var note : notes(root)) for (var line : note.lines().toList())
      if (line.startsWith("Contact: ") || line.startsWith("Phone: ") || line.startsWith("Email: ")) lines.add(line);
    return lines.isEmpty() ? limited(child(root,"contact_name"),500) : limited(String.join(" · ",lines),2000);
  }

  private static String workSite(Element root) {
    var steps = element(root, "steps");
    String first = null;
    if (steps != null) for (var step : elements(steps, "step")) {
      var location = element(step, "location");
      var address = location == null ? null : child(location, "formatted_address");
      if (address == null || address.isBlank()) continue;
      if ("Arrived on Site".equalsIgnoreCase(child(step,"name"))) return limited(address, 2000);
      if (first == null) first = limited(address, 2000);
    }
    if (first != null) return first;
    for (var note : notes(root)) for (var line : note.lines().toList()) {
      if (line.startsWith("Site address: ") || line.startsWith("Site: ")) {
        String address = line.substring(line.indexOf(':')+1).strip();
        if (!address.isEmpty()) return limited(address,2000);
      }
    }
    return null;
  }

  private static String limited(String value, int max) {
    return value == null || value.isBlank() ? null : value.length() > max ? value.substring(0, max) : value;
  }

  /**
   * Adds a note with the documented update call. The note array is the documented fragment; its `job` wrapper follows the
   * Update page examples and is unverified against a live account (docs/spikes/gl-vwork-job-notes.md).
   */
  @Override public void addNote(VworkCredential credential, String jobId, String body) {
    Objects.requireNonNull(credential, "credential");
    if (jobId == null || !jobId.matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid vWork job ID");
    String text = required(body, 1000, "note");
    var xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<job><notes type=\"array\"><note>");
    element(xml, "body", text);
    xml.append("</note></notes></job>");
    URI uri = URI.create(BASE + "/" + jobId + ".xml?api_key=" + encode(credential.value()));
    Response response;
    try {
      response = transport.send("PUT", uri, xml.toString().getBytes(StandardCharsets.UTF_8), Map.of("Accept-Encoding", "gzip",
          "Accept", "application/xml", "Content-Type", "application/xml; charset=utf-8"));
    }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw unavailable(); }
    catch (Exception failure) { throw unavailable(); }
    if (response == null) throw unavailable();
    if (response.status() < 200 || response.status() >= 300) throw httpFailure(response);
    if (!jobId.equals(parseJob(document(response)).id())) throw malformed();
  }

  /**
   * DEF-006: the documented job update (`PUT /v5/jobs/{id}.xml`, only the changed fields). planned_start_at is ISO 8601 with the
   * Pacific/Auckland offset and planned_duration is in seconds. No worker is sent, so assignment stays with the dispatcher
   * (docs/spikes/scheduling-vwork-planned-start.md; unverified against the account).
   */
  @Override public void updatePlannedTime(VworkCredential credential, String jobId, Instant plannedStart, long durationSeconds) {
    updatePeriod(credential, jobId, plannedStart, durationSeconds, null);
  }

  @Override public boolean workerInGroup(VworkCredential credential, String group, String worker) {
    return group.matches("[0-9]{1,32}") && members(credential, group).contains(worker);
  }

  private List<String> members(VworkCredential credential, String group) {
    var root = requestUrl(credential, HOST + "/groups/" + group + ".xml", "");
    if (!"group".equals(root.getTagName()) || !group.equals(child(root, "id"))) throw malformed();
    return Arrays.asList(Objects.toString(child(root, "user_ids"), "").split("\\s*,\\s*"));
  }

  /**
   * Documented users list. It has no active flag, so a user without the mobile app is treated as unable to be given work.
   * Paging is not documented for this call: read on only while a full page brings users not seen before.
   */
  @Override public List<Worker> workers(VworkCredential credential, Set<String> groupIds) {
    var members = new HashSet<String>();
    for (var group : new TreeSet<>(groupIds)) {
      if (!group.matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid group");
      members.addAll(members(credential, group));
    }
    var result = new ArrayList<Worker>();
    var seen = new HashSet<String>();
    for (int page = 1; page <= 100; page++) {
      Element root = requestUrl(credential, HOST + "/users.xml", "&page=" + page + "&per_page=" + PAGE_SIZE);
      if (!"users".equals(root.getTagName())) throw malformed();
      var rows = elements(root, "user");
      boolean fresh = false;
      for (var row : rows) {
        String id = child(row, "id"), name = child(row, "name");
        if (id == null || !id.matches("[1-9][0-9]{0,31}")) throw malformed();
        if (!seen.add(id)) continue;
        fresh = true;
        var permissions = element(row, "permissions");
        if (!members.contains(id) || (permissions != null && "none".equalsIgnoreCase(child(permissions, "mobile")))) continue;
        result.add(new Worker(id, name == null ? "Worker " + id : name.length() > 200 ? name.substring(0, 200) : name));
      }
      if (rows.size() != PAGE_SIZE || !fresh) {
        result.sort(Comparator.comparing((Worker worker) -> worker.name().toLowerCase(Locale.ROOT)).thenComparing(Worker::id));
        return List.copyOf(result);
      }
    }
    throw malformed();
  }

  @Override public void assignPeriod(VworkCredential credential, String jobId, Instant start, long seconds, String worker) {
    if (worker == null || !worker.matches("[1-9][0-9]{0,31}")) throw new IllegalArgumentException("Invalid worker");
    updatePeriod(credential, jobId, start, seconds, worker);
  }

  private void updatePeriod(VworkCredential credential, String jobId, Instant plannedStart, long durationSeconds, String worker) {
    Objects.requireNonNull(credential, "credential");
    if (jobId == null || !jobId.matches("[0-9]{1,32}")) throw new IllegalArgumentException("Invalid vWork job ID");
    if (plannedStart == null || durationSeconds <= 0 || durationSeconds > 366L * 24 * 3600)
      throw new IllegalArgumentException("Invalid planned time");
    URI uri = URI.create(BASE + "/" + jobId + ".xml?api_key=" + encode(credential.value()));
    Response response;
    try {
      response = transport.send("PUT", uri, plannedTimeXml(plannedStart, durationSeconds, worker).getBytes(StandardCharsets.UTF_8),
          Map.of("Accept-Encoding", "gzip", "Accept", "application/xml", "Content-Type", "application/xml; charset=utf-8"));
    }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw unavailable(); }
    catch (Exception failure) { throw unavailable(); }
    if (response == null) throw unavailable();
    if (response.status() < 200 || response.status() >= 300) throw httpFailure(response);
    var result = parseJob(document(response));
    if (!jobId.equals(result.id())) throw malformed();
    if (worker != null && (!worker.equals(result.workerId())
        || !plannedStart.truncatedTo(java.time.temporal.ChronoUnit.SECONDS).equals(result.plannedStart())))
      throw new VworkFailure("VWORK_WORKER_UNCONFIRMED", "Check the assigned worker and planned start in vWork.", 0, null);
  }

  static String plannedTimeXml(Instant plannedStart, long durationSeconds, String worker) {
    String start = plannedStart.atZone(ZoneId.of("Pacific/Auckland")).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        .toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    var xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<job>");
    if (worker != null) element(xml,"worker_id",worker);
    element(xml, "planned_start_at", start);
    element(xml, "planned_duration", Long.toString(durationSeconds));
    return xml.append("</job>").toString();
  }

  /** Documented as a time with an offset; GMT applies when none is given. */
  private static Instant time(String value) {
    if (value == null) return null;
    try {
      return value.endsWith("Z") || value.matches(".*[+-]\\d{2}(?::?\\d{2})?$")
          ? OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant()
          : LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(ZoneOffset.UTC);
    } catch (RuntimeException invalid) { throw rejected("date or time format"); }
  }

  private static Set<String> groupIds(String value) {
    if (value == null) return Set.of();
    var result = new HashSet<String>();
    for (String part : value.split(",")) {
      String id = part.strip();
      if (!id.matches("[0-9]{1,32}") || result.size() >= 50) throw rejected("group_ids format");
      result.add(id);
    }
    return result;
  }

  /** Note bodies only; the reference may be written in a note on jobs created by hand in vWork. */
  private static List<String> notes(Element root) {
    var container = element(root, "notes");
    if (container == null) return List.of();
    var result = new ArrayList<String>();
    for (var note : elements(container, "note")) {
      String body = child(note, "body");
      if (body != null) {
        if (body.length() > MAX_NOTES || result.size() >= 100) throw rejected("note too long or too many notes");
        result.add(body);
      }
    }
    return result;
  }

  /** The latest step completion. A job without completed steps has no completion time. */
  private static Instant completedAt(Element root) {
    var steps = element(root, "steps");
    if (steps == null) return null;
    Instant latest = null;
    for (var step : elements(steps, "step")) {
      Instant at = time(child(step, "completed_at"));
      if (at != null && (latest == null || at.isAfter(latest))) latest = at;
    }
    return latest;
  }

  private static Element element(Element parent, String name) {
    var found = elements(parent, name);
    if (found.size() > 1) throw rejected("repeated element " + name);
    return found.isEmpty() ? null : found.getFirst();
  }

  private static List<Element> elements(Element parent, String name) {
    var result = new ArrayList<Element>();
    var children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++)
      if (children.item(i) instanceof Element element && name.equals(element.getTagName())) result.add(element);
    return result;
  }

  private static String child(Element parent, String name) {
    String value = null; boolean found = false;
    var children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      if (children.item(i) instanceof Element element && name.equals(element.getTagName())) {
        if (found) throw rejected("repeated element " + name);
        found = true;
        value = element.getTextContent().strip();
      }
    }
    return value == null || value.isEmpty() ? null : value;
  }
  private static int attribute(Element root, String name) {
    try { return Integer.parseInt(root.getAttribute(name)); }
    catch (NumberFormatException invalid) { throw rejected("page attribute " + name); }
  }
  private VworkFailure httpFailure(Response response) {
    int status = response.status();
    String code = status == 401 || status == 403 ? "VWORK_KEY_REJECTED" : status == 404 ? "VWORK_JOB_NOT_FOUND"
        : status == 429 ? "VWORK_RATE_LIMITED" : "VWORK_PROVIDER_FAILED";
    return new VworkFailure(code, "vWork could not complete this request. Check the connection and retry.", status,
        retryAfter(header(response.headers(), "Retry-After")));
  }
  private Integer retryAfter(String value) {
    if (value == null) return null;
    try { return Math.max(0, Integer.parseInt(value.strip())); }
    catch (NumberFormatException invalid) {
      try {
        Duration duration = Duration.between(clock.instant(), ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
        return Math.toIntExact(Math.max(0, duration.getSeconds() + (duration.getNano() > 0 ? 1 : 0)));
      } catch (RuntimeException ignored) { return null; }
    }
  }
  private static String header(Map<String, String> headers, String name) {
    return headers.entrySet().stream().filter(entry -> name.equalsIgnoreCase(entry.getKey())).map(Map.Entry::getValue).findFirst().orElse(null);
  }
  private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"); }
  private static VworkFailure unavailable() { return new VworkFailure("VWORK_UNAVAILABLE", "vWork is unavailable. Retry later.", 0, null); }
  private static VworkFailure malformed() { return new VworkFailure("VWORK_PROVIDER_FAILED", "vWork returned an invalid response.", 0, null); }
  /** Says which check failed. The reason must never carry provider text, customer data or the key. */
  private static VworkFailure rejected(String reason) {
    log.warn("Rejected a vWork reply: {}", reason);
    return malformed();
  }
  private static String safeId(Element job) {
    var ids = elements(job, "id");
    String id = ids.isEmpty() ? "" : ids.getFirst().getTextContent().strip();
    return id.matches("[0-9]{1,32}") ? id : "unknown";
  }
}
