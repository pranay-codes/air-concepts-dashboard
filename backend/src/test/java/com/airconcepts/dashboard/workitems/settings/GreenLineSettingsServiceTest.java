package com.airconcepts.dashboard.workitems.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class GreenLineSettingsServiceTest {
  private final GreenLineSettingsRepository repository = mock(GreenLineSettingsRepository.class);
  private final GreenLineSettingsService service = new GreenLineSettingsService(repository);
  private final UUID entity = UUID.randomUUID(), actor = UUID.randomUUID();
  private final UUID manager = UUID.randomUUID(), owner = UUID.randomUUID();
  private final CurrentUser director = new CurrentUser(actor.toString(), Role.DIRECTOR);
  private GreenLineSettingsRepository.Settings desired;

  @BeforeEach void setUp() {
    desired = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90);
    when(repository.lockActor(actor)).thenReturn(Optional.of(Role.DIRECTOR));
    when(repository.lockEntity(entity)).thenReturn(true);
    when(repository.findStaffRole(owner)).thenReturn(Optional.of(Role.FINANCIAL_ADMIN));
    when(repository.findStaffRole(manager)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(repository.get(entity)).thenReturn(Optional.empty());
  }

  @Test void gl08_directorSavesAndFillsOnlyUnownedItems() {
    assertThat(service.save(director, desired)).isEqualTo(desired);
    verify(repository).save(desired, actor);
    verify(repository).auditSettings(entity, actor, GreenLineSettingsRepository.Settings.defaults(entity), desired);
    verify(repository).fillUnowned(entity, actor, owner, manager);
  }

  @Test void glAutoSync01_oldClientsPreserveStoredSchedule() {
    var stored = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, true, 30, 30);
    when(repository.get(entity)).thenReturn(Optional.of(stored));
    var oldClient = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 3, 90, null, null, null);
    var result = service.save(director, oldClient);
    assertThat(result.automaticSyncEnabled()).isTrue();
    assertThat(result.automaticSyncIntervalMinutes()).isEqualTo(30);
  }

  @Test void glAutoSync01_rejectsAnInvalidInterval() {
    var invalid = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, true, 0, 30);
    assertThatThrownBy(() -> service.save(director, invalid)).isInstanceOf(ApiFailure.class);
    verify(repository, never()).save(any(), any());
  }

  @Test void glAutoSync01_acceptsOneMinuteInterval() {
    var oneMinute = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, true, 1, 30);
    assertThat(service.save(director, oneMinute).automaticSyncIntervalMinutes()).isEqualTo(1);
    verify(repository).save(oneMinute, actor);
  }

  @Test void glXb01_savesTheInvoiceRecheckIntervalAtBothLimits() {
    for (int minutes : new int[] {5, 1440}) {
      var chosen = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, false, 10, minutes);
      assertThat(service.save(director, chosen).invoiceRecheckMinutes()).isEqualTo(minutes);
      verify(repository).save(chosen, actor);
    }
  }

  @Test void glXb01_defaultsToThirtyMinutes() {
    assertThat(GreenLineSettingsRepository.Settings.defaults(entity).invoiceRecheckMinutes()).isEqualTo(30);
  }

  @Test void glXb01_rejectsAnIntervalOutsideTheLimits() {
    for (int minutes : new int[] {4, 1441}) {
      var invalid = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, false, 10, minutes);
      assertThatThrownBy(() -> service.save(director, invalid)).isInstanceOf(ApiFailure.class);
    }
    verify(repository, never()).save(any(), any());
  }

  @Test void glXb01_aClientThatOmitsItKeepsTheStoredValue() {
    var stored = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, false, 10, 360);
    when(repository.get(entity)).thenReturn(Optional.of(stored));
    var oldClient = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 3, 90, null, null, null);
    assertThat(service.save(director, oldClient).invoiceRecheckMinutes()).isEqualTo(360);
  }

  @Test void glvj12_ac5_automaticDraftInvoicesDefaultToOn() {
    assertThat(GreenLineSettingsRepository.Settings.defaults(entity).autoDraftInvoiceEnabled()).isTrue();
  }

  @Test void glvj12_ac5_aDirectorCanTurnAutomaticDraftInvoicesOffAndTheChangeIsAudited() {
    var off = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, false, 10, 30, false);
    assertThat(service.save(director, off).autoDraftInvoiceEnabled()).isFalse();
    verify(repository).save(off, actor);
    verify(repository).auditSettings(entity, actor, GreenLineSettingsRepository.Settings.defaults(entity), off);
  }

  @Test void glvj12_ac5_aClientThatOmitsItKeepsTheStoredValue() {
    var stored = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, false, 10, 30, false);
    when(repository.get(entity)).thenReturn(Optional.of(stored));
    var oldClient = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 3, 90, null, null, null, null);
    assertThat(service.save(director, oldClient).autoDraftInvoiceEnabled()).isFalse();
  }

  @Test void glvj12_ac5_onlyADirectorCanChangeIt() {
    var off = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, false, 10, 30, false);
    assertThatThrownBy(() -> service.save(new CurrentUser(actor.toString(), Role.FINANCIAL_ADMIN), off))
        .isInstanceOf(AccessDeniedException.class);
    verify(repository, never()).save(any(), any());
  }

  @Test void quoteUer05_oldClientsKeepTheConfiguredRetentionPeriod() {
    var stored = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, false, 10, 30, true, 120);
    when(repository.get(entity)).thenReturn(Optional.of(stored));
    var oldClient = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, false, 10, 30, true, null);
    assertThat(service.save(director, oldClient).quoteRetentionDays()).isEqualTo(120);
  }

  @Test void quoteUer05_retentionMustBeWithinBounds() {
    for (int days : new int[] {0, 3651}) {
      var invalid = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 90, false, 10, 30, true, days);
      assertThatThrownBy(() -> service.save(director, invalid)).isInstanceOf(ApiFailure.class);
    }
    verify(repository, never()).save(any(), any());
  }

  @Test void gl09_directorMustStillBeActiveAndDirectorInsideTransaction() {
    when(repository.lockActor(actor)).thenReturn(Optional.of(Role.FINANCIAL_ADMIN));
    assertThatThrownBy(() -> service.save(director, desired)).isInstanceOf(AccessDeniedException.class);
    verify(repository, never()).lockEntity(any());
    verify(repository, never()).save(any(), any());
  }

  @Test void gl08_defaultOwnerMustBeActiveFinanceAndManagerMustBeActive() {
    when(repository.findStaffRole(owner)).thenReturn(Optional.of(Role.STANDARD_USER));
    assertThatThrownBy(() -> service.save(director, desired)).isInstanceOf(ApiFailure.class)
        .extracting(e -> ((ApiFailure) e).code()).isEqualTo("DEFAULT_OWNER_UNAVAILABLE");
    when(repository.findStaffRole(owner)).thenReturn(Optional.of(Role.DIRECTOR));
    when(repository.findStaffRole(manager)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.save(director, desired)).isInstanceOf(ApiFailure.class)
        .extracting(e -> ((ApiFailure) e).code()).isEqualTo("SERVICE_MANAGER_UNAVAILABLE");
    verify(repository, never()).save(any(), any());
  }

  @Test void gl11_and_gl23_invalidThresholdOrBackfillCannotBeSaved() {
    var threshold = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 0, 90);
    var backfill = new GreenLineSettingsRepository.Settings(entity, true, owner, manager, 2, 366);
    assertThatThrownBy(() -> service.save(director, threshold)).isInstanceOf(ApiFailure.class);
    assertThatThrownBy(() -> service.save(director, backfill)).isInstanceOf(ApiFailure.class);
    verifyNoInteractions(repository);
  }

  @Test void gl06_archivedOrUnknownEntityCannotBeConfigured() {
    when(repository.lockEntity(entity)).thenReturn(false);
    assertThatThrownBy(() -> service.save(director, desired)).isInstanceOf(ApiFailure.class)
        .extracting(e -> ((ApiFailure) e).code()).isEqualTo("ENTITY_UNAVAILABLE");
    verify(repository, never()).save(any(), any());
  }

  @Test void gl07_unchangedSettingsDoNotCreateAuditEvents() {
    when(repository.get(entity)).thenReturn(Optional.of(desired));
    assertThat(service.save(director, desired)).isEqualTo(desired);
    verify(repository, never()).save(any(), any());
    verify(repository, never()).auditSettings(any(), any(), any(), any());
  }

  @Test void gl06_readDefaultsForActiveEntityAndRejectsMissingEntity() {
    when(repository.entityExists(entity)).thenReturn(true, false);
    assertThat(service.get(new CurrentUser(actor.toString(), Role.STANDARD_USER), entity))
        .isEqualTo(GreenLineSettingsRepository.Settings.defaults(entity));
    assertThatThrownBy(() -> service.get(director, entity)).isInstanceOf(ApiFailure.class)
        .extracting(e -> ((ApiFailure) e).code()).isEqualTo("ENTITY_UNAVAILABLE");
  }
}
