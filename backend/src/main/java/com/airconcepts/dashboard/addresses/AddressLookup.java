package com.airconcepts.dashboard.addresses;

import com.airconcepts.dashboard.web.ApiFailure;
import java.text.Normalizer;
import java.time.Clock;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** SR-ADDR-01: searches the public LINZ NZ Addresses layer (CC BY 4.0). Read only; sends nothing but the address text. */
public class AddressLookup {
  private static final int LIMIT = 8;
  /** "Unit 3, 12 Queen" and "Flat 3/12 Queen" are written "3/12 Queen" in the register. */
  private static final Pattern NAMED_UNIT = Pattern.compile("^(?:unit|flat|apartment|apt|suite|shop)\\s+(\\w+)\\s*[,/\\s]\\s*(?=\\d)");
  private static final Pattern NUMBER = Pattern.compile("(?:\\w+/)?(\\d{1,6})[a-z]?(?:-\\d+[a-z]?)?");
  /** Abbreviations that are not simply the start of the full word. */
  private static final Map<String, String> ROAD_TYPES = Map.of("rd", "road", "ln", "lane", "tce", "terrace", "hwy", "highway",
      "pde", "parade", "cr", "crescent", "crt", "court", "ct", "court", "blvd", "boulevard", "mt", "mount");

  record Attributes(String full_address) {}
  record Feature(Attributes attributes) {}
  record Result(List<Feature> features) {}

  private final RestClient http;
  private final Map<String, Cached> cache = new LinkedHashMap<>();
  private record Cached(long expiresAt, List<String> addresses) {}
  private static final long CACHE_MILLIS = 60_000;
  private static final int CACHE_LIMIT = 256;
  private final Clock clock;
  public AddressLookup(RestClient http) { this(http, Clock.systemUTC()); }
  AddressLookup(RestClient http, Clock clock) { this.http = http; this.clock = clock; }

  public List<String> search(String text) {
    if (text == null || text.strip().length() < 3 || text.length() > 200 || text.chars().anyMatch(Character::isISOControl))
      throw new ApiFailure(HttpStatus.BAD_REQUEST, "ADDRESS_SEARCH_INVALID", "Search for 3 to 200 characters.");
    var where = where(text);
    if (where.isEmpty()) return List.of();
    synchronized (cache) {
      var cached = cache.get(where.get());
      if (cached != null && cached.expiresAt() > clock.millis()) return cached.addresses();
      cache.remove(where.get());
    }
    Result result;
    try {
      result = http.get().uri(uri -> uri.path("/query").queryParam("where", "{where}").queryParam("outFields", "full_address")
          .queryParam("orderByFields", "full_address_ascii").queryParam("returnGeometry", "false")
          .queryParam("resultRecordCount", LIMIT).queryParam("f", "json").build(where.get())).retrieve().body(Result.class);
    } catch (RestClientException failure) {
      throw unavailable();
    }
    // The provider reports a rejected query as HTTP 200 without features.
    if (result == null || result.features() == null) throw unavailable();
    var addresses = result.features().stream().map(Feature::attributes).filter(Objects::nonNull).map(Attributes::full_address)
        .filter(Objects::nonNull).map(String::strip).filter(address -> !address.isEmpty()).distinct().toList();
    synchronized (cache) {
      if (cache.size() >= CACHE_LIMIT) cache.remove(cache.keySet().iterator().next());
      cache.put(where.get(), new Cached(clock.millis() + CACHE_MILLIS, addresses));
    }
    return addresses;
  }

  /** The filter, or empty until there is a street number and part of a street name. Only [a-z0-9'/-] reaches the query. */
  static Optional<String> where(String text) {
    var plain = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('\u2019', '\'')
        .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9'/,\\s-]", "").strip().replaceAll("\\s*/\\s*", "/");
    plain = NAMED_UNIT.matcher(plain).replaceFirst("$1/");
    var words = Arrays.stream(plain.split("[\\s,]+")).filter(word -> !word.isEmpty()).toList();
    if (words.size() < 2) return Optional.empty();
    var number = NUMBER.matcher(words.getFirst());
    if (!number.matches()) return Optional.empty();
    // The register has no postcodes, and a pasted address often ends with one.
    var street = words.stream().skip(1).filter(word -> !word.matches("\\d{4}")).map(word -> ROAD_TYPES.getOrDefault(word, word)).toList();
    if (street.isEmpty() || !street.getFirst().matches(".*[a-z].*")) return Optional.empty();
    return Optional.of("address_number = " + number.group(1) + " AND full_address_ascii LIKE '" + words.getFirst() + " "
        + String.join("% ", street).replace("'", "''") + "%'");
  }

  private static ApiFailure unavailable() {
    return new ApiFailure(HttpStatus.BAD_GATEWAY, "ADDRESS_LOOKUP_UNAVAILABLE", "Address suggestions are unavailable.");
  }
}
