package com.airconcepts.dashboard.workitems.operations;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.vwork.VworkTemplatesRepository;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.xero.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Builds a price-free draft from authorised Xero reads. */
@Service
public class VworkJobDraftService {
  @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
  @io.swagger.v3.oas.annotations.media.Schema(name="CreateJobDraft", requiredProperties={"entityId","itemId","version","quoteNumber","scope","templates","missingFields"})
  public record Draft(UUID entityId, UUID itemId, int version, String reference, String quoteNumber, String customer,
      String contactPerson, String phone, String siteAddress, List<VworkClient.ScopeLine> scope,
      List<VworkTemplatesRepository.Template> templates, String defaultTemplate, Set<String> missingFields,
      com.airconcepts.dashboard.vwork.VworkContactDetails contactDetails) {
    public Draft(UUID entityId, UUID itemId, int version, String reference, String quoteNumber, String customer,
        String contactPerson, String phone, String siteAddress, List<VworkClient.ScopeLine> scope,
        List<VworkTemplatesRepository.Template> templates, String defaultTemplate, Set<String> missingFields) {
      this(entityId,itemId,version,reference,quoteNumber,customer,contactPerson,phone,siteAddress,scope,templates,defaultTemplate,missingFields,null);
    }
    public Draft { scope = List.copyOf(scope); templates = List.copyOf(templates); missingFields = Set.copyOf(missingFields); }
    @Override public String toString() { return "VworkJobDraft[redacted]"; }
  }
  private final VworkJobDraftContext contexts;
  private final XeroConnectionService connections;
  private final XeroQuoteClient quotes;
  private final XeroContactClient contacts;
  public VworkJobDraftService(VworkJobDraftContext contexts, XeroConnectionService connections,
      XeroQuoteClient quotes, XeroContactClient contacts) {
    this.contexts=contexts; this.connections=connections; this.quotes=quotes; this.contacts=contacts;
  }
  public Draft draft(CurrentUser user, UUID entity, UUID item) {
    return build(entity, item, () -> contexts.load(user, entity, item), () -> connections.authorisedAccess(user, entity));
  }
  /** DEF-005: the same price-free draft for the system's automatic job, read with the entity's own Xero connection. */
  public Draft systemDraft(UUID entity, UUID item) {
    return build(entity, item, () -> contexts.loadSystem(entity, item), () -> connections.systemAccess(entity));
  }
  private Draft build(UUID entity, UUID item, java.util.function.Supplier<VworkJobDraftContext.Context> load,
      java.util.function.Supplier<TenantAccess> authorise) {
    var context = load.get();
    var access = authorise.get();
    XeroScopes.require(access.grantedScopes(), XeroScopes.QUOTES_READ);
    var quote = quotes.detail(access, context.quoteId());
    if (quote.status() != XeroQuoteClient.Status.ACCEPTED) throw changed();
    XeroContactClient.Contact contact = null;
    if (quote.contactId() != null) {
      var current = sameAccess(access, authorise.get());
      XeroScopes.require(current.grantedScopes(), XeroScopes.CONTACTS_READ);
      contact = contacts.detail(current, quote.contactId());
    }
    var finalAccess = sameAccess(access, authorise.get());
    if (quote.contactId() != null) XeroScopes.require(finalAccess.grantedScopes(), XeroScopes.CONTACTS_READ);
    if (!context.equals(load.get())) throw changed();
    var scope = quote.lines() == null ? List.<VworkClient.ScopeLine>of() : quote.lines().stream()
        .filter(Objects::nonNull).map(line -> new VworkClient.ScopeLine(line.description(),
            line.quantity() == null ? null : line.quantity().stripTrailingZeros().toPlainString())).toList();
    var customer = contact == null ? quote.contactName() : contact.name();
    String person = contact == null ? null : person(contact);
    String phone = contact == null ? null : phone(contact);
    String siteAddress = !blank(context.requestSiteAddress()) ? context.requestSiteAddress()
        : contact == null ? null : streetAddress(contact);
    String reference = blank(context.reference()) ? context.quoteNumber() : context.reference();
    String defaultTemplate = context.templates().stream().filter(VworkTemplatesRepository.Template::isDefault)
        .map(VworkTemplatesRepository.Template::templateRef).findFirst().orElse(null);
    Set<String> missing = new LinkedHashSet<>();
    if (blank(reference)) missing.add("reference");
    if (blank(customer)) missing.add("customer");
    if (blank(person)) missing.add("contactPerson");
    if (blank(phone)) missing.add("phone");
    if (blank(siteAddress)) missing.add("siteAddress");
    if (scope.isEmpty() || scope.stream().noneMatch(line -> !blank(line.description()) && !blank(line.quantity()))) missing.add("scope");
    if (blank(defaultTemplate)) missing.add("templateRef");
    return new Draft(entity,item,context.version(),reference,context.quoteNumber(),customer,person,phone,siteAddress,
        scope,context.templates(),defaultTemplate,missing,contact == null ? null : contactDetails(contact));
  }
  private static TenantAccess sameAccess(TenantAccess expected, TenantAccess actual) {
    if (actual == null || !expected.entityId().equals(actual.entityId()) || !expected.tenantId().equals(actual.tenantId())
        || !expected.grantId().equals(actual.grantId())) throw changed();
    XeroScopes.require(actual.grantedScopes(), XeroScopes.QUOTES_READ);
    return actual;
  }
  private static String person(XeroContactClient.Contact contact) {
    var primary = join(contact.firstName(),contact.lastName());
    if (!blank(primary)) return primary;
    if (contact.persons() != null) for (var p : contact.persons()) {
      if (p != null) { var name=join(p.firstName(),p.lastName()); if (!blank(name)) return name; }
    }
    return join(contact.firstName(),contact.lastName());
  }
  private static String phone(XeroContactClient.Contact contact) {
    if (contact.phones() == null) return null;
    for (String type : List.of("DEFAULT", "MOBILE")) for (var p : contact.phones())
      if (p != null && type.equalsIgnoreCase(p.type()) && !blank(p.number())) return join(p.countryCode(),p.areaCode(),p.number());
    return null;
  }
  private static String streetAddress(XeroContactClient.Contact contact) {
    return address(contact, "STREET");
  }
  private static String address(XeroContactClient.Contact contact, String type) {
    if (contact.addresses() == null) return null;
    for (var address : contact.addresses()) {
      if (address != null && type.equalsIgnoreCase(address.type())) {
        return Arrays.stream(new String[] {address.line1(), address.line2(), address.line3(), address.line4(),
            address.city(), address.region(), address.postalCode(), address.country()})
            .filter(value -> !blank(value)).map(String::strip).reduce((a,b) -> a + ", " + b).orElse(null);
      }
    }
    return null;
  }
  private static com.airconcepts.dashboard.vwork.VworkContactDetails contactDetails(XeroContactClient.Contact contact) {
    var extra = new StringBuilder();
    if (!blank(contact.email())) extra.append("Primary email: ").append(contact.email()).append('\n');
    if (contact.persons() != null) for (var p : contact.persons()) {
      extra.append("Contact person: ").append(Objects.toString(join(p.firstName(),p.lastName()), ""));
      if (!blank(p.email())) extra.append(" — ").append(p.email());
      extra.append('\n');
    }
    if (contact.phones() != null) for (var p : contact.phones()) {
      if (!blank(p.number())) extra.append(Objects.toString(p.type(), "Phone")).append(": ")
          .append(join(p.countryCode(),p.areaCode(),p.number())).append('\n');
    }
    if (contact.addresses() != null) for (var a : contact.addresses()) {
      var formatted = join(a.attentionTo(), a.line1(),a.line2(),a.line3(),a.line4(),a.city(),a.region(),a.postalCode(),a.country());
      if (!blank(formatted)) extra.append(Objects.toString(a.type(), "Address")).append(": ").append(formatted).append('\n');
    }
    String email=contact.email();
    if (blank(email) && contact.persons() != null) email=contact.persons().stream().map(XeroContactClient.Person::email)
        .filter(value -> !blank(value)).findFirst().orElse(null);
    return new com.airconcepts.dashboard.vwork.VworkContactDetails(contact.firstName(),contact.lastName(),email,
        typedPhone(contact,"MOBILE"),typedPhone(contact,"FAX"),address(contact,"POBOX"),address(contact,"STREET"),extra.toString().strip());
  }
  private static String typedPhone(XeroContactClient.Contact contact, String type) {
    if (contact.phones() == null) return null;
    return contact.phones().stream().filter(p -> type.equalsIgnoreCase(p.type()) && !blank(p.number()))
        .map(p -> join(p.countryCode(),p.areaCode(),p.number())).findFirst().orElse(null);
  }
  private static String join(String... values) {
    String result=Arrays.stream(values).filter(value -> !blank(value)).map(String::strip).reduce((a,b) -> a+" "+b).orElse("");
    return result.isEmpty() ? null : result;
  }
  private static boolean blank(String value) { return value == null || value.isBlank(); }
  private static ApiFailure changed() { return new ApiFailure(HttpStatus.CONFLICT, "WORK_ITEM_CHANGED", "The job or Xero connection changed. Refresh and try again."); }
}
