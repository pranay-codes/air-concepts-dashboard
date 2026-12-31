package com.airconcepts.dashboard.scheduling;

import com.airconcepts.dashboard.vwork.*;
import com.airconcepts.dashboard.vworkjobs.VworkJobRecorder;
import com.airconcepts.dashboard.workitems.operations.AutomaticVworkJob;
import com.airconcepts.dashboard.workitems.operations.CreateJobService;
import com.airconcepts.dashboard.workitems.operations.VworkJobDraftService;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import com.airconcepts.dashboard.xero.*;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FR-01: creates the one vWork job of a breakdown or maintenance booking, after the booking has been saved. It follows
 * {@link CreateJobService}: reserve, look the reference up in vWork, then create once. A failure is recorded on the booking
 * and never undoes the save; an unconfirmed create is settled by looking the job up, not by creating it again.
 */
@Service
public class ScheduledJobCreator {
  private static final Logger log = LoggerFactory.getLogger(ScheduledJobCreator.class);
  /** How long vWork is given to show a job whose creation was not confirmed. */
  static final Duration UNCONFIRMED = Duration.ofMinutes(2);
  static final Duration ABANDONED = Duration.ofMinutes(10);
  /** Nothing was created; the message code is shown on the booking. */
  private static final class Stopped extends RuntimeException {
    private final String code;
    Stopped(String code) { super(code, null, false, false); this.code = code; }
  }
  private final ScheduledJobRepository bookings;
  private final CreateJobService jobs;
  private final VworkConnectionService connections;
  private final VworkGroupsRepository groups;
  private final XeroConnectionService xero;
  private final XeroContactClient contacts;
  private final VworkJobRecorder recorder;
  private final ScheduleRequestHooks requests;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final VworkSiteAssets assets = new VworkSiteAssets();
  public ScheduledJobCreator(ScheduledJobRepository bookings, CreateJobService jobs, VworkConnectionService connections,
      VworkGroupsRepository groups, XeroConnectionService xero, XeroContactClient contacts, VworkJobRecorder recorder,
      ScheduleRequestHooks requests, TransactionTemplate tx, Clock clock) {
    this.bookings = bookings; this.jobs = jobs; this.connections = connections; this.groups = groups; this.xero = xero;
    this.contacts = contacts; this.recorder = recorder; this.requests = requests; this.tx = tx; this.clock = clock;
  }

  /** Makes one attempt unless the job exists or an attempt is still open. Never throws for a provider or configuration failure. */
  public void create(UUID booking) {
    var claimed = tx.execute(s -> bookings.claim(booking, clock.instant(), UNCONFIRMED, ABANDONED));
    if (claimed == null || claimed.isEmpty()) return;
    var claim = claimed.get();
    boolean sent = false;
    VworkConnectionService.Access access = null;
    try {
      if (!jobs.available()) throw new Stopped("VWORK_JOB_CREATION_UNAVAILABLE");
      access = connections.syncAccess();
      var client = access.provider();
      var found = client.findByReference(access.credential(), claim.reference());
      if (found == null || found.size() > 1) throw new Stopped("VWORK_SEARCH_UNAVAILABLE");
      VworkClient.Job job;
      if (!found.isEmpty()) {
        job = found.getFirst();
        // The reference is a readable request number, so a job this booking never sent is someone else's, not a lost response.
        if (!claim.sentBefore()) throw new Stopped("VWORK_REFERENCE_IN_USE");
        // An earlier attempt that vWork never confirmed. Its details were kept when it was sent.
      } else {
        var request = request(claim, access);
        tx.executeWithoutResult(s -> bookings.sending(claim));
        sent = true;
        try { job = client.create(access.credential(), request); }
        catch (VworkFailure failure) {
          // A refused request created nothing. A timeout or server error may still have.
          if (failure.upstreamStatus() < 400 || failure.upstreamStatus() >= 500 || failure.upstreamStatus() == 408) throw failure;
          sent = false;
          connections.recordRateLimit(access, failure);
          throw new Stopped(failure.upstreamStatus() == 429 ? "VWORK_UNAVAILABLE" : "VWORK_JOB_REJECTED");
        }
      }
      sent = true;
      confirm(claim, job);
    } catch (Stopped stopped) {
      fail(claim, stopped.code, sent);
    } catch (RuntimeException failure) {
      if (failure instanceof VworkFailure provider && access != null) connections.recordRateLimit(access, provider);
      else log.warn("vWork job for a booking not completed: {}", failure.getClass().getSimpleName());
      fail(claim, sent ? "VWORK_OUTCOME_UNKNOWN" : "VWORK_UNAVAILABLE", sent);
    }
  }

  /** Everything that can be checked or safely repeated before the job itself is created. */
  private VworkClient.NewJob request(ScheduledJobRepository.Claim claim, VworkConnectionService.Access access) {
    var client = access.provider();
    var credential = access.credential();
    if (claim.template() == null) throw new Stopped("VWORK_TEMPLATE_REQUIRED");
    if (!SiteAddress.valid(claim.siteAddress()) || blank(claim.phone()) || claim.contactId() == null) throw new Stopped("BOOKING_DETAILS_REQUIRED");
    var mapped = bookings.groups(claim.entityId());
    if (mapped.size() != 1) throw new Stopped("VWORK_GROUP_REQUIRED");
    var contact = contact(claim);
    try {
      if (client.templates(credential).stream().noneMatch(t -> claim.template().equals(t.id()))) throw new Stopped("VWORK_TEMPLATE_UNAVAILABLE");
      var steps = VworkJobSteps.match(client.templateSteps(credential, claim.template()));
      String customer = contact.name().strip();
      String person = first(claim.contactName(), VworkJobDraftService.person(contact), customer);
      var draft = new VworkClient.NewJob(claim.reference(), claim.template(), claim.issue().strip(), List.of(), customer, person,
          claim.phone().strip(), claim.siteAddress().strip(), null, claim.contactId().toString(), mapped.getFirst(),
          VworkJobDraftService.contactDetails(contact)).withSiteSteps(steps.found());
      String about = "Service request " + claim.requestReference();
      draft = AutomaticVworkJob.withNotes(draft, blank(claim.notes()) ? about : "Appointment notes: " + claim.notes().strip() + "\n\n" + about);
      var matches = client.customers(credential).stream().filter(c -> c.name().strip().equalsIgnoreCase(customer)).toList();
      if (matches.size() > 1) throw new Stopped("VWORK_CUSTOMER_MULTIPLE_MATCHES");
      String customerId;
      if (matches.isEmpty()) customerId = client.createCustomer(credential, draft).id();
      else {
        customerId = matches.getFirst().id();
        client.updateCustomer(credential, customerId, draft);
      }
      draft = draft.withCustomerThirdPartyId(customerId);
      return draft.withAssetId(assets.resolve(client, credential, draft.groupId(), customerId, draft.siteAddress(),
          () -> bookings.entityName(claim.entityId())));
    } catch (VworkSiteAssets.Disabled disabled) {
      throw new Stopped("VWORK_ASSET_DISABLED");
    }
  }

  /** The customer is the request's contact in this entity's own, current Xero organisation. */
  private XeroContactClient.Contact contact(ScheduledJobRepository.Claim claim) {
    try {
      var access = xero.systemAccess(claim.entityId());
      if (!access.tenantId().equals(claim.contactTenantId())) throw new Stopped("BOOKING_DETAILS_REQUIRED");
      XeroScopes.require(access.grantedScopes(), XeroScopes.CONTACTS_READ);
      return contacts.detail(access, claim.contactId());
    } catch (Stopped stopped) { throw stopped; }
    catch (RuntimeException unavailable) { throw new Stopped("XERO_CONTACT_UNAVAILABLE"); }
  }

  private void confirm(ScheduledJobRepository.Claim claim, VworkClient.Job job) {
    var owners = groups.owners();
    if (job == null || blank(job.id()) || !claim.reference().equals(job.reference()) || job.groupIds().isEmpty()
        || job.groupIds().stream().anyMatch(group -> !claim.entityId().equals(owners.get(group)))) throw new Stopped("VWORK_JOB_UNVERIFIED");
    tx.executeWithoutResult(s -> {
      recorder.record(claim.entityId(), job, clock.instant(), VworkJobSink.Source.SYNC);
      if (!bookings.succeeded(claim, job.id())) throw new Stopped("VWORK_JOB_UNVERIFIED");
      requests.changed(claim.requestId());
    });
  }

  private void fail(ScheduledJobRepository.Claim claim, String code, boolean unknown) {
    tx.executeWithoutResult(s -> {
      bookings.failed(claim.id(), code, unknown);
      requests.changed(claim.requestId());
    });
  }
  private static String first(String... values) {
    for (var value : values) if (!blank(value)) return value.strip();
    return null;
  }
  private static boolean blank(String value) { return value == null || value.isBlank(); }
}
