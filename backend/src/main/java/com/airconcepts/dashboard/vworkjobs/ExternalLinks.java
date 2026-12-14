package com.airconcepts.dashboard.vworkjobs;

import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Deep links to the provider records. The Xero formats follow the deep-link pattern used by Xero's own developer tooling and
 * open in the user's current Xero organisation (the organisation short code is not stored); the vWork job URL comes from a
 * template, because vWork documents no job URL format. Configuration defaults it to the web app's job page (DEF-007).
 */
@Component
public class ExternalLinks {
  private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9_-]{1,120}");
  private static final Pattern SHORT_CODE = Pattern.compile("!?[A-Za-z0-9_-]{1,32}");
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
  /** DEF-004: Standard users have no Xero quote access, so they are shown the quote number without a link. */
  public String xeroQuote(UUID quoteId, com.airconcepts.dashboard.security.Role role) {
    return role == com.airconcepts.dashboard.security.Role.STANDARD_USER ? null : xeroQuote(quoteId);
  }
  /**
   * SR-FR-28: the documented contact link, which names the organisation by its short code so it cannot open another one.
   * Null without a well-formed short code (docs/spikes/sr-xero-contact-deeplink.md).
   */
  public String xeroContact(String shortCode, UUID contactId) {
    if (contactId == null || shortCode == null || !SHORT_CODE.matcher(shortCode).matches()) return null;
    return "https://go.xero.com/app/" + shortCode + "/contacts/contact/" + contactId;
  }
  public String vworkJob(String vworkJobId) {
    if (vworkTemplate.isEmpty() || vworkJobId == null || !SAFE_ID.matcher(vworkJobId).matches()) return null;
    return vworkTemplate.replace("{id}", vworkJobId);
  }
}
