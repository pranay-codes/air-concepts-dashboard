package com.airconcepts.dashboard.vworkjobs;

import java.time.Instant;
import java.util.UUID;

/** Test fixtures for vWork job rows. */
final class JobRows {
  private JobRows() {}
  static final Instant NOW = Instant.parse("2026-12-02T01:00:00Z");

  static VworkJobRepository.Row completed(UUID entity, String vworkJobId, InvoicingStatus status, UUID owner,
      VworkJobRepository.InvoiceFields invoice, int version) {
    return new VworkJobRepository.Row(UUID.randomUUID(), entity, vworkJobId, "J-" + vworkJobId, "Synthetic customer", "Synthetic job",
        "COMPLETED", "Worker", NOW.minusSeconds(7200), NOW.minusSeconds(3600), false, invoice, status, null, null, owner, false,
        NOW.minusSeconds(3000), null, NOW.minusSeconds(60), null, version, false);
  }
  static VworkJobRepository.Row withStatus(VworkJobRepository.Row row, String vworkStatus) {
    return new VworkJobRepository.Row(row.id(), row.entityId(), row.vworkJobId(), row.reference(), row.customerName(), row.description(),
        vworkStatus, row.workerName(), row.scheduledStart(), row.completedAt(), row.deleted(), row.invoice(), row.invoicing(), row.reviewReason(),
        row.noInvoiceReason(), row.ownerId(), row.historic(), row.firstCompletedSeenAt(), row.invoicedAt(), row.fetchedAt(), row.lastInvoiceCheckAt(), row.version(), row.manuallyInvoiced());
  }
  static VworkJobRepository.Row historic(VworkJobRepository.Row row) {
    return new VworkJobRepository.Row(row.id(), row.entityId(), row.vworkJobId(), row.reference(), row.customerName(), row.description(),
        row.vworkStatus(), row.workerName(), row.scheduledStart(), row.completedAt(), row.deleted(), row.invoice(), row.invoicing(), row.reviewReason(),
        row.noInvoiceReason(), row.ownerId(), true, row.firstCompletedSeenAt(), row.invoicedAt(), row.fetchedAt(), row.lastInvoiceCheckAt(), row.version(), row.manuallyInvoiced());
  }
  /** GL-VJ-06: the row after a person marked it invoiced whatever Xero showed. */
  static VworkJobRepository.Row manuallyInvoiced(VworkJobRepository.Row row) {
    return new VworkJobRepository.Row(row.id(), row.entityId(), row.vworkJobId(), row.reference(), row.customerName(), row.description(),
        row.vworkStatus(), row.workerName(), row.scheduledStart(), row.completedAt(), row.deleted(), row.invoice(), InvoicingStatus.INVOICED,
        null, row.noInvoiceReason(), null, row.historic(), row.firstCompletedSeenAt(), NOW, row.fetchedAt(), row.lastInvoiceCheckAt(),
        row.version() + 1, true);
  }
  static VworkJobRepository.InvoiceFields invoice(UUID id, UUID tenant, String status, Boolean sent, String origin) {
    return new VworkJobRepository.InvoiceFields(id, tenant, "INV-" + id.toString().substring(0, 4), status, sent, java.math.BigDecimal.TEN,
        java.math.BigDecimal.TEN, java.time.LocalDate.of(2026, 12, 2), null, "J-1", UUID.randomUUID(), origin);
  }
}
