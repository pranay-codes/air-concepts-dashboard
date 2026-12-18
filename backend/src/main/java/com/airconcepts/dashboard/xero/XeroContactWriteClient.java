package com.airconcepts.dashboard.xero;

import com.airconcepts.dashboard.web.ProviderFailure;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.Clock;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.client.RestClient;

/**
 * Creates one contact with the documented create-only call, PUT /Contacts, which cannot change an existing contact.
 * Callers must search first and reserve an operation. Only {@link Rejected} means nothing was created; every other failure
 * is an unknown outcome. Not verified against a Xero organisation (docs/spikes/sr-xero-contact-create.md).
 */
public class XeroContactWriteClient {
  /**
   * `person` is the contact person's name and `address` the site address, written as the STREET address; `billingAddress` is
   * written as the POBOX address, which Xero uses for billing. All optional.
   */
  public record NewContact(String name, String email, String phone, String mobile, String person, String address,
      String billingAddress) {
    public NewContact(String name, String email, String phone, String mobile, String person, String address) {
      this(name, email, phone, mobile, person, address, null);
    }
    public NewContact(String name, String email, String phone, String mobile) { this(name, email, phone, mobile, null, null, null); }
    @Override public String toString() { return "NewContact[redacted]"; }
  }

  /** Xero refused the request as invalid, so no contact exists. Carries no provider text. */
  public static final class Rejected extends RuntimeException {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Envelope(@JsonProperty("Contacts") List<Created> contacts) {}
  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Created(@JsonProperty("ContactID") UUID id) {}
  private record Payload(@JsonValue Map<String, Object> value) {
    @Override public String toString() { return "ContactPayload[redacted]"; }
  }

  private final RestClient api;
  private final Clock clock;
  private final XeroForecastClient.Pacer pacer;

  public XeroContactWriteClient(RestClient api, Clock clock, XeroForecastClient.Pacer pacer) {
    this.api = Objects.requireNonNull(api);
    this.clock = Objects.requireNonNull(clock);
    this.pacer = Objects.requireNonNull(pacer);
  }

  public UUID create(TenantAccess access, NewContact contact, UUID operation) {
    Objects.requireNonNull(contact);
    Objects.requireNonNull(operation);
    XeroScopes.require(access.grantedScopes(), XeroScopes.CONTACTS_WRITE);
    var fields = new LinkedHashMap<String, Object>();
    fields.put("Name", contact.name());
    if (contact.email() != null) fields.put("EmailAddress", contact.email());
    var phones = new ArrayList<Map<String, String>>();
    if (contact.phone() != null) phones.add(Map.of("PhoneType", "DEFAULT", "PhoneNumber", contact.phone()));
    if (contact.mobile() != null) phones.add(Map.of("PhoneType", "MOBILE", "PhoneNumber", contact.mobile()));
    if (!phones.isEmpty()) fields.put("Phones", phones);
    if (contact.person() != null || contact.email() != null) {
      var person = new LinkedHashMap<String, Object>();
      if (contact.person() != null) {
        String[] words = contact.person().strip().split("\\s+", 2);
        person.put("FirstName", words[0]);
        if (words.length > 1) person.put("LastName", words[1]);
      }
      if (contact.email() != null) person.put("EmailAddress", contact.email());
      person.put("IncludeInEmails", contact.email() != null);
      fields.put("ContactPersons", List.of(person));
    }
    var addresses = new ArrayList<Map<String, Object>>();
    if (contact.address() != null) addresses.add(address("STREET", contact.address()));
    if (contact.billingAddress() != null) addresses.add(address("POBOX", contact.billingAddress()));
    if (!addresses.isEmpty()) fields.put("Addresses", addresses);
    pacer.await(access.tenantId());
    try {
      var response = XeroReadErrors.call(() -> api.put().uri("/api.xro/2.0/Contacts")
          .header(HttpHeaders.AUTHORIZATION, "Bearer " + access.accessToken())
          .header("xero-tenant-id", access.tenantId().toString())
          .header("Idempotency-Key", operation.toString())
          .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
          .body(new Payload(Map.of("Contacts", List.of(fields)))).retrieve().body(Envelope.class), clock);
      if (response == null || response.contacts() == null || response.contacts().size() != 1
          || response.contacts().getFirst() == null || response.contacts().getFirst().id() == null) {
        throw XeroReadErrors.malformed("contact creation did not return the new contact");
      }
      return response.contacts().getFirst().id();
    } catch (ProviderFailure failure) {
      if (failure.upstreamStatus() == 400) throw new Rejected();
      throw failure;
    }
  }

  private static Map<String, Object> address(String type, String text) {
    var lines = text.strip().split("\\R+");
    var address = new LinkedHashMap<String, Object>();
    address.put("AddressType", type);
    for (int i = 0; i < Math.min(lines.length, 4); i++) address.put("AddressLine" + (i + 1), lines[i].strip());
    return address;
  }
}
