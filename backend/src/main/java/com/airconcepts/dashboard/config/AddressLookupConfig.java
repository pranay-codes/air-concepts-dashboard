package com.airconcepts.dashboard.config;

import com.airconcepts.dashboard.addresses.AddressLookup;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.context.annotation.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class AddressLookupConfig {
  /** LINZ's own public layer. It needs no key, so there is nothing to configure per environment. */
  private static final String LINZ_ADDRESSES =
      "https://services.arcgis.com/xdsHIIxuCWByZiCB/arcgis/rest/services/LINZ_NZ_Addresses/FeatureServer/0";

  @Bean
  AddressLookup addressLookup() {
    var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NEVER).build());
    requests.setReadTimeout(Duration.ofSeconds(6));
    return new AddressLookup(RestClient.builder().baseUrl(LINZ_ADDRESSES).requestFactory(requests).build());
  }
}
