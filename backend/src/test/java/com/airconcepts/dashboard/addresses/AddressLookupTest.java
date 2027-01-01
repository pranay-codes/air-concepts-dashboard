package com.airconcepts.dashboard.addresses;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.airconcepts.dashboard.web.ApiFailure;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AddressLookupTest {
  MockRestServiceServer server;
  AddressLookup lookup;

  @BeforeEach void setUp() {
    var builder = RestClient.builder().baseUrl("https://linz.invalid/0");
    server = MockRestServiceServer.bindTo(builder).build();
    lookup = new AddressLookup(builder.build());
  }

  private static String like(String text) {
    var where = AddressLookup.where(text).orElseThrow();
    return where.substring(where.indexOf("LIKE ") + 5);
  }

  @Test void srAddr01_returnsDistinctFullAddresses() {
    server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://linz.invalid/0/query?where=address_number%20%3D%2012%20AND")))
        .andExpect(method(HttpMethod.GET)).andExpect(queryParam("outFields", "full_address"))
        .andRespond(withSuccess("""
            {"objectIdFieldName":"OBJECTID","features":[{"attributes":{"full_address":"12 Queen Street, Ōtāhuhu, Auckland"}},
             {"attributes":{"full_address":"12 Queen Street, Ōtāhuhu, Auckland"}},{"attributes":{"full_address":null}}]}
            """, new MediaType("application", "json", java.nio.charset.StandardCharsets.UTF_8)));
    assertEquals(List.of("12 Queen Street, Ōtāhuhu, Auckland"), lookup.search("12 Queen St"));
    server.verify();
  }

  @Test void srAddr01_reusesNormalizedExactQueryWithoutAnotherProviderCall() {
    server.expect(anything()).andRespond(withSuccess(
        "{\"features\":[{\"attributes\":{\"full_address\":\"12 Queen Street\"}}]}", MediaType.APPLICATION_JSON));
    assertEquals(List.of("12 Queen Street"), lookup.search("12 Queen"));
    assertEquals(List.of("12 Queen Street"), lookup.search("12 QUEEN"));
    server.verify();
  }

  @Test void srAddr01_expiredResultsAreFetchedAgain() {
    var builder = RestClient.builder().baseUrl("https://linz.invalid/0");
    var mock = MockRestServiceServer.bindTo(builder).build();
    var now = new java.util.concurrent.atomic.AtomicReference<>(Instant.parse("2027-01-01T00:00:00Z"));
    var clock = new Clock() {
      public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
      public Clock withZone(java.time.ZoneId zone) { return this; }
      public Instant instant() { return now.get(); }
    };
    var service = new AddressLookup(builder.build(), clock);
    mock.expect(org.springframework.test.web.client.ExpectedCount.twice(), anything())
        .andRespond(withSuccess("{\"features\":[]}", MediaType.APPLICATION_JSON));
    service.search("12 Queen");
    service.search("12 queen");
    now.set(now.get().plusSeconds(61));
    service.search("12 Queen");
    mock.verify();
  }

  @Test void srAddr01_eachTypedWordMatchesTheStartOfAWord() {
    assertEquals(Optional.of("address_number = 12 AND full_address_ascii LIKE '12 queen% st% otahuhu%'"),
        AddressLookup.where("12 Queen St, Ōtāhuhu"));
    assertEquals("'12a great% north% road%'", like("12A Great North Rd."));
    assertEquals("'12 queen% street% auckland%'", like("12 Queen Street, Auckland 1010"));
  }

  @Test void srAddr01_unitsFollowTheRegisterFormat() {
    for (String text : List.of("3/12 Queen", "3 / 12 Queen", "Unit 3, 12 Queen", "flat 3/12 Queen", "Apt 3 12 Queen")) {
      assertEquals("'3/12 queen%'", like(text), text);
      assertTrue(AddressLookup.where(text).orElseThrow().startsWith("address_number = 12 "), text);
    }
  }

  @Test void srAddr04_typedTextCannotChangeTheQuery() {
    assertEquals("'12 o''connell%'", like("12 O'Connell"));
    assertEquals("'12 o''connell%'", like("12 O’Connell"));
    assertEquals("'12 x''% or% 11% --%'", like("12 x' OR 1=1 --"));
    assertEquals("'12 queen%'", like("12 %_Queen;\\"));
  }

  @Test void srAddr01_waitsForAStreetNumberAndName() {
    for (String text : List.of("Queen Street", "PO Box 12, Auckland", "1234", "12 34", "12 ,")) assertEquals(List.of(), lookup.search(text), text);
    server.verify();
  }

  @Test void srAddr01_refusesUnusableText() {
    for (String text : Arrays.asList(null, " 1 ", "12 Queen\nStreet", "1".repeat(201)))
      assertEquals("ADDRESS_SEARCH_INVALID", assertThrows(ApiFailure.class, () -> lookup.search(text)).code());
  }

  @Test void srAddr03_providerProblemsAreReportedAsUnavailable() {
    server.expect(anything()).andRespond(withServerError());
    server.expect(anything()).andRespond(withTooManyRequests());
    server.expect(anything()).andRespond(withException(new IOException("timed out")));
    server.expect(anything()).andRespond(withSuccess("{\"error\":{\"code\":400}}", MediaType.APPLICATION_JSON));
    server.expect(anything()).andRespond(withSuccess("not json", MediaType.APPLICATION_JSON));
    for (int i = 0; i < 5; i++) {
      var failure = assertThrows(ApiFailure.class, () -> lookup.search("12 Queen"));
      assertEquals("ADDRESS_LOOKUP_UNAVAILABLE", failure.code());
      assertEquals(HttpStatus.BAD_GATEWAY, failure.status());
    }
  }
}
