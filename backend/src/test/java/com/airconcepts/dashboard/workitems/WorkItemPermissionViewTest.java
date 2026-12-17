package com.airconcepts.dashboard.workitems;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WorkItemPermissionViewTest {
  @Test void def087_quoteDetailDoesNotExposeOtherModules() {
    var request = UUID.randomUUID();
    var summary = new WorkItemReadService.Summary(UUID.randomUUID(), UUID.randomUUID(), "Entity", UUID.randomUUID(),
        "Q-1", "job-ref", "123", "Customer", "SENT", null, null, WorkItemStage.QUOTED,
        null, null, null, Instant.EPOCH, 0, false, "FOLLOW_UP", Set.of(), Set.of(), 0, null, false, request);
    var detail = new WorkItemReadService.Detail(summary, "notes", null,
        new WorkItemReadService.VworkPanel("123", "job-ref", "STARTED", "Worker", null, null, null, null, null),
        new WorkItemReadService.Links("quote-url", "invoice-url", "job-url"),
        List.of(new WorkItemReadService.EventView(1, Instant.EPOCH, null, "VWORK", "JOB_CHANGED", null, null,
            null, null, "before", "after", null, null, null)), List.of(), Set.of(WorkItemAction.CREATE_JOB));
    var result = detail.forModules(false, false, false, false);
    assertNull(result.summary().vworkJobId());
    assertNull(result.summary().jobId());
    assertNull(result.summary().serviceRequestId());
    assertNull(result.vwork());
    assertNull(result.links().xeroInvoiceUrl());
    assertNull(result.links().vworkJobUrl());
    assertEquals("quote-url", result.links().xeroQuoteUrl());
    assertTrue(result.events().isEmpty());
    assertFalse(result.allowedActions().contains(WorkItemAction.CREATE_JOB));
  }
}
