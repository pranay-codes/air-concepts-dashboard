package com.airconcepts.dashboard.vworkjobs;

import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Deep links to the provider records. The Xero formats follow the deep-link pattern used by Xero's own developer tooling and
 * open in the user's current Xero organisation (the organisation short code is not stored); the vWork job URL is only built
 * when an administrator supplies the template, because vWork documents no job URL format.
 */
@Component
public class ExternalLinks {
  private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9_-]{1,120}");
  private final String vworkTemplate;
  public ExternalLinks(@Value("${dashboard.vwork.job-url-template:}") String vworkTemplate) {
    this.vworkTemplate = vworkTemplate == null || !vworkTemplate.startsWith("https://") || !vworkTemplate.contains("{id}") ? "" : vworkTemplate;
  }
  public static ExternalLinks withoutVwork() { return new ExternalLinks(""); }
  public String xeroInvoice(UUID invoiceId) {
    return invoiceId == null ? null : "https://go.xero.com/app/invoicing/view/" + invoiceId;
  }
  public String xeroQuote(UUID quoteId) {
    return quoteId == null ? null : "https://go.xero.com/app/quotes/view/" + quoteId;
  }
  public String vworkJob(String vworkJobId) {
    if (vworkTemplate.isEmpty() || vworkJobId == null || !SAFE_ID.matcher(vworkJobId).matches()) return null;
    return vworkTemplate.replace("{id}", vworkJobId);
  }
}
