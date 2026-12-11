package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.scheduling.ScheduleContactRepository;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.xero.*;
import java.time.*;
import java.util.*;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** SR-FR-27, SR-INT-05, AC-SR-12: Xero contact creation is on demand, checked first and never blindly repeated. */
class ServiceRequestContactServiceTest {
  static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");
  final ServiceRequestRepository repo = mock(ServiceRequestRepository.class);
  final ServiceRequestOperationRepository operations = mock(ServiceRequestOperationRepository.class);
  final EntityService entities = mock(EntityService.class);
  final XeroConnectionService connections = mock(XeroConnectionService.class);
  final XeroContactClient contacts = mock(XeroContactClient.class);
  final XeroContactWriteClient writer = mock(XeroContactWriteClient.class);
  final ScheduleContactRepository cache = mock(ScheduleContactRepository.class);
  final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID(), id = UUID.randomUUID(), created = UUID.randomUUID();
  final CurrentUser finance = new CurrentUser(UUID.randomUUID().toString(), Role.FINANCIAL_ADMIN);
  final TenantAccess access = new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic",
      Set.of("accounting.contacts", "accounting.contacts.read"));

  ServiceRequestContactService service(boolean enabled) {
    var settings = new XeroSettings("client", "secret", "https://api.example.invalid/api/v1/xero/callback",
        "https://app.example.invalid/settings", false, false, enabled);
    return new ServiceRequestContactService(repo, operations, entities, connections, contacts, writer, cache, settings,
        new TransactionTemplate(mock(PlatformTransactionManager.class)), Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @BeforeEach void setUp() {
    when(entities.get(any(), eq(entity))).thenReturn(new Entity(entity, "Services"));
    when(connections.authorisedAccess(finance, entity)).thenReturn(access);
    stored(null);
    when(contacts.search(access, "Kiwi Cafe")).thenReturn(List.of());
    when(writer.create(eq(access), any(), any())).thenReturn(created);
    when(operations.active(id)).thenReturn(Optional.empty());
  }

  void stored(UUID contact) {
    when(repo.find(id)).thenReturn(Optional.of(new ServiceRequestRepository.Row(id, entity, "Services", "SR-0001",
        "Kiwi Cafe", "Jo\njo@example.invalid\n021 000 000", "1 Queen Street", "No cooling", "", "PHONE", "", null, contact,
        contact == null ? null : tenant, null, null, null, null, "NEW", "ARRANGE_ASSESSMENT", Set.of(), 0, 0, NOW, null, null,
        null, null, NOW, 2, fields)));
  }

  ServiceRequestContactFields fields = ServiceRequestContactFields.EMPTY;

  static XeroContactClient.Contact found(String name) {
    return new XeroContactClient.Contact(UUID.randomUUID(), name, null, null, null, null, null, null);
  }

  ServiceRequestContactResult create(boolean confirmNew) {
    return service(true).create(finance, id, new ServiceRequestContactCreate(2, confirmNew));
  }

  static void failsWithCode(String code, ThrowingCallable call) {
    assertThatThrownBy(call).isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.code()).isEqualTo(code));
  }

  @Test void srFr27_withTheFlagOffNothingIsSentToXero() {
    failsWithCode("XERO_CONTACT_CREATE_DISABLED",
        () -> service(false).create(finance, id, new ServiceRequestContactCreate(2, true)));
    verifyNoInteractions(connections, contacts, writer, operations);
  }

  @Test void srFr27_aStandardUserCannotCreate() {
    var standard = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);
    assertThatThrownBy(() -> service(true).create(standard, id, new ServiceRequestContactCreate(2, true)))
        .isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(connections, writer);
  }

  @Test void srInt06_aConnectionWithoutWriteAccessAsksForAReconnect() {
    when(connections.authorisedAccess(finance, entity)).thenReturn(
        new TenantAccess(entity, tenant, access.grantId(), "synthetic", Set.of("accounting.contacts.read")));
    failsWithCode("XERO_SCOPE_REQUIRED", () -> create(false));
    verifyNoInteractions(writer);
  }

  @Test void srInt05_anExactNameInXeroIsOfferedAndNeverDuplicated() {
    when(contacts.search(access, "Kiwi Cafe")).thenReturn(List.of(found("kiwi cafe")));
    var result = create(true);
    assertThat(result.outcome()).isEqualTo(ServiceRequestContactOutcome.MATCHES_FOUND);
    assertThat(result.matches()).hasSize(1);
    verifyNoInteractions(writer);
    verify(operations, never()).reserve(any(), any(), any(), any(), any(), anyInt(), any(), any());
  }

  @Test void srInt05_similarNamesNeedConfirmationBeforeCreating() {
    when(contacts.search(access, "Kiwi Cafe")).thenReturn(List.of(found("Kiwi Cafe Albany")));
    assertThat(create(false).outcome()).isEqualTo(ServiceRequestContactOutcome.MATCHES_FOUND);
    verifyNoInteractions(writer);
    assertThat(create(true).outcome()).isEqualTo(ServiceRequestContactOutcome.CREATED);
  }

  @Test void srFr27_reservesBeforeWritingThenLinksTheNewContact() {
    var result = create(false);
    assertThat(result.contactId()).isEqualTo(created);
    var order = inOrder(contacts, operations, writer, cache, repo);
    order.verify(contacts).search(access, "Kiwi Cafe");
    order.verify(operations).reserve(any(), eq(entity), eq(id), eq(tenant), matches("[0-9a-f]{64}"), eq(1), any(), eq(NOW));
    order.verify(writer).create(eq(access), argThat(c -> c.name().equals("Kiwi Cafe") && c.email().equals("jo@example.invalid")
        && c.phone().equals("021 000 000")), any());
    order.verify(operations).succeed(any(), eq(created), eq(NOW));
    order.verify(cache).remember(eq(finance), eq(access), any());
    order.verify(repo).linkContact(id, created, tenant);
  }

  @Test void srFr27_sendsEmailPhoneAndMobileSeparately() {
    fields = new ServiceRequestContactFields("Jo", "jo@example.invalid", "09 000 0000", "021 000 000");
    stored(null);
    create(false);
    verify(writer).create(eq(access), eq(new XeroContactWriteClient.NewContact("Kiwi Cafe", "jo@example.invalid",
        "09 000 0000", "021 000 000")), any());
  }

  @Test void srInt05_aRejectionIsRecordedAsFailed() {
    when(writer.create(eq(access), any(), any())).thenThrow(new XeroContactWriteClient.Rejected());
    failsWithCode("XERO_CONTACT_REJECTED", () -> create(false));
    verify(operations).fail(any(), eq("XERO_REJECTED"), eq(400), eq(NOW));
    verify(repo, never()).linkContact(any(), any(), any());
  }

  @Test void srInt05_aTimeoutLeavesTheOutcomeUnknown() {
    when(writer.create(eq(access), any(), any())).thenThrow(new ProviderFailure("XERO_UNAVAILABLE", "No reply.", 0));
    failsWithCode("XERO_CONTACT_UNKNOWN", () -> create(false));
    verify(operations).unknown(any(), eq("XERO_UNAVAILABLE"), isNull());
    verify(operations, never()).fail(any(), any(), any(), any());
  }

  @Test void srInt05_aRecentUnknownAttemptIsNotRepeated() {
    when(operations.active(id)).thenReturn(Optional.of(new ServiceRequestOperationRepository.Operation(
        UUID.randomUUID(), "UNKNOWN", 1, NOW.minusSeconds(60))));
    failsWithCode("XERO_CONTACT_UNCONFIRMED", () -> create(true));
    verify(contacts).search(access, "Kiwi Cafe");
    verifyNoInteractions(writer);
  }

  @Test void srInt05_anUnknownAttemptThatDidCreateIsLinkedBySearching() {
    var operation = UUID.randomUUID();
    var match = found("Kiwi Cafe");
    when(operations.active(id)).thenReturn(Optional.of(new ServiceRequestOperationRepository.Operation(
        operation, "UNKNOWN", 1, NOW.minusSeconds(60))));
    when(contacts.search(access, "Kiwi Cafe")).thenReturn(List.of(match));
    var result = create(false);
    assertThat(result.outcome()).isEqualTo(ServiceRequestContactOutcome.LINKED_EXISTING);
    verify(operations).succeed(operation, match.id(), NOW);
    verify(repo).linkContact(id, match.id(), tenant);
    verifyNoInteractions(writer);
  }

  @Test void srInt05_anOldUnknownAttemptThatCreatedNothingMayBeRetried() {
    var operation = UUID.randomUUID();
    when(operations.active(id)).thenReturn(Optional.of(new ServiceRequestOperationRepository.Operation(
        operation, "UNKNOWN", 1, NOW.minusSeconds(900))));
    assertThat(create(false).outcome()).isEqualTo(ServiceRequestContactOutcome.CREATED);
    verify(operations).fail(operation, "NOT_FOUND_IN_XERO", null, NOW);
    verify(operations).reserve(any(), any(), any(), any(), any(), eq(2), any(), any());
  }

  @Test void srInt05_aConcurrentAttemptIsRefused() {
    doThrow(new DuplicateKeyException("active")).when(operations)
        .reserve(any(), any(), any(), any(), any(), anyInt(), any(), any());
    failsWithCode("XERO_CONTACT_IN_PROGRESS", () -> create(false));
    verifyNoInteractions(writer);
  }

  @Test void srInt07_repeatingAfterSuccessReturnsTheLinkedContactWithoutCallingXero() {
    stored(created);
    var result = create(false);
    assertThat(result.outcome()).isEqualTo(ServiceRequestContactOutcome.LINKED_EXISTING);
    assertThat(result.contactId()).isEqualTo(created);
    verifyNoInteractions(connections, writer);
  }
}
