package com.airconcepts.dashboard.workitems.operations;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.vwork.VworkLiveClient;
import com.airconcepts.dashboard.vwork.VworkTemplatesRepository;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.sync.AfterSync;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * DEF-005: once a sync has seen a quote accepted, creates its vWork job automatically. Applies only to quotes linked to a service
 * request, uses the job type chosen when the visit was completed as "Quote needed" (else the entity's default template), and
 * copies the visit's findings and appointment notes. The system makes one attempt per quote: an item that already has a job
 * operation, or whose details are incomplete, is left for the manual Create vWork job action. A failure never fails the sync.
 */
@Service
@Order(0)
public class AutomaticVworkJob implements AfterSync {
  private static final Logger log = LoggerFactory.getLogger(AutomaticVworkJob.class);
  static final int MAX_PER_SYNC = 20;
  static final int MAX_NOTES = 2000;
  /** One candidate and the visit details that travel with it. */
  record Candidate(UUID itemId, int version, String requestReference, String requestContact, String requestPhone,
      String requestMobile, String requestSite, String issue, String chosenTemplate, String findings, String visitNotes) {}

  private final JdbcTemplate jdbc;
  private final VworkJobDraftService drafts;
  private final CreateJobService jobs;
  public AutomaticVworkJob(JdbcTemplate jdbc, VworkJobDraftService drafts, CreateJobService jobs) {
    this.jdbc = jdbc; this.drafts = drafts; this.jobs = jobs;
  }

  @Override public void synced(UUID entity) {
    var candidates = candidates(entity);
    if (candidates.isEmpty() || !jobs.available()) return;
    for (var candidate : candidates) {
      try {
        var request = request(entity, candidate);
        if (request.isEmpty()) {
          blocked(entity, candidate, com.airconcepts.dashboard.vwork.SiteAddress.valid(candidate.requestSite())
              ? VworkJobIssue.DETAILS_INCOMPLETE : VworkJobIssue.SITE_ADDRESS_INVALID);
          continue;
        }
        jobs.submitAutomatically(entity, candidate.itemId(), candidate.version(), request.get());
      } catch (ApiFailure failure) {
        var issue = switch (failure.code()) {
          case "VWORK_TEMPLATES_UNAVAILABLE" -> VworkJobIssue.TEMPLATE_UNAVAILABLE;
          case "SITE_ADDRESS_INVALID" -> VworkJobIssue.SITE_ADDRESS_INVALID;
          case "CREATE_JOB_INVALID", "VWORK_GROUP_REQUIRED", "VWORK_JOB_DETAILS_TOO_LONG" -> VworkJobIssue.DETAILS_INCOMPLETE;
          default -> null;
        };
        if (issue != null) blocked(entity, candidate, issue);
        log.warn("Automatic vWork job not created for work item {} ({}); left for the manual action", candidate.itemId(), failure.code());
      } catch (RuntimeException failure) {
        log.warn("Automatic vWork job not created for work item {}; left for the manual action", candidate.itemId());
      }
    }
  }

  private void blocked(UUID entity, Candidate candidate, VworkJobIssue issue) {
    VworkJobIssue.record(jdbc, entity, candidate.itemId(), issue);
    log.warn("Automatic vWork job blocked for work item {}: {}", candidate.itemId(), issue);
  }

  /** Accepted quotes on a service request with no job and no job operation yet, oldest first. DEF-097: a template chosen on the hand-made draft quote wins over the visit's. */
  List<Candidate> candidates(UUID entity) {
    return jdbc.query("""
        select w.id,w.version,sr.reference,sr.contact_name,sr.contact_phone,sr.contact_mobile,sr.site_address,sr.issue_description,
          coalesce(quote_choice.vwork_template_ref,visit.vwork_template_ref) vwork_template_ref,coalesce(visit.findings,'') findings,coalesce(visit.notes,'') visit_notes
        from public.work_items w
        join public.service_requests sr on sr.id=w.service_request_id and sr.entity_id=w.entity_id
        left join lateral (
          select s.vwork_template_ref,s.findings,s.notes from public.schedule_entries s
          where s.entity_id=w.entity_id and s.quote_item_id=w.id and s.status='QUOTED'
          order by (s.vwork_template_ref is null),s.updated_at desc,s.id limit 1
        ) visit on true
        left join lateral (
          select o.vwork_template_ref from public.service_request_quote_operations o
          where o.entity_id=w.entity_id and o.external_id=w.xero_quote_id and o.vwork_template_ref is not null
          order by o.updated_at desc limit 1
        ) quote_choice on true
        where w.entity_id=? and w.stage='TO_SCHEDULE' and w.vwork_job_id is null and w.xero_quote_status='ACCEPTED'
          and not exists(select 1 from public.external_operations op where op.entity_id=w.entity_id and op.work_item_id=w.id
            and op.kind='VWORK_CREATE_JOB')
        order by w.updated_at,w.id limit ?
        """, (r, n) -> new Candidate(r.getObject("id", UUID.class), r.getInt("version"), r.getString("reference"),
        r.getString("contact_name"), r.getString("contact_phone"), r.getString("contact_mobile"), r.getString("site_address"),
        r.getString("issue_description"), r.getString("vwork_template_ref"), r.getString("findings"),
        r.getString("visit_notes")), entity, MAX_PER_SYNC);
  }

  /** The job built from the quote, completed from the request and visit; empty when it cannot be created safely. */
  Optional<VworkClient.NewJob> request(UUID entity, Candidate candidate) {
    var draft = drafts.systemDraft(entity, candidate.itemId());
    var template = template(draft.templates(), candidate.chosenTemplate());
    if (template == null) return Optional.empty();
    var scope = draft.scope().stream().filter(line -> !blank(line.description()) && !blank(line.quantity())).toList();
    String description = scope.isEmpty() ? candidate.issue()
        : String.join("; ", scope.stream().map(VworkClient.ScopeLine::description).map(String::strip).toList());
    // DEF-005: a business contact often has no person and the request's contact name is optional, so the customer stands in.
    String person = first(draft.contactPerson(), candidate.requestContact(), draft.customer());
    String phone = first(draft.phone(), candidate.requestPhone(), candidate.requestMobile());
    // DEF-085: the service request owns the site address for automatic jobs.
    String site = candidate.requestSite() == null ? null : candidate.requestSite().strip();
    String reference = first(draft.quoteNumber(), draft.reference());
    if (blank(reference) || blank(draft.customer()) || blank(person) || blank(phone) || !com.airconcepts.dashboard.vwork.SiteAddress.valid(site) || blank(description))
      return Optional.empty();
    var request = new VworkClient.NewJob(reference, template, limit(description, 4000), scope, draft.customer(), person, phone, site,
        null, null, null, draft.contactDetails());
    return Optional.of(withNotes(request, notes(candidate)));
  }

  /** Preserve the visit's choice; the create service checks it still exists at the provider. */
  static String template(List<VworkTemplatesRepository.Template> assigned, String chosen) {
    if (chosen != null && !chosen.isBlank()) return chosen;
    return assigned.stream().filter(VworkTemplatesRepository.Template::isDefault).map(VworkTemplatesRepository.Template::templateRef)
        .findFirst().orElse(null);
  }

  static String notes(Candidate candidate) {
    var parts = new ArrayList<String>();
    if (!blank(candidate.findings())) parts.add("Visit findings: " + candidate.findings().strip());
    if (!blank(candidate.visitNotes())) parts.add("Appointment notes: " + candidate.visitNotes().strip());
    if (parts.isEmpty()) return null;
    return String.join("\n\n", parts) + "\n\nService request " + candidate.requestReference();
  }

  /** Fits the notes inside the job's note limits; a cut note points to the service request for the rest. */
  public static VworkClient.NewJob withNotes(VworkClient.NewJob request, String notes) {
    if (notes == null) return request;
    String marker = " … (continued on the service request in the dashboard)";
    String text = notes.length() <= MAX_NOTES ? notes : notes.substring(0, MAX_NOTES - marker.length()).strip() + marker;
    while (true) {
      var candidate = new VworkClient.NewJob(request.reference(), request.templateId(), request.description(), request.scope(),
          request.customer(), request.contactPerson(), request.phone(), request.siteAddress(), text, request.customerThirdPartyId(),
          request.groupId(), request.contactDetails());
      try { VworkLiveClient.notesText(candidate); return candidate; }
      catch (IllegalArgumentException tooLong) {
        int keep = text.length() - marker.length() - 200;
        if (keep <= 0) return request;
        text = text.substring(0, keep).strip() + marker;
      }
    }
  }

  private static String first(String... values) {
    for (var value : values) if (!blank(value)) return value.strip();
    return null;
  }
  private static String limit(String value, int max) { return value.length() <= max ? value : value.substring(0, max).strip(); }
  private static boolean blank(String value) { return value == null || value.isBlank(); }
}
