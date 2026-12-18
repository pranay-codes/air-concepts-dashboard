package com.airconcepts.dashboard.xero;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** SR-INT-05: the one new Xero write. Synthetic server only. */
class XeroContactWriteClientTest {
  final RestClient.Builder builder = RestClient.builder().baseUrl("https://xero.example.invalid");
  final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  final Clock clock = Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC);
  final XeroContactWriteClient client = new XeroContactWriteClient(builder.build(), clock, tenant -> {});
  final UUID tenant = UUID.randomUUID(), operation = UUID.randomUUID(), contact = UUID.randomUUID();
  final TenantAccess access = new TenantAccess(UUID.randomUUID(), tenant, UUID.randomUUID(), "synthetic",
      Set.of("accounting.contacts", "accounting.contacts.read"));
  final XeroContactWriteClient.NewContact kiwi = new XeroContactWriteClient.NewContact("Kiwi Cafe", "owner@example.invalid", "09 000 0000", "021 000 000");

  @Test void srInt05_createsWithPutSoAnExistingContactCannotBeChanged() {
    server.expect(requestTo("https://xero.example.invalid/api.xro/2.0/Contacts"))
        .andExpect(method(HttpMethod.PUT))
        .andExpect(header("xero-tenant-id", tenant.toString()))
        .andExpect(header("Idempotency-Key", operation.toString()))
        .andExpect(jsonPath("$.Contacts.length()").value(1))
        .andExpect(jsonPath("$.Contacts[0].Name").value("Kiwi Cafe"))
        .andExpect(jsonPath("$.Contacts[0].EmailAddress").value("owner@example.invalid"))
        .andExpect(jsonPath("$.Contacts[0].Phones[0].PhoneType").value("DEFAULT"))
        .andExpect(jsonPath("$.Contacts[0].Phones[0].PhoneNumber").value("09 000 0000"))
        .andExpect(jsonPath("$.Contacts[0].Phones[1].PhoneType").value("MOBILE"))
        .andExpect(jsonPath("$.Contacts[0].Phones[1].PhoneNumber").value("021 000 000"))
        .andExpect(jsonPath("$.Contacts[0].ContactID").doesNotExist())
        .andRespond(withSuccess("{\"Contacts\":[{\"ContactID\":\"" + contact + "\",\"Name\":\"Kiwi Cafe\"}]}", MediaType.APPLICATION_JSON));
    assertThat(client.create(access, kiwi, operation)).isEqualTo(contact);
    server.verify();
  }

  @Test void def095_sendsTheContactPersonAndTheSiteAddressAsTheStreetAddress() {
    var full = new XeroContactWriteClient.NewContact("Starlink", "elon@example.invalid", null, "027 123 1234", "Elon Musk",
        "1 Grok Street, Tesla");
    server.expect(method(HttpMethod.PUT))
        .andExpect(jsonPath("$.Contacts[0].ContactPersons[0].FirstName").value("Elon"))
        .andExpect(jsonPath("$.Contacts[0].ContactPersons[0].LastName").value("Musk"))
        .andExpect(jsonPath("$.Contacts[0].ContactPersons[0].EmailAddress").value("elon@example.invalid"))
        .andExpect(jsonPath("$.Contacts[0].ContactPersons[0].IncludeInEmails").value(true))
        .andExpect(jsonPath("$.Contacts[0].Addresses[0].AddressType").value("STREET"))
        .andExpect(jsonPath("$.Contacts[0].Addresses[0].AddressLine1").value("1 Grok Street, Tesla"))
        .andRespond(withSuccess("{\"Contacts\":[{\"ContactID\":\"" + contact + "\",\"Name\":\"Starlink\"}]}", MediaType.APPLICATION_JSON));
    assertThat(client.create(access, full, operation)).isEqualTo(contact);
    server.verify();
  }

  @Test void def095_multiLineAddressesFillSeparateLinesAndNoPersonOrAddressSendsNeitherBlock() {
    var lined = new XeroContactWriteClient.NewContact("Kiwi", null, null, null, null, "Unit 2\n1 Queen Street\nAuckland");
    server.expect(method(HttpMethod.PUT))
        .andExpect(jsonPath("$.Contacts[0].Addresses[0].AddressLine2").value("1 Queen Street"))
        .andExpect(jsonPath("$.Contacts[0].Addresses[0].AddressLine3").value("Auckland"))
        .andExpect(jsonPath("$.Contacts[0].ContactPersons").doesNotExist())
        .andRespond(withSuccess("{\"Contacts\":[{\"ContactID\":\"" + contact + "\"}]}", MediaType.APPLICATION_JSON));
    server.expect(method(HttpMethod.PUT))
        .andExpect(jsonPath("$.Contacts[0].Addresses").doesNotExist())
        .andExpect(jsonPath("$.Contacts[0].ContactPersons").doesNotExist())
        .andRespond(withSuccess("{\"Contacts\":[{\"ContactID\":\"" + contact + "\"}]}", MediaType.APPLICATION_JSON));
    client.create(access, lined, operation);
    client.create(access, new XeroContactWriteClient.NewContact("Kiwi", null, null, null), operation);
    server.verify();
  }

  @Test void scBilling_sendsTheBillingAddressAsThePoBoxAddressBesideTheStreetAddress() {
    var both = new XeroContactWriteClient.NewContact("Kiwi", null, null, null, null, "1 Site Road", "9 Billing Street\nAuckland");
    server.expect(method(HttpMethod.PUT))
        .andExpect(jsonPath("$.Contacts[0].Addresses[0].AddressType").value("STREET"))
        .andExpect(jsonPath("$.Contacts[0].Addresses[0].AddressLine1").value("1 Site Road"))
        .andExpect(jsonPath("$.Contacts[0].Addresses[1].AddressType").value("POBOX"))
        .andExpect(jsonPath("$.Contacts[0].Addresses[1].AddressLine1").value("9 Billing Street"))
        .andExpect(jsonPath("$.Contacts[0].Addresses[1].AddressLine2").value("Auckland"))
        .andRespond(withSuccess("{\"Contacts\":[{\"ContactID\":\"" + contact + "\"}]}", MediaType.APPLICATION_JSON));
    client.create(access, both, operation);
    server.verify();
  }

  @Test void srInt05_onlyABadRequestIsAConfirmedRejection() {
    server.expect(method(HttpMethod.PUT)).andRespond(withBadRequest());
    assertThatThrownBy(() -> client.create(access, kiwi, operation)).isInstanceOf(XeroContactWriteClient.Rejected.class);
  }

  @Test void srInt05_aServerErrorOrUnreadableReplyLeavesTheOutcomeUnknown() {
    server.expect(method(HttpMethod.PUT)).andRespond(withServerError());
    server.expect(method(HttpMethod.PUT)).andRespond(withSuccess("{\"Contacts\":[]}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.create(access, kiwi, operation)).isInstanceOf(ProviderFailure.class);
    assertThatThrownBy(() -> client.create(access, kiwi, operation)).isInstanceOf(ProviderFailure.class);
  }

  @Test void srInt06_withoutTheWriteScopeNothingIsSent() {
    var readOnly = new TenantAccess(access.entityId(), tenant, access.grantId(), "synthetic", Set.of("accounting.contacts.read"));
    assertThatThrownBy(() -> client.create(readOnly, kiwi, operation)).isInstanceOf(ApiFailure.class);
    server.verify();
  }

  @Test void srInt05_theContactIsNeverPrinted() {
    assertThat(kiwi.toString()).doesNotContain("Kiwi", "owner@", "021");
  }

  @Test void srInt05_theMockCreatesOnceAndRefusesADuplicateName() {
    var contacts = new MockXeroContactClient(builder.build(), clock, t -> {});
    var mock = new MockXeroContactWriteClient(builder.build(), clock, t -> {}, contacts);
    var id = mock.create(access, kiwi, operation);
    assertThat(contacts.search(access, "kiwi")).extracting(XeroContactClient.Contact::id).containsExactly(id);
    assertThatThrownBy(() -> mock.create(access, kiwi, UUID.randomUUID())).isInstanceOf(XeroContactWriteClient.Rejected.class);
  }
}
