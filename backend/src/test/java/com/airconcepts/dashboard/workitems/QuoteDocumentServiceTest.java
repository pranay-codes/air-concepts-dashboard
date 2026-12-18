package com.airconcepts.dashboard.workitems;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.scheduling.QuotePreparationRepository;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermission;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.workitems.QuoteDocumentViews.*;
import com.airconcepts.dashboard.workitems.sync.QuoteMirrorService;
import com.airconcepts.dashboard.xero.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/** QV-03 and QV-04: reading a quote and writing a Draft back, scoped to its entity and Xero organisation. */
class QuoteDocumentServiceTest {
  final QuoteDocumentRepository records = mock(QuoteDocumentRepository.class);
  final ModulePermissionService permissions = mock(ModulePermissionService.class);
  final XeroConnectionService connections = mock(XeroConnectionService.class);
  final XeroQuoteClient quotes = mock(XeroQuoteClient.class);
  final XeroQuoteUpdateClient writer = mock(XeroQuoteUpdateClient.class);
  final XeroContactClient contacts = mock(XeroContactClient.class);
  final QuoteDocumentService service = new QuoteDocumentService(records, mock(QuotePreparationRepository.class),
      mock(EntityService.class), permissions, connections, quotes, writer, contacts, mock(QuoteMirrorService.class));

  final UUID entity = UUID.randomUUID(), id = UUID.randomUUID(), tenant = UUID.randomUUID(), quote = UUID.randomUUID(),
      line = UUID.randomUUID();
  final CurrentUser user = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);
  final Instant updated = Instant.parse("2026-12-01T00:00:00Z");

  XeroQuoteClient.Document document(XeroQuoteClient.Status status, String discount) {
    return new XeroQuoteClient.Document(new XeroQuoteClient.Quote(quote, "QU-1", "SR-1", status, null, "Customer",
        LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-15"), updated, BigDecimal.TEN, "NZD", "EXCLUSIVE", null,
        null), BigDecimal.TEN, BigDecimal.ONE, null, null, null, null,
        List.of(new XeroQuoteClient.DocumentLine(line, "Old", BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN, "OUTPUT2",
            "200", null, discount == null ? null : new BigDecimal(discount), null, null)));
  }

  QuoteDocumentSave save(UUID lineId, Instant revision) {
    return new QuoteDocumentSave(UUID.randomUUID(), revision.toString(), LocalDate.parse("2026-12-20"),
        List.of(new LineSave(lineId, " New text ", BigDecimal.ONE, BigDecimal.TEN)));
  }

  @BeforeEach void ready() {
    when(permissions.effective(eq(user), any())).thenReturn(ModulePermission.READ_WRITE);
    when(records.item(entity, id)).thenReturn(Optional.of(new QuoteDocumentRepository.Item(id, entity, quote, tenant,
        null, null, "Customer", "Sam", false)));
    when(connections.authorisedAccess(user, entity)).thenReturn(
        new TenantAccess(entity, tenant, UUID.randomUUID(), "t", Set.of(XeroScopes.INVOICES_WRITE)));
    when(quotes.document(any(), eq(quote))).thenReturn(document(XeroQuoteClient.Status.DRAFT, null));
  }

  private void refused(QuoteDocumentSave body, String message) {
    assertThatThrownBy(() -> service.save(user, entity, id, body)).hasMessageContaining(message);
    verifyNoInteractions(writer);
  }

  @Test void qv03_showsLinesAndOffersEditingForADraft() {
    var view = service.get(user, entity, id);
    assertThat(view.editable()).isTrue();
    assertThat(view.lines()).extracting(Line::description).containsExactly("Old");
    assertThat(view.revision()).isEqualTo(updated.toString());
  }

  @Test void qv03_aQuoteOfAnotherEntityIsUnavailableAndNeverRead() {
    var other = UUID.randomUUID();
    assertThatThrownBy(() -> service.get(user, other, id)).hasMessageContaining("unavailable");
    verifyNoInteractions(quotes);
  }

  @Test void qv04_quotesWriteAccessIsRequired() {
    doThrow(new AccessDeniedException("no")).when(permissions).require(user, "quotes", true);
    assertThatThrownBy(() -> service.save(user, entity, id, save(line, updated))).isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(writer, quotes);
  }

  @Test void qv04_anotherXeroOrganisationIsNeverWritten() {
    when(connections.authorisedAccess(user, entity)).thenReturn(
        new TenantAccess(entity, UUID.randomUUID(), UUID.randomUUID(), "t", Set.of(XeroScopes.INVOICES_WRITE)));
    refused(save(line, updated), "connection changed");
  }

  @Test void qv04_onlyDraftQuotesAreEdited() {
    when(quotes.document(any(), eq(quote))).thenReturn(document(XeroQuoteClient.Status.ACCEPTED, null));
    refused(save(line, updated), "Only draft quotes");
    assertThat(service.get(user, entity, id).editable()).isFalse();
  }

  @Test void qv04_discountedQuotesAreLeftToXero() {
    when(quotes.document(any(), eq(quote))).thenReturn(document(XeroQuoteClient.Status.DRAFT, "10"));
    refused(save(line, updated), "discounts");
  }

  @Test void qv04_aChangeMadeInXeroIsNotOverwritten() {
    refused(save(line, updated.minusSeconds(1)), "changed in Xero");
    refused(save(UUID.randomUUID(), updated), "changed in Xero");
  }

  @Test void qv04_keptLinesRetainTheirAccountingFields() {
    service.save(user, entity, id, save(line, updated));
    verify(writer).update(any(), any(), eq(LocalDate.parse("2026-12-20")), argThat(lines -> lines.getFirst()
        .description().equals("New text") && lines.getFirst().accountCode().equals("200")), any());
    verify(records).edited(any(), eq(UUID.fromString(user.subject())));
  }

  @Test void qv04_anUnconfirmedOutcomeSaysToCheckAndRecordsNoEdit() {
    doThrow(new ProviderFailure("XERO_UNAVAILABLE", "x", 0)).when(writer).update(any(), any(), any(), any(), any());
    assertThatThrownBy(() -> service.save(user, entity, id, save(line, updated))).hasMessageContaining("did not confirm");
    verify(writer, times(1)).update(any(), any(), any(), any(), any());
    verify(records, never()).edited(any(), any());
  }
}
