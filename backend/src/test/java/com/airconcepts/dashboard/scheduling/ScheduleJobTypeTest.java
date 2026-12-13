package com.airconcepts.dashboard.scheduling;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.vwork.VworkTemplatesRepository.Template;
import com.airconcepts.dashboard.vworkjobs.ExternalLinks;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** DEF-005: the vWork job type chosen at "Quote needed"; DEF-004: Standard Users get no Xero quote link. */
class ScheduleJobTypeTest {
  static final Instant NOW = Instant.parse("2026-12-13T00:00:00Z");
  final ScheduleRepository repo = mock(ScheduleRepository.class);
  final EntityService entities = mock(EntityService.class);
  final ScheduleService service = new ScheduleService(repo, entities, Clock.fixed(NOW, ZoneOffset.UTC), mock(ScheduleRequestHooks.class));
  final UUID entity = UUID.randomUUID(), id = UUID.randomUUID(), request = UUID.randomUUID(), worker = UUID.randomUUID();
  final CurrentUser director = new CurrentUser(UUID.randomUUID().toString(), Role.DIRECTOR);

  @BeforeEach void setUp() {
    when(entities.get(any(), eq(entity))).thenReturn(new Entity(entity, "Services"));
    when(repo.connected(entity)).thenReturn(true);
    when(repo.templates(entity)).thenReturn(List.of(new Template("101", true), new Template("202", false)));
    var entry = entry(null);
    when(repo.find(id)).thenReturn(Optional.of(entry));
    when(repo.workflow(eq(id), any(), any(), anyInt())).thenReturn(entry);
  }

  ScheduleEntry entry(UUID xeroQuote) {
    return new ScheduleEntry(id, entity, "Services", "QUOTING", null, null, "Customer", "021", "Auckland", "Visit", "",
        NOW.minusSeconds(7200), NOW.minusSeconds(3600), List.of(worker), worker, "SCHEDULED", null, null, null, null, null, 0, "QU-0040",
        xeroQuote, null, null, null, request, "SR-0001", null, "", false);
  }

  @Test void def005_quoteNeededStoresTheChosenJobType() {
    service.complete(director, id, 0, "QUOTE_NEEDED", "Motor failed", false, "202");
    verify(repo).assessment(id, "QUOTE_NEEDED", "Motor failed", false, "202");
    verify(repo).workflow(id, "AWAITING_QUOTE", null, 0);
  }

  @Test void def005_aJobTypeIsOnlyAcceptedWithQuoteNeeded() {
    assertThatThrownBy(() -> service.complete(director, id, 0, "RESOLVED_ON_SITE", "Reset", false, "202"))
        .hasMessageContaining("only when a quote is needed");
    verify(repo, never()).workflow(any(), any(), any(), anyInt());
  }

  @Test void def005_anInvalidTemplateIdentifierIsRejected() {
    assertThatThrownBy(() -> service.complete(director, id, 0, "QUOTE_NEEDED", "Motor failed", false, "not-a-template"))
        .hasMessageContaining("available vWork job type");
    verify(repo, never()).assessment(any(), any(), any(), anyBoolean(), any());
    verify(repo, never()).workflow(any(), any(), any(), anyInt());
  }

  @Test void def005_withoutAJobTypeTheVisitCompletesAsBefore() {
    service.complete(director, id, 0, "QUOTE_NEEDED", "Motor failed", false, " ");
    verify(repo).assessment(id, "QUOTE_NEEDED", "Motor failed", false);
  }

  @Test void def005_providerFailureDoesNotPretendTheTemplateListIsAvailable() {
    var listed = service.vworkTemplates(director, entity,
        () -> List.of(new VworkClient.Template("101", "Install"), new VworkClient.Template("303", "Other entity")));
    assertThat(listed).containsExactly(new ScheduleVworkTemplate("101", "Install", true), new ScheduleVworkTemplate("303", "Other entity", false));
    assertThatThrownBy(() -> service.vworkTemplates(director, entity, () -> { throw new IllegalStateException("vWork down"); }))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test void def005_allProviderTemplatesAreOfferedToAnAuthorisedStandardUser() {
    var standard = new CurrentUser(worker.toString(), Role.STANDARD_USER);
    var listed = service.vworkTemplates(standard, entity,
        () -> List.of(new VworkClient.Template("101", "Install"), new VworkClient.Template("303", "Repair")));
    assertThat(listed).containsExactly(new ScheduleVworkTemplate("101", "Install", true),
        new ScheduleVworkTemplate("303", "Repair", false));
  }

  @Test void def005_templatesForAnEntityTheUserCannotAccessAreRefused() {
    var hidden = UUID.randomUUID();
    when(entities.get(any(), eq(hidden))).thenThrow(new org.springframework.security.access.AccessDeniedException("no"));
    assertThatThrownBy(() -> service.vworkTemplates(director, hidden, List::of)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    verify(repo, never()).templates(hidden);
  }

  @Test void def004_aStandardUserIsNotGivenTheXeroQuoteIdOrLink() {
    var quote = UUID.randomUUID();
    var entry = entry(quote);
    assertThat(entry.forRole(Role.STANDARD_USER).xeroQuoteId()).isNull();
    assertThat(entry.forRole(Role.STANDARD_USER).quoteNumber()).isEqualTo("QU-0040");
    assertThat(entry.forRole(Role.FINANCIAL_ADMIN).xeroQuoteId()).isEqualTo(quote);
    assertThat(entry.forRole(Role.DIRECTOR).xeroQuoteId()).isEqualTo(quote);
    var links = ExternalLinks.withoutVwork();
    assertThat(links.xeroQuote(quote, Role.STANDARD_USER)).isNull();
    assertThat(links.xeroQuote(quote, Role.FINANCIAL_ADMIN)).isEqualTo("https://go.xero.com/app/quotes/view/" + quote);
    assertThat(links.xeroQuote(quote, Role.DIRECTOR)).isEqualTo("https://go.xero.com/app/quotes/view/" + quote);
  }
}
