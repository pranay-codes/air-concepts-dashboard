package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VworkCustomerClientTest {
  private final VworkCredential credential = new VworkCredential("synthetic");

  @Test void glCustomer_listReadsEveryPageBeforeMatching() {
    var client = new VworkLiveClient((uri, headers) -> {
      int page = uri.getRawQuery().contains("page=2") ? 2 : 1;
      String xml = "<customers current_page=\"" + page + "\" per_page=\"1\" total_pages=\"2\" total_entries=\"2\">"
          + "<customer><id>" + page + "</id><name>" + (page == 1 ? "Other" : "Example Ltd") + "</name></customer></customers>";
      return new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
    }, Clock.systemUTC());
    assertThat(client.customers(credential)).extracting(VworkClient.Customer::name).containsExactly("Other", "Example Ltd");
  }

  @Test void glCustomer_inconsistentPaginationCannotBeTreatedAsNoMatch() {
    var client = new VworkLiveClient((uri, headers) -> {
      int page = uri.getRawQuery().contains("page=2") ? 2 : 1;
      String xml = "<customers current_page=\"" + page + "\" per_page=\"1\" total_pages=\"2\" total_entries=\""
          + (page == 1 ? 2 : 3) + "\"><customer><id>" + page + "</id><name>Other</name></customer></customers>";
      return new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
    }, Clock.systemUTC());
    assertThatThrownBy(() -> client.customers(credential)).isInstanceOf(VworkFailure.class);
  }

  @Test void glCustomer_createEscapesFieldsAndReturnsVworkId() {
    VworkLiveClient.Transport transport = new VworkLiveClient.Transport() {
      public VworkLiveClient.Response send(java.net.URI uri, Map<String, String> headers) { throw new AssertionError(); }
      public VworkLiveClient.Response send(String method, java.net.URI uri, byte[] body, Map<String, String> headers) {
        assertThat(method).isEqualTo("POST");
        assertThat(uri.getPath()).endsWith("/customers.xml");
        assertThat(new String(body, StandardCharsets.UTF_8)).contains("<name>Example &amp; Co</name>", "<third_party_id>external-id</third_party_id>")
            .doesNotContain("<lat>", "<lng>");
        return new VworkLiveClient.Response(201, Map.of(), "<customer><id>23</id><name>Example &amp; Co</name></customer>".getBytes(StandardCharsets.UTF_8));
      }
    };
    var client = new VworkLiveClient(transport, Clock.systemUTC());
    assertThat(client.createCustomer(credential, "Example & Co", "external-id", "Alex", "555", "Example Street").id()).isEqualTo("23");
  }

  @Test void glCustomer_jobUsesVworkCustomerId() {
    var draft = new VworkClient.NewJob("J-1", "1", "Work", java.util.List.of())
        .withCustomerThirdPartyId("123");
    assertThat(new String(VworkLiveClient.clonePayload(draft), StandardCharsets.UTF_8))
        .contains("<customer_id>123</customer_id>").doesNotContain("customer_third_party_id");
  }
}
