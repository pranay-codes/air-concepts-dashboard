package com.airconcepts.dashboard.servicerequests;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class QuoteRequestAutoLinkTest {
  @Test void srFr07_extractsOnlyOneCompleteRequestReference() {
    assertThat(QuoteRequestAutoLink.reference("Work for SR0007 / kitchen")).contains("SR-0007");
    assertThat(QuoteRequestAutoLink.reference("sr-0007")).contains("SR-0007");
    assertThat(QuoteRequestAutoLink.reference("SR-0007 and SR-0008")).isEmpty();
    assertThat(QuoteRequestAutoLink.reference("XSR0007")).isEmpty();
    assertThat(QuoteRequestAutoLink.reference("SR0007x")).isEmpty();
  }
  @Test void srFr07_requiresOneUnambiguousCreationEvent() {
    var at = Instant.parse("2026-12-12T10:00:00Z");
    assertThat(QuoteRequestAutoLink.createdAt(List.of(at))).contains(at);
    assertThat(QuoteRequestAutoLink.createdAt(List.of())).isEmpty();
    assertThat(QuoteRequestAutoLink.createdAt(List.of(at, at.plusSeconds(1)))).isEmpty();
  }
}
