package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VworkJobSheetTest {
  @Test void downloadsMediaByProviderIdAndReadsArbitraryTemplateFields() {
    var paths = new ArrayList<String>();
    var report = client(paths).jobSheet(new VworkCredential("synthetic"), "123", groupIds -> groupIds.contains("5"));
    assertThat(report.lines()).extracting(VworkJobSheet.Line::value)
        .contains("Heat pump commissioned", "4.1", "2h 00m 00s", "Synthetic address")
        .noneMatch(value -> value.contains("private-token"));
    assertThat(report.details()).extracting(VworkJobSheet.Field::label)
        .containsExactly("Test reading", "Before", "After", "Customer signature", "Optional");
    assertThat(report.details().getLast().image()).isNull();
    assertThat(report.images()).extracting(VworkJobSheet.Image::label)
        .containsExactly("Before", "After", "Customer signature", "Proof of delivery");
    assertThat(paths).containsExactly("/api/v5/jobs/123.xml", "/api/v5/attachments/356.jpeg",
        "/api/v5/attachments/357.jpeg", "/api/v5/signatures/44.png", "/api/v5/jobs/123/proof_of_delivery.png");
  }

  @Test void ownershipIsCheckedBeforeDownloadingAnyFiles() {
    var paths = new ArrayList<String>();
    assertThatThrownBy(() -> client(paths).jobSheet(new VworkCredential("synthetic"), "123", job -> false))
        .isInstanceOfSatisfying(VworkFailure.class, failure -> assertThat(failure.code()).isEqualTo("VWORK_JOB_OWNERSHIP_CHANGED"));
    assertThat(paths).containsExactly("/api/v5/jobs/123.xml");
  }

  @Test void missingOptionalFieldsAndPhotosAreValid() {
    var client = new VworkLiveClient((uri, headers) -> xml("<job><id>123</id><status>completed</status></job>"), Clock.systemUTC());
    var report = client.jobSheet(new VworkCredential("synthetic"), "123", job -> true);
    assertThat(report.images()).isEmpty();
    assertThat(report.lines()).extracting(VworkJobSheet.Line::value).containsExactly("completed");
  }

  private static VworkLiveClient withAsset(String assetGroups, String assetCustomer) {
    return new VworkLiveClient((uri, headers) -> {
      String path = uri.getPath();
      if (path.endsWith("/customers/2.xml")) return xml("<customer><id>2</id><name>Current tenant</name></customer>");
      if (path.endsWith("/assets/9.xml")) return xml("<asset><id>9</id><name>1 Rata Avenue</name><group_ids>" + assetGroups
          + "</group_ids><customer_id>" + assetCustomer + "</customer_id></asset>");
      return xml("<job><id>123</id><status>completed</status><group_ids>5</group_ids><customer_id>2</customer_id>"
          + "<asset_id>9</asset_id></job>");
    }, Clock.systemUTC());
  }

  @Test void def085_aSiteAssetInTheEntitysGroupServesAnyCustomerAtTheSite() {
    var credential = new VworkCredential("synthetic");
    assertThatCode(() -> withAsset("5", "").jobSheet(credential, "123", groups -> groups.contains("5"))).doesNotThrowAnyException();
    assertThatCode(() -> withAsset("5", "7").jobSheet(credential, "123", groups -> groups.contains("5"))).doesNotThrowAnyException();
  }

  @Test void def085_anotherEntitysOrAnUnattributableAssetIsStillRefused() {
    var credential = new VworkCredential("synthetic");
    for (var client : List.of(withAsset("6", "2"), withAsset("", "7"), withAsset("", "")))
      assertThatThrownBy(() -> client.jobSheet(credential, "123", groups -> groups.contains("5")))
          .isInstanceOfSatisfying(VworkFailure.class, failure -> assertThat(failure.code()).isEqualTo("VWORK_JOB_OWNERSHIP_CHANGED"));
  }

  private static VworkLiveClient client(List<String> paths) {
    return new VworkLiveClient((uri, headers) -> {
      paths.add(uri.getPath());
      if (!uri.getPath().endsWith(".xml")) return new VworkLiveClient.Response(200, Map.of(), new byte[]{1, 2});
      return xml("""
          <job><id>123</id><status>completed</status><group_ids>5</group_ids><planned_duration>7200</planned_duration>
          <description>Heat pump commissioned</description><has_pod>true</has_pod>
          <steps><step><name>Complete</name><location><formatted_address>Synthetic address</formatted_address></location>
          <completed_at>2026-12-07T00:00:00Z</completed_at></step></steps>
          <custom_fields>
            <custom_field><name>Test reading</name><type>number</type><value>4.1</value></custom_field>
            <custom_field><name>Before</name><type>image</type><attachment_id>356</attachment_id>
            <value>https://unused.invalid/file?private-token=secret</value></custom_field>
            <custom_field><name>After</name><type>image</type><attachment_id>357</attachment_id></custom_field>
            <custom_field><name>Customer signature</name><type>signature</type><signature_id>44</signature_id></custom_field>
            <custom_field><name>Optional</name><type>image</type></custom_field>
          </custom_fields></job>
          """);
    }, Clock.systemUTC());
  }

  private static VworkLiveClient.Response xml(String xml) {
    return new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
  }
}
