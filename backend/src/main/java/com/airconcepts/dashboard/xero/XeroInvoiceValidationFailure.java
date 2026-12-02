package com.airconcepts.dashboard.xero;

import com.airconcepts.dashboard.web.ApiFailure;
import java.text.Normalizer;
import java.util.List;
import org.springframework.http.HttpStatus;

/** A definite Xero validation rejection: no invoice identity was returned, so the write did not create a draft. */
public final class XeroInvoiceValidationFailure extends ApiFailure {
  private final List<String> validationErrors;

  public XeroInvoiceValidationFailure(List<String> messages) {
    this(sanitise(messages), true);
  }

  private XeroInvoiceValidationFailure(List<String> safe, boolean ignored) {
    super(HttpStatus.UNPROCESSABLE_ENTITY, "XERO_INVOICE_VALIDATION_FAILED", detail(safe));
    this.validationErrors = safe;
  }

  public List<String> validationErrors() { return validationErrors; }

  private static List<String> sanitise(List<String> messages) {
    if (messages == null) return List.of();
    return messages.stream().filter(message -> message != null && !message.isBlank()).map(message ->
        Normalizer.normalize(message, Normalizer.Form.NFC).replaceAll("[\\p{Cc}\\p{Cf}]", " ")
            .replaceAll("\\s+", " ").strip()).filter(message -> !message.isEmpty()).map(message ->
        message.length() > 240 ? message.substring(0, 240) : message).distinct().limit(5).toList();
  }

  private static String detail(List<String> errors) {
    if (errors.isEmpty()) return "Xero rejected the draft invoice. Correct the invoice details and try again.";
    return "Xero rejected the draft invoice: " + String.join("; ", errors);
  }
}
