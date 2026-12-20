package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.security.Role;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Deep links to the provider records. Quote and invoice links open Xero's edit page (DEF-011, DEF-012); the path is inferred
 * from Xero's published view links and is unverified (docs/spikes/def-011-012-xero-edit-deeplinks.md). Without an organisation
 * short code they open in the user's current Xero organisation; the vWork job URL comes from a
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
  public String xeroQuote(UUID quoteId) {
    return xeroEdit(null, "quotes", quoteId);
  }
  /** DEF-004: Standard users have no Xero quote access, so they are shown the quote number without a link. */
  public String xeroQuote(UUID quoteId, Role role) {
    return xeroQuote(null, quoteId, role);
  }
  public String xeroQuote(String shortCode, UUID quoteId, Role role) {
    return role == Role.STANDARD_USER ? null : xeroEdit(shortCode, "quotes", quoteId);
  }
  /** DEF-011: only a Director or Financial Admin is offered the link to edit an invoice. */
  public String xeroInvoice(UUID invoiceId, Role role) {
    return xeroInvoice(null, invoiceId, role);
  }
  public String xeroInvoice(String shortCode, UUID invoiceId, Role role) {
    return role != null && role.fullAccess() || role == Role.FINANCIAL_ADMIN ? xeroEdit(shortCode, "invoicing", invoiceId) : null;
  }
  private static String xeroEdit(String shortCode, String area, UUID id) {
    if (id == null) return null;
    String organisation = shortCode != null && SHORT_CODE.matcher(shortCode).matches() ? shortCode + "/" : "";
    return "https://go.xero.com/app/" + organisation + area + "/edit/" + id;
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
