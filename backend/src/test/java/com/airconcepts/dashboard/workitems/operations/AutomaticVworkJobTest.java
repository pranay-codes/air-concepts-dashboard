package com.airconcepts.dashboard.workitems.operations;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.vwork.VworkJobSteps;
import com.airconcepts.dashboard.vwork.VworkTemplatesRepository.Template;
import com.airconcepts.dashboard.web.ApiFailure;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

/** DEF-005: after a sync, an accepted quote on a service request gets its vWork job automatically, once. */
class AutomaticVworkJobTest {
  final VworkJobDraftService drafts = mock(VworkJobDraftService.class);
  final CreateJobService jobs = mock(CreateJobService.class);
  final UUID entity = UUID.randomUUID(), item = UUID.randomUUID(), second = UUID.randomUUID();
  final List<Template> templates = List.of(new Template("101", true), new Template("202", false));
  List<AutomaticVworkJob.Candidate> found = List.of();
  final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  final AutomaticVworkJob automatic = new AutomaticVworkJob(jdbc, drafts, jobs) {
    @Override List<AutomaticVworkJob.Candidate> candidates(UUID entity) { return found; }
  };

  AutomaticVworkJob.Candidate candidate(UUID id, String chosen, String findings, String notes) {
    return new AutomaticVworkJob.Candidate(id, 3, "SR-0042", "Mary Munn", "02 9176665", "", "1 Request Street", "Outside unit noisy",
        chosen, findings, notes);
  }
  VworkJobDraftService.Draft draft(UUID id, String person, String phone) {
    return new VworkJobDraftService.Draft(entity, id, 3, "QU-0040", "QU-0040", "Basket Case", person, phone, null,
        List.of(new VworkClient.ScopeLine("Replace outdoor fan motor", "1"), new VworkClient.ScopeLine("", "1")),
        templates, "101", Set.of());
  }
  VworkClient.NewJob submitted() {
    var captor = ArgumentCaptor.forClass(VworkClient.NewJob.class);
    verify(jobs).submitAutomatically(eq(entity), eq(item), eq(3), captor.capture());
    return captor.getValue();
  }

  @Test void def005_theJobIsCreatedFromTheQuoteWithTheChosenTemplateAndTheVisitNotes() {
    found = List.of(candidate(item, "202", "Outside unit motor isn't working", "Gate code 1234"));
    when(jobs.available()).thenReturn(true);
    when(drafts.systemDraft(entity, item)).thenReturn(draft(item, null, null));
    automatic.synced(entity);
    var job = submitted();
    assertThat(job.templateId()).isEqualTo("202");
    assertThat(job.reference()).isEqualTo("QU-0040");
    assertThat(job.customer()).isEqualTo("Basket Case");
    assertThat(job.description()).isEqualTo("Replace outdoor fan motor");
    assertThat(job.scope()).extracting(VworkClient.ScopeLine::description).containsExactly("Replace outdoor fan motor");
    // Missing quote contact details come from the request, which also owns the site address (DEF-085).
    assertThat(job.contactPerson()).isEqualTo("Mary Munn");
    assertThat(job.phone()).isEqualTo("02 9176665");
    assertThat(job.siteAddress()).isEqualTo("1 Request Street");
    assertThat(job.notes()).contains("Visit findings: Outside unit motor isn't working").contains("Appointment notes: Gate code 1234")
        .contains("SR-0042");
  }

  @Test void def005_withoutAChosenTypeTheEntityDefaultTemplateIsUsed() {
    found = List.of(candidate(item, null, "", ""));
    when(jobs.available()).thenReturn(true);
    when(drafts.systemDraft(entity, item)).thenReturn(draft(item, "Mary", "021"));
    automatic.synced(entity);
    assertThat(submitted().templateId()).isEqualTo("101");
    assertThat(submitted().notes()).isNull();
  }

  @Test void def005_templateChoice() {
    assertThat(AutomaticVworkJob.template(templates, "202")).isEqualTo("202");
    // A chosen provider template is preserved even without an entity assignment.
    assertThat(AutomaticVworkJob.template(templates, "999")).isEqualTo("999");
    assertThat(AutomaticVworkJob.template(templates, null)).isEqualTo("101");
    assertThat(AutomaticVworkJob.template(List.of(new Template("202", false)), null)).isNull();
  }

  @Test void def005_aSelectedProviderTemplateDoesNotRequireAnEntityAssignment() {
    found = List.of(candidate(item, "303", "Motor failed", "Use side gate"));
    when(jobs.available()).thenReturn(true);
    when(drafts.systemDraft(entity, item)).thenReturn(draft(item, "Mary", "021"));
    automatic.synced(entity);
    assertThat(submitted().templateId()).isEqualTo("303");
  }

  @Test void def005_withNoTemplateTheItemIsLeftForTheManualAction() {
    found = List.of(candidate(item, null, "", ""));
    when(jobs.available()).thenReturn(true);
    when(drafts.systemDraft(entity, item)).thenReturn(new VworkJobDraftService.Draft(entity, item, 3, "QU-0040", "QU-0040",
        "Basket Case", "Mary", "021", "1 Other Street", List.of(), List.of(new Template("202", false)), null, Set.of()));
    automatic.synced(entity);
    verify(jobs, never()).submitAutomatically(any(), any(), anyInt(), any());
  }

  @Test void def005_incompleteDetailsLeaveTheItemForTheManualAction() {
    var noPhone = new AutomaticVworkJob.Candidate(item, 3, "SR-0042", "Mary", "", "", "1 Request Street", "Issue", null, "", "");
    found = List.of(noPhone);
    when(jobs.available()).thenReturn(true);
    when(drafts.systemDraft(entity, item)).thenReturn(draft(item, null, null));
    automatic.synced(entity);
    verify(jobs, never()).submitAutomatically(any(), any(), anyInt(), any());
  }

  /** DEF-005: a business contact on Xero often has no person, and the request's contact name is optional. */
  @Test void def005_withoutAContactNameTheCustomerIsTheContactPerson() {
    found = List.of(new AutomaticVworkJob.Candidate(item, 3, "SR-0042", "", "", "0210000000", "1 Request Street", "Issue", "202", "", ""));
    when(jobs.available()).thenReturn(true);
    when(drafts.systemDraft(entity, item)).thenReturn(draft(item, null, null));
    automatic.synced(entity);
    var job = submitted();
    assertThat(job.contactPerson()).isEqualTo("Basket Case");
    assertThat(job.phone()).isEqualTo("0210000000");
  }

  @Test void def005_nothingIsReadOrCreatedWhenJobCreationIsUnavailable() {
    found = List.of(candidate(item, "202", "", ""));
    when(jobs.available()).thenReturn(false);
    automatic.synced(entity);
    verifyNoInteractions(drafts);
    verify(jobs, never()).submitAutomatically(any(), any(), anyInt(), any());
  }

  @Test void def005_oneFailureNeverStopsTheOthersOrTheSync() {
    found = List.of(candidate(item, "202", "", ""), candidate(second, "202", "", ""));
    when(jobs.available()).thenReturn(true);
    when(drafts.systemDraft(entity, item)).thenThrow(new ApiFailure(HttpStatus.CONFLICT, "STAGE_ACTION_NOT_ALLOWED", "changed"));
    when(drafts.systemDraft(entity, second)).thenReturn(draft(second, "Mary", "021"));
    when(jobs.submitAutomatically(eq(entity), eq(second), anyInt(), any()))
        .thenThrow(new ApiFailure(HttpStatus.BAD_GATEWAY, "EXTERNAL_OUTCOME_UNKNOWN", "unknown"));
    assertThatCode(() -> automatic.synced(entity)).doesNotThrowAnyException();
    verify(jobs).submitAutomatically(eq(entity), eq(second), eq(3), any());
  }

  private void verifyIssue(VworkJobIssue issue) {
    verify(jdbc).update(anyString(), eq(issue.name()), eq(entity), eq(item));
  }

  @Test void def085_theRequestAddressBeatsTheXeroStreetAddress() {
    found = List.of(candidate(item, "202", "", ""));
    when(jobs.available()).thenReturn(true);
    when(drafts.systemDraft(entity, item)).thenReturn(new VworkJobDraftService.Draft(entity, item, 3, "QU-0040", "QU-0040",
        "Basket Case", "Mary", "021", "9 Billing Road", List.of(), templates, "101", Set.of()));
    automatic.synced(entity);
    assertThat(submitted().siteAddress()).isEqualTo("1 Request Street");
  }

  @Test void def085_aMissingOrPostalSiteAddressBlocksTheJobAndFlagsTheItem() {
    for (String site : new String[] {"", "PO Box 12, Auckland"}) {
      clearInvocations(jdbc);
      found = List.of(new AutomaticVworkJob.Candidate(item, 3, "SR-0042", "Mary", "021", "", site, "Issue", "202", "", ""));
      when(jobs.available()).thenReturn(true);
      when(drafts.systemDraft(entity, item)).thenReturn(draft(item, "Mary", "021"));
      automatic.synced(entity);
      verifyIssue(VworkJobIssue.SITE_ADDRESS_INVALID);
    }
    verify(jobs, never()).submitAutomatically(any(), any(), anyInt(), any());
  }

  @Test void def085_anUnreadableTemplateIsFlagged() {
    found = List.of(candidate(item, "202", "", ""));
    when(jobs.available()).thenReturn(true);
    when(drafts.systemDraft(entity, item)).thenReturn(draft(item, "Mary", "021"));
    when(jobs.submitAutomatically(any(), any(), anyInt(), any()))
        .thenThrow(new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_TEMPLATES_UNAVAILABLE", "unavailable"));
    automatic.synced(entity);
    verifyIssue(VworkJobIssue.TEMPLATE_UNAVAILABLE);
  }

  @Test void def005_longNotesAreCutToTheJobLimitAndPointToTheRequest() {
    var base = new VworkClient.NewJob("QU-1", "101", "Job", List.of(), "Customer", "Person", "021", "Site", null, null, null, null);
    var notes = AutomaticVworkJob.notes(candidate(item, null, "F".repeat(4000), "N".repeat(4000)));
    var job = AutomaticVworkJob.withNotes(base, notes);
    assertThat(job.notes()).hasSizeLessThanOrEqualTo(AutomaticVworkJob.MAX_NOTES).endsWith("(continued on the service request in the dashboard)");
    assertThat(AutomaticVworkJob.withNotes(base, null).notes()).isNull();
    var placed = AutomaticVworkJob.withNotes(base.withAssetId("7").withSiteSteps(VworkJobSteps.REQUIRED), "Gate code 1");
    assertThat(placed.assetId()).isEqualTo("7");
    assertThat(placed.siteSteps()).isEqualTo(VworkJobSteps.REQUIRED);
  }
}
