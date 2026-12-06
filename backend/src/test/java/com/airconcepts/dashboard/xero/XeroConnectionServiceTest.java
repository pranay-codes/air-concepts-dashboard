package com.airconcepts.dashboard.xero;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.airconcepts.dashboard.entities.*;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.web.ApiFailure;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class XeroConnectionServiceTest {
  private final UUID directorId = UUID.randomUUID(), entity = UUID.randomUUID(), attemptId = UUID.randomUUID(), grant = UUID.randomUUID();
  private final CurrentUser director = new CurrentUser(directorId.toString(), Role.DIRECTOR);
  private final Clock clock = Clock.fixed(Instant.parse("2026-11-06T10:00:00Z"), ZoneOffset.UTC);
  private final TokenCipher cipher = new TokenCipher(Base64.getEncoder().encodeToString(new byte[32]));
  private final EntityService entities = mock(EntityService.class);
  private final XeroConnectionRepository repository = mock(XeroConnectionRepository.class);
  private final XeroOAuthClient provider = mock(XeroOAuthClient.class);
  private final XeroGrantService grants = mock(XeroGrantService.class);
  private final XeroSettings settings = new XeroSettings("client", "synthetic-secret",
      "https://api.example.invalid/api/v1/xero/callback", "https://app.example.invalid/settings/entities");
  private final XeroConnectionService service = new XeroConnectionService(repository, provider, grants, entities, cipher, settings, clock);

  private OAuthAttempt attempt(OAuthAttempt.State state) {
    return new OAuthAttempt(attemptId, directorId, entity, state == OAuthAttempt.State.READY ? grant : null,
        clock.instant().plusSeconds(600), state, null, null);
  }

  @Test
  void frUc15_01_nonDirectorsCannotStartInspectOrConfirmAuthorisation() {
    for (Role role : List.of(Role.FINANCIAL_ADMIN, Role.STANDARD_USER)) {
      var user = new CurrentUser(UUID.randomUUID().toString(), role);
      assertThatThrownBy(() -> service.start(user, entity)).isInstanceOf(AccessDeniedException.class);
      assertThatThrownBy(() -> service.attempt(user, attemptId)).isInstanceOf(AccessDeniedException.class);
      assertThatThrownBy(() -> service.confirm(user, attemptId, UUID.randomUUID())).isInstanceOf(AccessDeniedException.class);
    }
    verifyNoInteractions(repository, provider, grants, entities);
  }

  @Test
  void frUc15_10_startBindsRandomHashedStateToDirectorAndEntityWithTenMinuteExpiry() {
    var start = service.start(director, entity);
    assertThat(start.authorizationUrl()).contains("state=");
    assertThat(start.expiresAt()).isEqualTo(clock.instant().plusSeconds(600));
    verify(entities).get(director, entity);
    verify(repository).createAttempt(eq(start.attemptId()), eq(directorId), eq(entity), matches("[a-f0-9]{64}"), eq(start.expiresAt()));
  }

  @Test
  void frUc15_10_callbackClaimsStateOnceAndEncryptsBothTokensBeforeReady() {
    when(repository.claimAttempt(anyString(), eq(clock.instant()))).thenReturn(Optional.of(attempt(OAuthAttempt.State.PROCESSING)), Optional.empty());
    when(provider.exchange("synthetic-code")).thenReturn(new XeroTokens("synthetic-access", "synthetic-refresh", clock.instant().plusSeconds(1800)));
    String state = "a".repeat(43);
    assertThat(service.callback(state, "synthetic-code", null)).isEqualTo(attemptId);
    assertThatThrownBy(() -> service.callback(state, "synthetic-code", null)).isInstanceOf(ApiFailure.class);
    var captured = org.mockito.ArgumentCaptor.forClass(StoredGrant.class);
    verify(repository).saveGrant(eq(attempt(OAuthAttempt.State.PROCESSING)), captured.capture(), eq(clock.instant()));
    assertThat(cipher.decrypt(captured.getValue().id(), "refresh", captured.getValue().refreshCiphertext())).isEqualTo("synthetic-refresh");
    verify(provider, times(1)).exchange(anyString());
  }

  @Test
  void frUc15_10_deniedConsentIsTerminalWithoutExchangingOrExposingProviderError() {
    when(repository.claimAttempt(anyString(), any())).thenReturn(Optional.of(attempt(OAuthAttempt.State.PROCESSING)));
    assertThat(service.callback("a".repeat(43), null, "access_denied")).isEqualTo(attemptId);
    verify(repository).failAttempt(attemptId, "XERO_CONSENT_DENIED", null);
    verifyNoInteractions(provider, grants);
  }

  @Test
  void frUc15_14_unknownAuthorisationErrorIsSanitisedWithoutCallingItUserDenial() {
    when(repository.claimAttempt(anyString(), any())).thenReturn(Optional.of(attempt(OAuthAttempt.State.PROCESSING)));
    service.callback("a".repeat(43), null, "untrusted-provider-message");
    verify(repository).failAttempt(attemptId, "XERO_AUTHORIZATION_FAILED", null);
    verifyNoInteractions(provider, grants);
  }

  @Test
  void frUc15_03_confirmationAcceptsOnlyAFreshlyDiscoveredConnectionId() {
    when(repository.ownedAttempt(attemptId, directorId)).thenReturn(Optional.of(attempt(OAuthAttempt.State.READY)));
    when(grants.access(grant)).thenReturn(new XeroAccess(grant, "synthetic-access"));
    var tenant = new XeroTenant(UUID.randomUUID(), UUID.randomUUID(), "Additional business");
    when(provider.connections("synthetic-access")).thenReturn(List.of(tenant));
    assertThatThrownBy(() -> service.confirm(director, attemptId, UUID.randomUUID())).isInstanceOf(ApiFailure.class);
    verify(repository, never()).completeMapping(any(), any(), anyList(), any());
    service.confirm(director, attemptId, tenant.connectionId());
    verify(repository).completeMapping(attempt(OAuthAttempt.State.READY), tenant, List.of(tenant), clock.instant());
  }

  private void entityLinkedTo(UUID tenantId, String name) {
    when(repository.connection(entity)).thenReturn(Optional.of(new StoredConnection(entity, UUID.randomUUID(), tenantId,
        name, clock.instant(), null, null, GrantState.ACTIVE, null)));
  }

  @Test
  void frUc15_18_reconnectAttemptMarksOnlyTheEntitysLinkedTenantAndNamesTheExpectedOrganisation() {
    var linkedTenant = UUID.randomUUID();
    entityLinkedTo(linkedTenant, "Linked organisation");
    when(repository.ownedAttempt(attemptId, directorId)).thenReturn(Optional.of(attempt(OAuthAttempt.State.READY)));
    when(grants.access(grant)).thenReturn(new XeroAccess(grant, "synthetic-access"));
    // Xero issues a new connection ID on re-consent; the tenant ID is what stays the same.
    var linked = new XeroTenant(UUID.randomUUID(), linkedTenant, "Linked organisation");
    var other = new XeroTenant(UUID.randomUUID(), UUID.randomUUID(), "Other organisation");
    when(provider.connections("synthetic-access")).thenReturn(List.of(other, linked));
    var view = service.attempt(director, attemptId);
    assertThat(view.expectedOrganisation()).isEqualTo("Linked organisation");
    assertThat(view.choices()).extracting(ConnectionViews.Choice::connectionId, ConnectionViews.Choice::linked)
        .containsExactly(tuple(other.connectionId(), false), tuple(linked.connectionId(), true));
  }

  @Test
  void frUc15_18_firstTimeAttemptHasNoExpectedOrganisationAndNoLinkedChoice() {
    when(repository.ownedAttempt(attemptId, directorId)).thenReturn(Optional.of(attempt(OAuthAttempt.State.READY)));
    when(grants.access(grant)).thenReturn(new XeroAccess(grant, "synthetic-access"));
    var tenant = new XeroTenant(UUID.randomUUID(), UUID.randomUUID(), "New organisation");
    when(provider.connections("synthetic-access")).thenReturn(List.of(tenant));
    var view = service.attempt(director, attemptId);
    assertThat(view.expectedOrganisation()).isNull();
    assertThat(view.choices()).extracting(ConnectionViews.Choice::linked).containsExactly(false);
  }

  @Test
  void frUc15_18_reconnectToADifferentOrganisationIsAlwaysRejectedBeforeAnyMappingChange() {
    entityLinkedTo(UUID.randomUUID(), "Linked organisation");
    when(repository.ownedAttempt(attemptId, directorId)).thenReturn(Optional.of(attempt(OAuthAttempt.State.READY)));
    when(grants.access(grant)).thenReturn(new XeroAccess(grant, "synthetic-access"));
    var different = new XeroTenant(UUID.randomUUID(), UUID.randomUUID(), "Different organisation");
    when(provider.connections("synthetic-access")).thenReturn(List.of(different));
    assertThatThrownBy(() -> service.confirm(director, attemptId, different.connectionId()))
        .isInstanceOfSatisfying(ApiFailure.class, failure -> assertThat(failure.code()).isEqualTo("XERO_TENANT_MISMATCH"));
    verify(repository, never()).completeMapping(any(), any(), anyList(), any());
  }

  @Test
  void frUc15_18_reconnectToTheSameOrganisationAcceptsTheNewConnectionId() {
    var linkedTenant = UUID.randomUUID();
    entityLinkedTo(linkedTenant, "Linked organisation");
    when(repository.ownedAttempt(attemptId, directorId)).thenReturn(Optional.of(attempt(OAuthAttempt.State.READY)));
    when(grants.access(grant)).thenReturn(new XeroAccess(grant, "synthetic-access"));
    var renewed = new XeroTenant(UUID.randomUUID(), linkedTenant, "Linked organisation");
    when(provider.connections("synthetic-access")).thenReturn(List.of(renewed));
    service.confirm(director, attemptId, renewed.connectionId());
    verify(repository).completeMapping(attempt(OAuthAttempt.State.READY), renewed, List.of(renewed), clock.instant());
  }

  @Test
  void frUc15_01_anotherDirectorsAttemptNeverReachesTheProvider() {
    when(repository.ownedAttempt(attemptId, directorId)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.attempt(director, attemptId)).isInstanceOf(ApiFailure.class);
    verifyNoInteractions(provider, grants);
  }

  @Test
  void frUc15_14_successfulDiscoveryClearsOnlyFailuresOlderThanThatRead() {
    when(repository.ownedAttempt(attemptId, directorId)).thenReturn(Optional.of(attempt(OAuthAttempt.State.READY)));
    when(grants.access(grant)).thenReturn(new XeroAccess(grant, "synthetic-access"));
    when(provider.connections("synthetic-access")).thenReturn(List.of());
    service.attempt(director, attemptId);
    verify(grants).recordReadSuccess(grant, clock.instant());
  }

  @Test void gl01_authorisedTenantCarriesTheCurrentGrantScopes() {
    var tenant = UUID.randomUUID();
    when(repository.activeEntity(entity)).thenReturn(true);
    when(repository.connection(entity)).thenReturn(Optional.of(new StoredConnection(entity, grant, tenant,
        "Synthetic", clock.instant(), null, null, GrantState.ACTIVE, null)));
    when(grants.access(grant)).thenReturn(new XeroAccess(grant, "synthetic-access", Set.of("accounting.invoices.read")));
    var access = service.systemAccess(entity);
    assertThat(access.tenantId()).isEqualTo(tenant);
    assertThat(access.grantedScopes()).containsExactly("accounting.invoices.read");
    assertThat(access.toString()).doesNotContain("synthetic-access");
  }

  @Test void gl01_connectionStatusDistinguishesUnknownMissingAndGrantedQuotePermissions() {
    var enabled = new XeroSettings("client", "synthetic-secret", "https://api.example.invalid/api/v1/xero/callback",
        "https://app.example.invalid/settings/entities", true, false);
    var quoteService = new XeroConnectionService(repository, provider, grants, entities, cipher, enabled, clock);
    var tenant = UUID.randomUUID();
    when(repository.connection(entity)).thenReturn(Optional.of(new StoredConnection(entity, grant, tenant, "Synthetic",
        clock.instant(), null, null, GrantState.ACTIVE, null, null)));
    assertThat(quoteService.status(director, entity).quoteAccess()).isEqualTo(ConnectionViews.QuoteAccess.UNKNOWN);
    when(repository.connection(entity)).thenReturn(Optional.of(new StoredConnection(entity, grant, tenant, "Synthetic",
        clock.instant(), null, null, GrantState.ACTIVE, null, Set.of("accounting.invoices.read"))));
    assertThat(quoteService.status(director, entity).quoteAccess()).isEqualTo(ConnectionViews.QuoteAccess.RECONNECT_REQUIRED);
    when(repository.connection(entity)).thenReturn(Optional.of(new StoredConnection(entity, grant, tenant, "Synthetic",
        clock.instant(), null, null, GrantState.ACTIVE, null, Set.of("accounting.invoices.read", "accounting.contacts.read"))));
    assertThat(quoteService.status(director, entity).quoteAccess()).isEqualTo(ConnectionViews.QuoteAccess.READY);
  }
}
