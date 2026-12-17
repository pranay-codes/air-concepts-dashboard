package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class VworkSiteAssetTest {
  private final VworkCredential credential = new VworkCredential("synthetic");
  private final MockVworkClient client = new MockVworkClient();
  private final VworkSiteAssets assets = new VworkSiteAssets();

  private String resolve(String group, String customer, String address) {
    return assets.resolve(client, credential, group, customer, address, () -> "Synthetic entity");
  }
  private void existing(String id, String name, String address, Set<String> groups, String customer, boolean enabled) {
    client.addAsset(new VworkClient.Asset(id, name, address, groups, customer, enabled));
  }

  @Test void def085_oneAssetPerSiteWhateverTheCustomer() {
    String first = resolve("9001", "1", "12 Smith Street");
    assertThat(resolve("9001", "2", "12 smith st.")).isEqualTo(first);
    assertThat(client.assets(credential)).hasSize(1);
  }

  @Test void def085_anotherEntitysAssetIsNeverUsedAndTheNewNameIsUnique() {
    existing("50", "12 Smith Street", "12 Smith Street", Set.of("9002"), null, true);
    existing("51", "Shared", "12 Smith Street", Set.of("9001", "9002"), null, true);
    String created = resolve("9001", "1", "12 Smith Street");
    assertThat(created).isNotIn("50", "51");
    assertThat(client.assets(credential)).filteredOn(asset -> asset.id().equals(created)).singleElement()
        .satisfies(asset -> assertThat(asset.name()).isEqualTo("12 Smith Street (Synthetic entity)"));
  }

  @Test void def085_anUngroupedAssetIsReusedOnlyForItsOwnCustomer() {
    existing("60", "12 Smith Street", null, Set.of(), "7", true);
    assertThat(resolve("9001", "7", "12 Smith St")).isEqualTo("60");
    assertThat(resolve("9001", "8", "12 Smith St")).isNotEqualTo("60");
  }

  @Test void def085_theLowestEnabledMatchWinsAndADisabledOnlyMatchBlocks() {
    existing("100", "a", "12 Smith Street", Set.of("9001"), null, true);
    existing("9", "b", "12 Smith Street", Set.of("9001"), null, false);
    assertThat(resolve("9001", "1", "12 Smith Street")).isEqualTo("100");
    existing("30", "c", "3 Kauri Road", Set.of("9001"), null, false);
    assertThatThrownBy(() -> resolve("9001", "1", "3 Kauri Road")).isInstanceOf(VworkSiteAssets.Disabled.class);
  }

  @Test void def085_concurrentRequestsCreateOneAsset() throws Exception {
    try (var pool = Executors.newFixedThreadPool(8)) {
      var calls = Collections.nCopies(24, (java.util.concurrent.Callable<String>) () -> resolve("9001", "1", "5 Rata Avenue"));
      var ids = new HashSet<String>();
      for (var result : pool.invokeAll(calls)) ids.add(result.get());
      assertThat(ids).hasSize(1);
    }
    assertThat(client.assets(credential)).hasSize(1);
  }

  private static VworkLiveClient.Response ok(String xml) {
    return new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
  }

  @Test void def085_theAssetListIsReadInFull() {
    var live = new VworkLiveClient((uri, headers) -> {
      int page = uri.getRawQuery().contains("page=2&") ? 2 : 1;
      return ok("<assets current_page=\"" + page + "\" per_page=\"1\" total_pages=\"2\" total_entries=\"2\"><asset><id>" + page
          + "</id><name>Site " + page + "</name><group_ids>9001</group_ids><enabled>" + (page == 1) + "</enabled>"
          + "<location><formatted_address>" + page + " Street</formatted_address></location></asset></assets>");
    }, Clock.systemUTC());
    assertThat(live.assets(credential)).extracting(VworkClient.Asset::address, VworkClient.Asset::enabled)
        .containsExactly(tuple("1 Street", true), tuple("2 Street", false));
  }

  @Test void def085_aPartialAssetListIsNotTreatedAsNoMatch() {
    var live = new VworkLiveClient((uri, headers) ->
        ok("<assets current_page=\"1\" per_page=\"50\" total_pages=\"1\" total_entries=\"3\"></assets>"), Clock.systemUTC());
    assertThatThrownBy(() -> live.assets(credential)).isInstanceOf(VworkFailure.class);
  }

  @Test void def085_createSendsTheSiteForOneGroupWithoutCustomerOrCoordinates() {
    var sent = new ArrayList<String>();
    VworkLiveClient.Transport transport = new VworkLiveClient.Transport() {
      public VworkLiveClient.Response send(java.net.URI uri, Map<String, String> headers) { throw new AssertionError(); }
      public VworkLiveClient.Response send(String method, java.net.URI uri, byte[] body, Map<String, String> headers) {
        sent.add(method + " " + uri.getPath() + " " + new String(body, StandardCharsets.UTF_8));
        return ok("<asset><id>5</id><name>1 A &amp; B Street</name></asset>");
      }
    };
    var live = new VworkLiveClient(transport, Clock.systemUTC());
    assertThat(live.createAsset(credential, "1 A & B Street", "1 A & B Street", "9001").id()).isEqualTo("5");
    assertThat(sent).singleElement().asString().startsWith("POST /api/v5/assets.xml")
        .contains("<name>1 A &amp; B Street</name>", "<group_ids>9001</group_ids>",
            "<location><formatted_address>1 A &amp; B Street</formatted_address></location>")
        .doesNotContain("customer_id", "<lat>", "<lng>");
  }

  @Test void def086_templateStepNamesAreReadAndTheCloneSendsOneAddressForAllThree() {
    var live = new VworkLiveClient((uri, headers) -> {
      assertThat(uri.getPath()).endsWith("/templates/4.xml");
      return ok("<template><id>4</id><template_name>T</template_name><steps type=\"array\"><step><id>1</id><name>En Route</name></step>"
          + "<step><id>2</id><name>Arrived on Site</name></step><step><id>3</id><name>Completed Job</name></step></steps></template>");
    }, Clock.systemUTC());
    var steps = VworkJobSteps.match(live.templateSteps(credential, "4"));
    assertThat(steps.missing()).isEmpty();
    var draft = new VworkClient.NewJob("J-1", "4", "Work", List.of(), "C", "P", "1", "1 Rata Avenue", null)
        .withCustomerThirdPartyId("2").withAssetId("5").withSiteSteps(steps.found());
    String xml = new String(VworkLiveClient.clonePayload(draft), StandardCharsets.UTF_8);
    String location = "<location><formatted_address>1 Rata Avenue</formatted_address></location>";
    assertThat(xml).contains("<asset_id>5</asset_id>", "<steps type=\"array\">",
        "<step><name>En Route</name>" + location, "<step><name>Arrived on Site</name>" + location,
        "<step><name>Completed Job</name>" + location);
  }
}
