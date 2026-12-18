package com.airconcepts.dashboard.workitems;

import com.airconcepts.dashboard.scheduling.ScheduleViews.QuotePreparation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** QV-03 and QV-04: the quote page's contract. Money comes from Xero and is never recalculated here. */
public final class QuoteDocumentViews {
  private QuoteDocumentViews() {}
  public record Line(UUID lineItemId, String description, BigDecimal quantity, BigDecimal unitAmount,
      BigDecimal lineAmount) {}
  public record LinkedRequest(UUID id, String reference) {}
  public record Appointment(UUID id, String kind, String status, Instant startsAt) {}
  public record LinkedJob(String vworkJobId, String reference, String status) {}
  public record LinkedInvoice(UUID id, String number, String status) {}
  /** Linked records the caller has no access to are null or empty. */
  public record QuoteDocument(UUID itemId, String number, String status, String customerName, String billingAddress,
      String streetAddress, String siteAddress, boolean addressesUnavailable, LocalDate date, LocalDate expiryDate,
      String assignedUser, LinkedRequest request, List<Appointment> appointments, LinkedJob job, LinkedInvoice invoice,
      String currency, String lineAmountTypes, List<Line> lines, BigDecimal subTotal, BigDecimal totalTax,
      BigDecimal total, String revision, boolean editable, String blockedReason, List<QuotePreparation> visits) {}
  public record LineSave(UUID lineItemId, @NotBlank @Size(max = 4000) String description,
      @DecimalMin(value = "0", inclusive = false) @Digits(integer = 7, fraction = 4) BigDecimal quantity,
      @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal unitAmount) {
    @Override public String toString() { return "QuoteLineSave[redacted]"; }
  }
  /** revision is the value that was read, so a change made in Xero since then is never overwritten. */
  public record QuoteDocumentSave(@NotNull UUID operationId, @NotBlank @Size(max = 64) String revision,
      @NotNull LocalDate expiryDate, @NotNull @Size(min = 1, max = 50) List<@NotNull @Valid LineSave> lines) {}
}
