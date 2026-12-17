package com.airconcepts.dashboard.workitems.operations;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.vwork.*;
import com.airconcepts.dashboard.web.ApiFailure;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Job creation. Each external call happens outside the reservation/completion transactions. The live provider is
 * only used when VWORK_JOB_CREATION_ENABLED is set, which must stay off until vWork is verified on Test.
 */
@Service
public class CreateJobService {
  @io.swagger.v3.oas.annotations.media.Schema(name = "CreateJobResult", requiredProperties = {"operationId", "outcome"})
  public record Result(UUID operationId, OperationState.Result outcome) {}
  private final VworkJobReservation reservations;
  private final VworkOperationCompletion completion;
  private final OperationOutcomeService outcomes;
  private final VworkConnectionService connections;
  private final JdbcTemplate jdbc;
  private final VworkJobDraftContext contexts;
  private final boolean jobCreationEnabled;
  private final VworkSiteAssets assets = new VworkSiteAssets();
  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(CreateJobService.class);
  public CreateJobService(VworkJobReservation reservations, VworkOperationCompletion completion,
      OperationOutcomeService outcomes, VworkConnectionService connections, JdbcTemplate jdbc, VworkJobDraftContext contexts,
      @Value("${dashboard.vwork.job-creation-enabled:false}") boolean jobCreationEnabled) {
    this.reservations = reservations; this.completion = completion; this.outcomes = outcomes; this.connections = connections;
    this.jdbc = jdbc; this.contexts = contexts; this.jobCreationEnabled = jobCreationEnabled;
  }

  public Result submit(CurrentUser user, UUID entity, UUID item, int version, VworkClient.NewJob request) {
    return submitAttempt(user,entity,item,version,request,null);
  }
  public Result retry(CurrentUser user, UUID entity, UUID item, int version, VworkClient.NewJob request, UUID previous) {
    if (previous == null) throw new ApiFailure(HttpStatus.BAD_REQUEST,"OPERATION_INVALID","Choose an operation to retry.");
    return submitAttempt(user,entity,item,version,request,previous);
  }
  private Result submitAttempt(CurrentUser user, UUID entity, UUID item, int version, VworkClient.NewJob request, UUID previous) {
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    validate(request, version);
    var context = contexts.load(user, entity, item);
    String vworkReference = context == null || context.quoteNumber() == null || context.quoteNumber().isBlank()
        ? request.reference() : context.quoteNumber();
    request = request.withReference(vworkReference);
    return create(user, entity, item, version, request, previous);
  }

  /**
   * DEF-005: the system's single automatic attempt for an accepted quote. The caller supplies a draft built from authorised
   * Xero reads; every other check, the reservation and the duplicate lookup are the same as the manual action.
   */
  public Result submitAutomatically(UUID entity, UUID item, int version, VworkClient.NewJob request) {
    validate(request, version);
    return create(null, entity, item, version, request, null);
  }

  /** Whether job creation is allowed at all: the same switch the manual and automatic paths both enforce. */
  public boolean available() {
    try {
      var access = connections.syncAccess();
      return access.provider() instanceof MockVworkClient ? access.searchVerified() : jobCreationEnabled;
    } catch (RuntimeException unavailable) { return false; }
  }

  /** The user is null when the system acts. */
  private Result create(CurrentUser user, UUID entity, UUID item, int version, VworkClient.NewJob request, UUID previous) {
    var access = connections.syncAccess();
    boolean allowed = access.provider() instanceof MockVworkClient ? access.searchVerified() : jobCreationEnabled;
    if (!allowed)
      throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_CAPABILITY_UNVERIFIED", "Job creation is unavailable until vWork templates are verified.");
    // The Xero contact comes from the stored work item, never from the browser.
    request = request.withCustomerThirdPartyId(xeroContact(entity, item));
    var groups = jdbc.query("select group_id from public.vwork_entity_groups where entity_id=? order by group_id",
        (row, index) -> row.getString(1), entity);
    if (groups.size() != 1) throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_GROUP_REQUIRED", "Ask a Director to map exactly one vWork group to this entity.");
    request = request.withGroupId(groups.getFirst());
    String selectedTemplate = request.templateId();
    java.util.List<VworkClient.Template> available;
    try { available = access.provider().templates(access.credential()); }
    catch (VworkFailure failure) {
      connections.recordRateLimit(access, failure);
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_TEMPLATES_UNAVAILABLE", "vWork templates could not be read. Try again later.");
    }
    if (!selectedTemplate.matches("[0-9]{1,32}") || available.stream().noneMatch(template -> selectedTemplate.equals(template.id())))
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "CREATE_JOB_INVALID", "Choose an available vWork template.");
    VworkJobSteps.Match steps;
    try { steps = VworkJobSteps.match(access.provider().templateSteps(access.credential(), selectedTemplate)); }
    catch (VworkFailure failure) {
      connections.recordRateLimit(access, failure);
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_TEMPLATES_UNAVAILABLE", "vWork templates could not be read. Try again later.");
    }
    request = request.withSiteSteps(steps.found());
    sameConnection(access);
    var operation = reservations.reserveGroup(user, entity, item, version, access.revision(), request.groupId(),
        request.reference(), fingerprint(request), previous).id();

    VworkClient.Job existing = null;
    try {
      var current = sameConnection(access);
      var found = current.provider().findByReference(current.credential(), request.reference());
      sameConnection(access);
      if (found == null || found.size() > 1) throw new IllegalStateException("Ambiguous lookup");
      if (!found.isEmpty()) existing = found.getFirst();
    } catch (RuntimeException failure) {
      outcomes.markFailed(entity, item, operation, OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE, null);
      throw unavailable();
    }
    if (existing != null) {
      try {
        completion.complete(entity, item, operation, access.revision(), existing, OperationState.Result.LINKED_EXISTING);
      } catch (RuntimeException failure) {
        outcomes.markFailed(entity, item, operation, OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE, null);
        throw unavailable();
      }
      VworkJobIssue.record(jdbc, entity, item, null);
      return new Result(operation, OperationState.Result.LINKED_EXISTING);
    }

    VworkConnectionService.Access current;
    try { current = sameConnection(access); }
    catch (RuntimeException failure) {
      outcomes.markFailed(entity, item, operation, OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE, null);
      throw unavailable();
    }
    java.util.List<VworkClient.Customer> matches;
    try {
      var customers = current.provider().customers(current.credential());
      sameConnection(access);
      String name = request.customer().strip();
      matches = customers.stream().filter(customer -> customer.name().strip().equalsIgnoreCase(name)).toList();
    } catch (RuntimeException failure) {
      if (failure instanceof VworkFailure provider) connections.recordRateLimit(access, provider);
      outcomes.markFailed(entity, item, operation, OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE, null);
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_CUSTOMER_LOOKUP_FAILED", "vWork customers could not be checked. Try again later.");
    }
    if (matches.size() > 1) {
      outcomes.markFailed(entity, item, operation, OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE, null);
      throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_CUSTOMER_MULTIPLE_MATCHES", "Multiple vWork customers have this name. Review them before creating the job.");
    }
    // Nothing has created a job yet, and customer and site asset are both found again by search, so a retry is safe.
    VworkClient.Customer customer;
    try {
      customer = matches.isEmpty() && request.contactDetails() != null
          ? current.provider().createCustomer(current.credential(), request)
          : matches.isEmpty()
          ? current.provider().createCustomer(current.credential(), request.customer(), request.customerThirdPartyId(),
              request.contactPerson(), request.phone(), request.siteAddress())
          : matches.getFirst();
      sameConnection(access);
      if (!matches.isEmpty() && request.contactDetails() != null) {
        current.provider().updateCustomer(current.credential(), customer.id(), request);
        sameConnection(access);
      }
    } catch (RuntimeException failure) {
      notCreated(access, entity, item, operation, failure);
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_CUSTOMER_FAILED",
          "The vWork customer could not be saved, so no job was created. Retry from the job.");
    }
    try {
      request = request.withCustomerThirdPartyId(customer.id());
      request = request.withAssetId(assets.resolve(current.provider(), current.credential(), request.groupId(), customer.id(),
          request.siteAddress(), () -> entityName(entity)));
      sameConnection(access);
    } catch (RuntimeException failure) {
      notCreated(access, entity, item, operation, failure);
      VworkJobIssue.record(jdbc, entity, item, VworkJobIssue.ASSET_FAILED);
      log.warn("vWork job not created for work item {}: the site asset could not be resolved", item);
      if (failure instanceof VworkSiteAssets.Disabled)
        throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_ASSET_DISABLED", failure.getMessage());
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_ASSET_FAILED",
          "The vWork site asset could not be checked or created, so no job was created. Retry from the job.");
    }
    try {
      var created = current.provider().create(current.credential(), request);
      sameConnection(access);
      completion.complete(entity, item, operation, access.revision(), created, OperationState.Result.CREATED);
    } catch (RuntimeException failure) {
      if (failure instanceof VworkFailure provider) connections.recordRateLimit(access, provider);
      // A request or local confirmation may have succeeded despite an error: never retry automatically.
      outcomes.markUnknown(entity, item, operation);
      String message = failure instanceof VworkFailure provider && provider.upstreamStatus() >= 400 && provider.upstreamStatus() <= 599
          ? "vWork returned HTTP " + provider.upstreamStatus() + ". The job outcome needs review before retrying."
          : "The job outcome needs review before retrying.";
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "EXTERNAL_OUTCOME_UNKNOWN", message);
    }
    if (!steps.missing().isEmpty())
      log.warn("vWork job created for work item {} but template {} has no step named {}", item, selectedTemplate, steps.missing());
    VworkJobIssue.record(jdbc, entity, item, steps.missing().isEmpty() ? null : VworkJobIssue.STEP_ADDRESSES_NOT_SET);
    return new Result(operation, OperationState.Result.CREATED);
  }

  private void notCreated(VworkConnectionService.Access access, UUID entity, UUID item, UUID operation, RuntimeException failure) {
    boolean limited = failure instanceof VworkFailure provider && provider.upstreamStatus() == 429;
    if (failure instanceof VworkFailure provider) connections.recordRateLimit(access, provider);
    outcomes.markFailed(entity, item, operation, limited ? OperationOutcomeService.FailureCode.PROVIDER_RATE_LIMITED
        : OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE, limited ? 429 : null);
  }

  private String entityName(UUID entity) {
    var names = jdbc.query("select display_name from public.entities where id=?", (row, index) -> row.getString(1), entity);
    return names.isEmpty() ? entity.toString() : names.getFirst();
  }

  private String xeroContact(UUID entity, UUID item) {
    var contacts = jdbc.query("select xero_contact_id from public.work_items where entity_id=? and id=?",
        (row, index) -> row.getObject("xero_contact_id", UUID.class), entity, item);
    var contact = contacts.isEmpty() ? null : contacts.getFirst();
    return contact == null ? null : contact.toString();
  }

  private VworkConnectionService.Access sameConnection(VworkConnectionService.Access expected) {
    var actual = connections.systemAccess();
    if (actual == null || !expected.revision().equals(actual.revision()) || expected.provider() != actual.provider())
      throw new ApiFailure(HttpStatus.CONFLICT, "VWORK_CONNECTION_CHANGED", "The vWork connection changed. Retry the request.");
    return actual;
  }
  private static void validate(VworkClient.NewJob request, int version) {
    if (request == null || version < 0 || !validIdentifier(request.reference(), 255)
        || !validIdentifier(request.templateId(), 120)
        || !valid(request.description(), 4000) || !valid(request.customer(), 500) || !valid(request.contactPerson(), 500)
        || !valid(request.phone(), 40) || !valid(request.siteAddress(), 2000)
        || (request.notes() != null && request.notes().length() > 2000)
        || request.scope().size() > 200
        || request.scope().stream().anyMatch(line -> line == null || !valid(line.description(), 4000) || !valid(line.quantity(), 80)))
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "CREATE_JOB_INVALID", "Complete the required job details.");
    if (!SiteAddress.valid(request.siteAddress()))
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "SITE_ADDRESS_INVALID", SiteAddress.INVALID);
    if (request.contactDetails() != null) {
      var details=request.contactDetails();
      var values=new String[] {details.firstName(),details.lastName(),details.email(),details.mobile(),details.fax(),details.billingAddress(),details.deliveryAddress(),details.additionalDetails()};
      var limits=new int[] {500,500,1000,40,40,2000,2000,5000};
      for (int i=0;i<values.length;i++) if (values[i] != null && (values[i].length() > limits[i]
          || values[i].chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')))
        throw new ApiFailure(HttpStatus.BAD_REQUEST,"CREATE_JOB_INVALID","Check the contact details.");
    }
    try { VworkLiveClient.notesText(request); }
    catch (IllegalArgumentException invalid) {
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "VWORK_JOB_DETAILS_TOO_LONG", "The combined job description and notes are too long.");
    }
  }
  private static boolean valid(String value, int max) {
    return value != null && !value.isBlank() && value.length() <= max && value.chars().noneMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t');
  }
  private static boolean validIdentifier(String value, int max) {
    return valid(value, max) && value.equals(value.strip()) && value.chars().noneMatch(Character::isISOControl);
  }
  private static String fingerprint(VworkClient.NewJob request) {
    try {
      var digest = MessageDigest.getInstance("SHA-256");
      part(digest, request.reference()); part(digest, request.templateId()); part(digest, request.description());
      part(digest, request.customer()); part(digest, request.contactPerson()); part(digest, request.phone());
      part(digest, request.siteAddress()); part(digest, request.notes() == null ? "" : request.notes());
      part(digest, request.customerThirdPartyId() == null ? "" : request.customerThirdPartyId());
      part(digest, request.groupId() == null ? "" : request.groupId());
      if (request.contactDetails() != null) {
        var details = request.contactDetails();
        for (var value : new String[] {details.firstName(),details.lastName(),details.email(),details.mobile(),details.fax(),
            details.billingAddress(),details.deliveryAddress(),details.additionalDetails()}) part(digest, value == null ? "" : value);
      }
      digest.update(ByteBuffer.allocate(4).putInt(request.scope().size()).array());
      for (var line : request.scope()) { part(digest, line.description()); part(digest, line.quantity()); }
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable", impossible); }
  }
  private static void part(MessageDigest digest, String value) {
    var bytes = value.getBytes(StandardCharsets.UTF_8);
    digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
  }
  private static ApiFailure unavailable() { return new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_SEARCH_UNAVAILABLE", "The vWork job could not be checked. Review before retrying."); }
}
