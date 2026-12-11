package com.airconcepts.dashboard.xero;

import java.time.Clock;
import java.util.Locale;
import java.util.UUID;
import org.springframework.web.client.RestClient;

/** Creates synthetic contacts in the mock directory; never calls a provider. */
public final class MockXeroContactWriteClient extends XeroContactWriteClient {
  private final MockXeroContactClient directory;

  public MockXeroContactWriteClient(RestClient unused, Clock clock, XeroForecastClient.Pacer pacer, MockXeroContactClient directory) {
    super(unused, clock, pacer);
    this.directory = directory;
  }

  @Override public synchronized UUID create(TenantAccess access, NewContact contact, UUID operation) {
    String name = contact.name().strip().toLowerCase(Locale.ROOT);
    if (directory.search(access, contact.name()).stream().anyMatch(c -> c.name().strip().toLowerCase(Locale.ROOT).equals(name))) {
      throw new Rejected();
    }
    var id = UUID.randomUUID();
    directory.seed(access.tenantId(),
        new XeroContactClient.Contact(id, contact.name(), null, null, contact.email(), null, null, null));
    return id;
  }
}
