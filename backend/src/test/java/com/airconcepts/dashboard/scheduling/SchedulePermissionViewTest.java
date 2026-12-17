package com.airconcepts.dashboard.scheduling;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SchedulePermissionViewTest {
  @Test void def087_hiddenLinkedModulesDoNotExposeIdentifiers() {
    var id = UUID.randomUUID();
    var entry = new ScheduleViews.ScheduleEntry(id, id, "Entity", "OPERATIONAL", id,
        "external", "Customer", "Contact", "Site", "Description", "Notes",
        Instant.EPOCH, Instant.EPOCH, List.of(id), id, "SCHEDULED", id, "SYNCED", null,
        null, "ref", 1, "Q-1", id, "OPEN", id, "Name", id, "R-1", "NONE", "", false, "template", "J-1");
    var restricted = entry.forModules(false, false, false);
    assertNull(restricted.quoteItemId());
    assertNull(restricted.quoteNumber());
    assertNull(restricted.xeroQuoteId());
    assertNull(restricted.serviceRequestId());
    assertNull(restricted.serviceRequestReference());
    assertNull(restricted.jobId());
    assertNull(restricted.externalJobId());
    assertNull(restricted.jobReference());
    assertEquals("Description", restricted.description());
  }
}
