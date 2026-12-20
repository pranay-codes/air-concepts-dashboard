package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.MockVworkClient;
import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkCredential;
import com.airconcepts.dashboard.vwork.VworkFailure;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import com.airconcepts.dashboard.workitems.sync.VworkMirrorRepository;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GL-VJ-09: webhook events trigger a fresh read; duplicates and out-of-order events are harmless; failures are retried. */
class VworkWebhookProcessingTest {
  private final UUID entity = UUID.randomUUID();
  private final Clock clock = Clock.fixed(JobRows.NOW, ZoneOffset.UTC);
  private final VworkConnectionService connections = mock(VworkConnectionService.class);
  private final VworkMirrorRepository groups = mock(VworkMirrorRepository.class);
  private final VworkJobIngest ingest = mock(VworkJobIngest.class);
  private final VworkJobRepository repository = mock(VworkJobRepository.class);
  private final MockVworkClient vwork = new MockVworkClient();
  private final VworkCredential credential = new VworkCredential("synthetic");
  private final VworkJobRefresh refresh = new VworkJobRefresh(connections, groups, ingest, repository, clock);
  private final VworkWebhookInbox inbox = mock(VworkWebhookInbox.class);
  private final VworkWebhookProcessor processor = new VworkWebhookProcessor(inbox, refresh, clock);

  private VworkClient.Job job;
  private void connected() {
    var job = vwork.manualJob(Set.of("9001"), List.of());
    this.job = job;
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("1", credential, vwork, true));
    when(groups.groupOwners()).thenReturn(Map.of("9001", entity));
  }

  @Test void envVwork01_aJobBelongingToTheOtherEnvironmentIsNeverRecorded() {
    var liveClient = new MockVworkClient(com.airconcepts.dashboard.vwork.VworkEnvironment.LIVE);
    var testJob = liveClient.manualJob(Set.of("9001"), List.of(com.airconcepts.dashboard.vwork.VworkEnvironment.MARKER));
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("1", credential, liveClient, true));
    when(groups.groupOwners()).thenReturn(Map.of("9001", entity));
    assertThat(refresh.refresh(null, testJob.id(), VworkJobSink.Source.WEBHOOK)).isEqualTo(VworkJobRefresh.Result.OTHER_ENVIRONMENT);
    verifyNoInteractions(ingest);
  }

  @Test void glvj09_theEntityComesFromTheJobsGroupsNeverFromThePayload() {
    connected();
    assertThat(refresh.refresh(null, job.id(), VworkJobSink.Source.WEBHOOK)).isEqualTo(VworkJobRefresh.Result.REFRESHED);
    verify(ingest).observe(eq(entity), eq(job), eq(JobRows.NOW), eq(VworkJobSink.Source.WEBHOOK));
  }

  @Test void glvj09_aJobInAnUnmappedGroupIsIgnoredAndNeverRecorded() {
    connected();
    when(groups.groupOwners()).thenReturn(Map.of("7777", entity));
    assertThat(refresh.refresh(null, job.id(), VworkJobSink.Source.WEBHOOK)).isEqualTo(VworkJobRefresh.Result.UNMAPPED);
    verifyNoInteractions(ingest);
  }

  @Test void glvj01_aRefreshInOneEntityCannotReachAJobOwnedByAnother() {
    connected();
    assertThat(refresh.refresh(UUID.randomUUID(), job.id(), VworkJobSink.Source.SYNC)).isEqualTo(VworkJobRefresh.Result.OTHER_ENTITY);
    verifyNoInteractions(ingest);
  }

  @Test void glvj09_aJobGoneFromVworkIsMarkedDeletedInItsEntity() {
    connected();
    when(repository.entityOfJob("424242")).thenReturn(Optional.of(entity));
    assertThat(refresh.refresh(null, "424242", VworkJobSink.Source.WEBHOOK)).isEqualTo(VworkJobRefresh.Result.DELETED);
    verify(ingest).deleted(eq(entity), eq("424242"), eq(JobRows.NOW));
  }

  @Test void glvj09_anInvalidJobIdIsNeverSentToVwork() {
    assertThat(refresh.refresh(null, "abc; drop", VworkJobSink.Source.WEBHOOK)).isEqualTo(VworkJobRefresh.Result.INVALID_ID);
    assertThat(refresh.refresh(null, null, VworkJobSink.Source.WEBHOOK)).isEqualTo(VworkJobRefresh.Result.INVALID_ID);
    verifyNoInteractions(connections, ingest);
  }

  @Test void glvj09_aRateLimitIsRecordedAndSurfacedSoTheEventIsRetriedLater() {
    var limited = mock(VworkClient.class);
    when(limited.job(any(), anyString())).thenThrow(new VworkFailure("VWORK_RATE_LIMITED", "slow", 429, 90));
    var access = new VworkConnectionService.Access("1", credential, limited, true);
    when(connections.syncAccess()).thenReturn(access);
    assertThatThrownBy(() -> refresh.refresh(null, "55", VworkJobSink.Source.WEBHOOK)).isInstanceOf(VworkFailure.class);
    verify(connections).recordRateLimit(eq(access), argThat(failure -> failure.upstreamStatus() == 429));
  }

  @Test void glvj09_severalEventsForOneJobCauseOneFreshReadAndAllAreMarkedProcessed() {
    connected();
    var first = new VworkWebhookInbox.Due(UUID.randomUUID(), job.id(), 1);
    var second = new VworkWebhookInbox.Due(UUID.randomUUID(), job.id(), 1);
    var third = new VworkWebhookInbox.Due(UUID.randomUUID(), job.id(), 1);
    when(inbox.claim(anyInt(), any())).thenReturn(List.of(first, second, third));
    assertThat(processor.processDue(50)).isEqualTo(1);
    verify(ingest, times(1)).observe(any(), any(), any(), any());
    verify(inbox).processed(List.of(first.id(), second.id(), third.id()));
  }

  @Test void glvj09_eventsForDifferentJobsAreEachRefreshed() {
    connected();
    var other = vwork.manualJob(Set.of("9001"), List.of());
    when(inbox.claim(anyInt(), any())).thenReturn(List.of(new VworkWebhookInbox.Due(UUID.randomUUID(), job.id(), 1),
        new VworkWebhookInbox.Due(UUID.randomUUID(), other.id(), 1)));
    assertThat(processor.processDue(50)).isEqualTo(2);
    verify(ingest, times(2)).observe(any(), any(), any(), any());
  }

  @Test void glvj09_aFailedReadIsRetriedWithBackoffAndNeverLosesTheEvent() {
    connected();
    var event = new VworkWebhookInbox.Due(UUID.randomUUID(), job.id(), 2);
    when(inbox.claim(anyInt(), any())).thenReturn(List.of(event));
    doThrow(new VworkFailure("VWORK_UNAVAILABLE", "down", 0, null)).when(ingest).observe(any(), any(), any(), any());
    assertThat(processor.processDue(50)).isZero();
    verify(inbox).failed(eq(List.of(event.id())), eq("VWORK_UNAVAILABLE"), argThat(next -> next.isAfter(JobRows.NOW)));
    verify(inbox, never()).processed(any());
  }

  @Test void glvj09_aVworkErrorCodeIsKeptAsTheFailureReason() {
    var limited = mock(VworkClient.class);
    when(limited.job(any(), anyString())).thenThrow(new VworkFailure("VWORK_RATE_LIMITED", "slow", 429, 90));
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("1", credential, limited, true));
    var event = new VworkWebhookInbox.Due(UUID.randomUUID(), "55", 1);
    when(inbox.claim(anyInt(), any())).thenReturn(List.of(event));
    processor.processDue(10);
    verify(inbox).failed(eq(List.of(event.id())), eq("VWORK_RATE_LIMITED"), any());
  }

  @Test void glvj09_unmappedJobsAreRecordedAsIgnoredNotRetriedForever() {
    connected();
    when(groups.groupOwners()).thenReturn(Map.of());
    var event = new VworkWebhookInbox.Due(UUID.randomUUID(), job.id(), 1);
    when(inbox.claim(anyInt(), any())).thenReturn(List.of(event));
    assertThat(processor.processDue(10)).isZero();
    verify(inbox).ignored(List.of(event.id()), "UNMAPPED");
  }

  @Test void glvj09_theBackoffGrowsWithEachAttemptButIsCapped() {
    connected();
    doThrow(new IllegalStateException("x")).when(ingest).observe(any(), any(), any(), any());
    var early = new VworkWebhookInbox.Due(UUID.randomUUID(), job.id(), 1);
    var late = new VworkWebhookInbox.Due(UUID.randomUUID(), job.id(), 9);
    when(inbox.claim(anyInt(), any())).thenReturn(List.of(early));
    processor.processDue(10);
    when(inbox.claim(anyInt(), any())).thenReturn(List.of(late));
    processor.processDue(10);
    var captor = org.mockito.ArgumentCaptor.forClass(java.time.Instant.class);
    verify(inbox, times(2)).failed(any(), anyString(), captor.capture());
    var earlyDelay = java.time.Duration.between(JobRows.NOW, captor.getAllValues().get(0));
    var lateDelay = java.time.Duration.between(JobRows.NOW, captor.getAllValues().get(1));
    assertThat(lateDelay).isGreaterThan(earlyDelay);
    assertThat(lateDelay).isLessThanOrEqualTo(java.time.Duration.ofMinutes(61));
  }
}
