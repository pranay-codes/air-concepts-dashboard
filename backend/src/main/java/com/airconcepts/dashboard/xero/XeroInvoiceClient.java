package com.airconcepts.dashboard.xero;

import com.airconcepts.dashboard.invoices.*;
import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.web.ApiFailure;
import com.fasterxml.jackson.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.http.*;
import org.springframework.web.client.*;

/** Accounting reads only. The caller supplies an authorised server-side tenant context. */
public class XeroInvoiceClient {
  private final RestClient api;
  private final Clock clock;
  private final XeroForecastClient.Pacer pacer;
  private static final int DAILY_RESERVE = 150;
  private static final Duration BUDGET_RECHECK = Duration.ofMinutes(15);
  private final Map<UUID, DailyBudget> dailyBudgets = new ConcurrentHashMap<>();
  private static final class DailyBudget { Integer remaining; Instant checkedAt; }
  private static final Pattern XERO_DATE = Pattern.compile("/Date\\((-?\\d+)(?:[+-]\\d{4})?\\)/");

  public XeroInvoiceClient(RestClient api, Clock clock) { this(api, clock, tenant -> {}); }
  public XeroInvoiceClient(RestClient api, Clock clock, XeroForecastClient.Pacer pacer) {
    this.api = api; this.clock = clock; this.pacer = Objects.requireNonNull(pacer);
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Envelope(@JsonProperty("Invoices") List<InvoiceBody> invoices, Pagination pagination) {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Pagination(Integer page, Integer pageSize, Integer pageCount, Long itemCount) {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Contact(@JsonProperty("Name") String name, @JsonProperty("ContactID") UUID id) {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record InvoiceBody(@JsonProperty("InvoiceID") UUID id, @JsonProperty("Type") InvoiceType type,
      @JsonProperty("InvoiceNumber") String number, @JsonProperty("Reference") String reference,
      @JsonProperty("Contact") Contact contact, @JsonProperty("DateString") String dateString,
      @JsonProperty("Date") String date, @JsonProperty("DueDateString") String dueString,
      @JsonProperty("DueDate") String due, @JsonProperty("Total") BigDecimal total,
      @JsonProperty("AmountDue") BigDecimal amountDue, @JsonProperty("CurrencyCode") String currency,
      @JsonProperty("Status") InvoiceStatus status, @JsonProperty("SubTotal") BigDecimal subtotal,
      @JsonProperty("TotalTax") BigDecimal tax, @JsonProperty("AmountPaid") BigDecimal paid,
      @JsonProperty("AmountCredited") BigDecimal credited, @JsonProperty("LineItems") List<LineBody> lines,
      @JsonProperty("Payments") List<PaymentBody> payments, @JsonProperty("LineAmountTypes") String taxBasis,
      @JsonProperty("SentToContact") Boolean sentToContact) {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record LineBody(@JsonProperty("Description") String description, @JsonProperty("Quantity") BigDecimal quantity,
      @JsonProperty("UnitAmount") BigDecimal unit, @JsonProperty("LineAmount") BigDecimal amount,
      @JsonProperty("TaxAmount") BigDecimal tax) {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record PaymentBody(@JsonProperty("PaymentID") UUID id, @JsonProperty("Date") String date,
      @JsonProperty("Amount") BigDecimal amount, @JsonProperty("Reference") String reference) {}

  public InvoiceViews.Page list(TenantAccess access, InvoiceQuery query) {
    var filter = XeroInvoiceQuery.from(query, InvoiceDates.today(clock));
    var body = call(api.get().uri(b -> b.path("/api.xro/2.0/Invoices")
        .queryParam("where", "{where}").queryParam("order", "{order}")
        .queryParam("page", filter.page()).queryParam("pageSize", filter.pageSize())
        .build(Map.of("where", filter.where(), "order", filter.order()))), access);
    return checkedPage(body, query.type(), query.page(), query.pageSize());
  }

  /** SearchTerm is documented to search invoice number and reference; callers filter references locally. */
  public InvoiceViews.Page searchReference(TenantAccess access, String term, int page) {
    return searchReference(access,term,page,false);
  }
  public InvoiceViews.Page searchReference(TenantAccess access, String term, int page, boolean reserveDailyBudget) {
    if (term == null || term.isBlank() || term.length() > 200 || term.chars().anyMatch(Character::isISOControl) || page < 1)
      throw new IllegalArgumentException("A printable search term and positive page are required");
    XeroScopes.require(access.grantedScopes(), XeroScopes.QUOTES_READ);
    pacer.await(access.tenantId());
    var body = call(api.get().uri(b -> b.path("/api.xro/2.0/Invoices")
        .queryParam("where", "{where}").queryParam("SearchTerm", "{term}")
        .queryParam("page", page).queryParam("pageSize", 100)
        .build(Map.of("where", "Type==\"ACCREC\"", "term", term))), access, reserveDailyBudget);
    return checkedPage(body, InvoiceType.ACCREC, page, 100);
  }

  private InvoiceViews.Page checkedPage(Envelope body, InvoiceType type, int page, int pageSize) {
    var p = body.pagination();
    if (p == null || p.page() == null || p.pageSize() == null || p.pageCount() == null || p.itemCount() == null
        || p.page() != page || p.pageSize() != pageSize || p.itemCount() < 0 || p.pageCount() < 0) throw malformed();
    long pages = p.itemCount() / p.pageSize() + (p.itemCount() % p.pageSize() == 0 ? 0 : 1);
    if (p.pageCount() != pages && !(pages == 0 && p.pageCount() == 1)) throw malformed();
    long expected = Math.max(0L, Math.min(p.pageSize(), p.itemCount() - ((long) p.page() - 1) * p.pageSize()));
    if (body.invoices().size() != expected) throw malformed();
    var ids = new HashSet<UUID>();
    var rows = body.invoices().stream().map(i -> {
      var row = summary(i, type);
      if (!ids.add(row.id())) throw malformed();
      return row;
    }).toList();
    return new InvoiceViews.Page(rows, p.page(), p.pageSize(), p.pageCount(), p.itemCount());
  }

  public InvoiceViews.Detail detail(TenantAccess access, InvoiceType type, UUID id) {
    var body = call(api.get().uri("/api.xro/2.0/Invoices/{id}?unitdp=4", id), access);
    if (body.invoices().size() != 1) throw malformed();
    var i = body.invoices().getFirst();
    var summary = summary(i, type);
    if (!id.equals(summary.id()) || i.lines() == null) throw malformed();
    var lines = i.lines().stream().map(line -> {
      if (line == null) throw malformed();
      return new InvoiceViews.Line(line.description(), line.quantity(), line.unit(), line.amount(), line.tax());
    }).toList();
    var payments = i.payments() == null ? List.<InvoiceViews.Payment>of() : i.payments().stream().map(p -> {
      if (p == null || p.id() == null || p.amount() == null) throw malformed();
      return new InvoiceViews.Payment(p.id(), date(p.date(), false), p.amount(), p.reference());
    }).toList();
    InvoiceViews.TaxBasis taxBasis = i.taxBasis() == null ? null : switch (i.taxBasis()) {
      case "Exclusive" -> InvoiceViews.TaxBasis.EXCLUSIVE;
      case "Inclusive" -> InvoiceViews.TaxBasis.INCLUSIVE;
      case "NoTax" -> InvoiceViews.TaxBasis.NO_TAX;
      default -> throw malformed();
    };
    return new InvoiceViews.Detail(summary, i.subtotal(), i.tax(), i.paid(), i.credited(), lines, payments, taxBasis);
  }

  /** Minimal linked-invoice observation; a sent flag is not proof of every Xero send path. */
  public record WorkflowInvoice(UUID id, String number, InvoiceStatus status, BigDecimal total,
      BigDecimal amountDue, LocalDate dueDate, Boolean sentToContact, String reference, UUID contactId, LocalDate date) {
    public WorkflowInvoice(UUID id, String number, InvoiceStatus status, BigDecimal total,
        BigDecimal amountDue, LocalDate dueDate, Boolean sentToContact, String reference, UUID contactId) {
      this(id,number,status,total,amountDue,dueDate,sentToContact,reference,contactId,null);
    }
    public WorkflowInvoice(UUID id, String number, InvoiceStatus status, BigDecimal total,
        BigDecimal amountDue, LocalDate dueDate, Boolean sentToContact) {
      this(id,number,status,total,amountDue,dueDate,sentToContact,null,null,null);
    }
    public WorkflowInvoice(UUID id, String number, InvoiceStatus status, BigDecimal total,
        BigDecimal amountDue, LocalDate dueDate, Boolean sentToContact, String reference) {
      this(id,number,status,total,amountDue,dueDate,sentToContact,reference,null,null);
    }
  }

  public WorkflowInvoice workflowInvoice(TenantAccess access, UUID id) {
    return workflowInvoice(access,id,false);
  }
  public WorkflowInvoice workflowInvoice(TenantAccess access, UUID id, boolean reserveDailyBudget) {
    Objects.requireNonNull(id);
    XeroScopes.require(access.grantedScopes(), XeroScopes.QUOTES_READ);
    pacer.await(access.tenantId());
    var body = call(api.get().uri("/api.xro/2.0/Invoices/{id}", id), access, reserveDailyBudget);
    if (body.invoices().size() != 1) throw malformed();
    var invoice = body.invoices().getFirst();
    if (invoice == null || !id.equals(invoice.id())) throw malformed();
    return workflow(invoice);
  }

  public record ChangedInvoices(List<WorkflowInvoice> invoices, boolean more) {}
  private static final DateTimeFormatter MODIFIED = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC);

  /** GL-XB-03: one page of sales invoices created or modified since the given time, up to 100 per page. */
  public ChangedInvoices salesInvoices(TenantAccess access, Instant modifiedSince, int page) {
    XeroScopes.require(access.grantedScopes(), XeroScopes.QUOTES_READ);
    pacer.await(access.tenantId());
    var request = api.get().uri(b -> b.path("/api.xro/2.0/Invoices").queryParam("where", "{where}")
        .queryParam("order", "{order}").queryParam("page", page)
        .build(Map.of("where", "Type==\"ACCREC\"", "order", "UpdatedDateUTC ASC")));
    request.header("If-Modified-Since", MODIFIED.format(modifiedSince));
    var body = call(request, access);
    var rows = body.invoices().stream().map(this::workflow).toList();
    var pages = body.pagination() == null ? null : body.pagination().pageCount();
    return new ChangedInvoices(rows, pages == null ? rows.size() == 100 : page < pages);
  }

  /** GL-XB-03: up to 100 sales invoices in one read. An ID Xero does not return is simply absent. */
  public List<WorkflowInvoice> salesInvoicesById(TenantAccess access, List<UUID> ids) {
    if (ids.isEmpty() || ids.size() > 100) throw new IllegalArgumentException("Between 1 and 100 invoice IDs are required");
    XeroScopes.require(access.grantedScopes(), XeroScopes.QUOTES_READ);
    pacer.await(access.tenantId());
    String joined = String.join(",", ids.stream().map(UUID::toString).toList());
    var rows = call(api.get().uri("/api.xro/2.0/Invoices?IDs={ids}", joined), access).invoices().stream().map(this::workflow).toList();
    if (rows.stream().anyMatch(row -> !ids.contains(row.id()))) throw malformed();
    return rows;
  }

  private WorkflowInvoice workflow(InvoiceBody invoice) {
    if (invoice == null || invoice.id() == null || invoice.type() != InvoiceType.ACCREC || invoice.status() == null) throw malformed();
    return new WorkflowInvoice(invoice.id(),invoice.number(),invoice.status(),invoice.total(),invoice.amountDue(),
        date(invoice.dueString() != null ? invoice.dueString() : invoice.due(), true),invoice.sentToContact(),invoice.reference(),
        invoice.contact()==null ? null : invoice.contact().id(),
        date(invoice.dateString() != null ? invoice.dateString() : invoice.date(), true));
  }

  private InvoiceViews.Summary summary(InvoiceBody i, InvoiceType type) {
    if (i == null || i.id() == null || i.type() != type || i.contact() == null
        || i.contact().name() == null || i.status() == null) throw malformed();
    LocalDate date = date(i.dateString() != null ? i.dateString() : i.date(), false);
    LocalDate due = date(i.dueString() != null ? i.dueString() : i.due(), true);
    return new InvoiceViews.Summary(i.id(), i.type(), i.number(), i.reference(), i.contact().name(), date, due,
        i.total(), i.amountDue(), i.currency(), i.status(),
        InvoiceDates.isOverdue(i.status(), due, i.amountDue(), InvoiceDates.today(clock)), null);
  }

  private Envelope call(RestClient.RequestHeadersSpec<?> request, TenantAccess access) {
      var body = XeroReadErrors.call(() -> request.header(HttpHeaders.AUTHORIZATION, "Bearer " + access.accessToken())
          .header("xero-tenant-id", access.tenantId().toString()).accept(MediaType.APPLICATION_JSON)
          .retrieve().body(Envelope.class), clock);
      if (body == null || body.invoices() == null) throw malformed();
      return body;
  }
  private Envelope call(RestClient.RequestHeadersSpec<?> request, TenantAccess access, boolean reserveDailyBudget) {
    if (!reserveDailyBudget) return call(request,access);
    var budget=dailyBudgets.computeIfAbsent(access.tenantId(),ignored -> new DailyBudget());
    synchronized (budget) {
      if (budget.checkedAt!=null && clock.instant().isBefore(budget.checkedAt.plus(BUDGET_RECHECK))) {
        if (budget.remaining==null) throw budgetFailure("XERO_DAILY_BUDGET_UNAVAILABLE");
        if (budget.remaining<=DAILY_RESERVE) throw budgetFailure("XERO_DAILY_BUDGET_RESERVED");
      }
      var response=XeroReadErrors.call(() -> request.header(HttpHeaders.AUTHORIZATION,"Bearer " + access.accessToken())
          .header("xero-tenant-id",access.tenantId().toString()).accept(MediaType.APPLICATION_JSON)
          .retrieve().toEntity(Envelope.class),clock);
      budget.checkedAt=clock.instant();
      try {
        String value=response.getHeaders().getFirst("X-DayLimit-Remaining");
        budget.remaining=value==null ? null : Integer.valueOf(value);
        if (budget.remaining!=null && budget.remaining<0) budget.remaining=null;
      } catch (NumberFormatException invalid) { budget.remaining=null; }
      if (budget.remaining==null) throw budgetFailure("XERO_DAILY_BUDGET_UNAVAILABLE");
      var body=response.getBody();
      if (body==null || body.invoices()==null) throw malformed();
      return body;
    }
  }
  private static ApiFailure budgetFailure(String code) {
    return new ApiFailure(HttpStatus.TOO_MANY_REQUESTS,code,"Xero's daily request budget needs attention. Retry later.");
  }

  private static LocalDate date(String value, boolean optional) {
    if (value == null && optional) return null;
    if (value == null) throw malformed();
    try {
      var matcher = XERO_DATE.matcher(value);
      if (matcher.matches()) return BusinessTime.dateOf(Instant.ofEpochMilli(Long.parseLong(matcher.group(1))));
      if (value.length() == 10) return LocalDate.parse(value);
      return LocalDateTime.parse(value, DateTimeFormatter.ISO_DATE_TIME).toLocalDate();
    } catch (RuntimeException invalid) { throw malformed(); }
  }

  private static ProviderFailure malformed() {
    return XeroReadErrors.malformed();
  }
}
