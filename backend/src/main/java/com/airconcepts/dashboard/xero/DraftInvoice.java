package com.airconcepts.dashboard.xero;

import com.airconcepts.dashboard.web.ApiFailure;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;

/** Immutable copy of the quote values required to construct a sales draft. */
public record DraftInvoice(UUID contactId, String customer, String quoteNumber, String reference, LocalDate date,
    String currency, String lineAmountTypes, UUID brandingThemeId, BigDecimal quoteTotal, List<Line> lines) {
  public record Line(String description, BigDecimal quantity, BigDecimal unitAmount, String itemCode,
      String accountCode, String taxType, BigDecimal discountRate, List<XeroQuoteClient.Tracking> tracking) {
    public Line { tracking=tracking==null?List.of():List.copyOf(tracking); }
    @Override public String toString() { return "InvoiceLine[redacted]"; }
  }
  public DraftInvoice { lines=List.copyOf(lines); }
  @Override public String toString() { return "DraftInvoice[redacted]"; }
  /** A stable, length-delimited digest of exactly the values being reviewed and sent. */
  public String fingerprint() {
    try {
      var digest=MessageDigest.getInstance("SHA-256");
      part(digest,contactId); part(digest,customer); part(digest,quoteNumber); part(digest,reference); part(digest,date);
      part(digest,currency); part(digest,lineAmountTypes); part(digest,brandingThemeId); part(digest,quoteTotal);
      part(digest,lines.size());
      for (var line : lines) {
        part(digest,line.description()); part(digest,line.quantity()); part(digest,line.unitAmount());
        part(digest,line.itemCode()); part(digest,line.accountCode()); part(digest,line.taxType()); part(digest,line.discountRate());
        part(digest,line.tracking().size());
        for (var tracking : line.tracking()) {
          part(digest,tracking.categoryId()); part(digest,tracking.optionId()); part(digest,tracking.name()); part(digest,tracking.option());
        }
      }
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable",impossible); }
  }
  private static void part(MessageDigest digest,Object value) {
    if (value==null) { digest.update(ByteBuffer.allocate(4).putInt(-1).array()); return; }
    var bytes=value.toString().getBytes(StandardCharsets.UTF_8);
    digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
  }
  public static DraftInvoice fromQuote(XeroQuoteClient.Quote quote, LocalDate date) {
    String lineAmountTypes = quote == null ? null : lineAmountTypes(quote.lineAmountTypes());
    if (quote==null || quote.contactId()==null || blank(quote.contactName()) || blank(quote.number())
        || quote.total()==null || blank(quote.currency()) || lineAmountTypes == null
        || quote.lines()==null || quote.lines().isEmpty() || date==null) throw incomplete();
    var lines=new ArrayList<Line>();
    for (var line : quote.lines()) {
      if (line==null || line.quantity()==null || line.unitAmount()==null) throw incomplete();
      lines.add(new Line(line.description(),line.quantity(),line.unitAmount(),line.itemCode(),line.accountCode(),line.taxType(),
          line.discountRate(),line.tracking()));
    }
    String reference=quote.number().strip();
    if (reference.codePointCount(0,reference.length())>255) reference=reference.substring(0,reference.offsetByCodePoints(0,255));
    return new DraftInvoice(quote.contactId(),quote.contactName(),quote.number(),reference,date,quote.currency(),
        lineAmountTypes,quote.brandingThemeId(),quote.total(),lines);
  }
  /**
   * A draft for a job with no quote. Every value is supplied or confirmed by the user; nothing is defaulted or invented
   * (GL-VJ-05). The total is the sum of quantity times unit amount before tax and discount, for the review screen only.
   */
  public static DraftInvoice fromBilling(UUID contactId, String customer, String jobReference, LocalDate date, String currency,
      String lineAmountTypes, List<Line> lines) {
    if (contactId==null || blank(customer) || date==null || blank(currency) || currency.strip().length()!=3
        || lines==null || lines.isEmpty() || lines.size()>100 || !List.of("Exclusive","Inclusive","NoTax").contains(lineAmountTypes))
      throw billingIncomplete();
    BigDecimal total=BigDecimal.ZERO;
    for (var line : lines) {
      if (line==null || blank(line.description()) || line.quantity()==null || line.quantity().signum()<=0
          || line.unitAmount()==null || line.unitAmount().signum()<0 || blank(line.accountCode()) || blank(line.taxType()))
        throw billingIncomplete();
      total=total.add(line.quantity().multiply(line.unitAmount()));
    }
    String reference=blank(jobReference)?null:jobReference.strip();
    if (reference==null) throw billingIncomplete();
    if (reference.codePointCount(0,reference.length())>255) reference=reference.substring(0,reference.offsetByCodePoints(0,255));
    return new DraftInvoice(contactId,customer.strip(),null,reference,date,currency.strip().toUpperCase(Locale.ROOT),lineAmountTypes,
        null,total,lines);
  }
  /**
   * FR-02: a draft for finance to price. It has one line with only a description; no quantity, amount, account, tax, currency
   * or tax basis is chosen for them (docs/spikes/fr-01-02-xero-unpriced-invoice-line.md).
   */
  public static DraftInvoice unpriced(UUID contactId, String customer, String reference, LocalDate date, String description) {
    if (contactId==null || blank(customer) || blank(reference) || reference.length()>255 || date==null || blank(description) || description.length()>MAX_LINE)
      throw new ApiFailure(HttpStatus.UNPROCESSABLE_ENTITY,"INVOICE_DETAILS_INCOMPLETE","The customer, reference or work description is missing for this invoice.");
    return new DraftInvoice(contactId,customer.strip(),null,reference,date,null,null,null,BigDecimal.ZERO,
        List.of(new Line(description,null,null,null,null,null,null,List.of())));
  }
  /** The line text for unpriced work: the issue, the site and when it was done. A long issue is cut so the site and date stay. */
  public static String workDescription(String issue, String site, String doneLabel, LocalDate done) {
    String rest="\nSite: "+site.strip().replaceAll("\\s*\\R\\s*",", ")+"\n"+doneLabel+": "+done.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy",Locale.ENGLISH));
    String text=issue.strip();
    int room=MAX_LINE-rest.length();
    return (text.length()<=room?text:text.substring(0,room-1).strip()+"…")+rest;
  }
  private static final int MAX_LINE=4000;
  private static ApiFailure billingIncomplete() { return new ApiFailure(HttpStatus.UNPROCESSABLE_ENTITY,"INVOICE_BILLING_INCOMPLETE","Enter the contact, currency and every line with its quantity, unit amount, account code and tax type."); }
  static String lineAmountTypes(String value) {
    if (value == null) return null;
    return switch (value.strip().toUpperCase(Locale.ROOT)) {
      case "EXCLUSIVE" -> "Exclusive";
      case "INCLUSIVE" -> "Inclusive";
      case "NOTAX", "NO_TAX" -> "NoTax";
      default -> null;
    };
  }
  private static boolean blank(String text) { return text==null || text.isBlank(); }
  private static ApiFailure incomplete() { return new ApiFailure(HttpStatus.CONFLICT,"QUOTE_INVOICE_DATA_INCOMPLETE","The quote is missing information needed to prepare an invoice."); }
}
