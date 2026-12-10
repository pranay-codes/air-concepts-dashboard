package com.airconcepts.dashboard.scheduling;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.xero.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class ScheduleContactServiceTest {
  final UUID entity=UUID.randomUUID(),tenant=UUID.randomUUID(),grant=UUID.randomUUID(),id=UUID.randomUUID();
  final CurrentUser user=new CurrentUser(UUID.randomUUID().toString(),Role.STANDARD_USER);
  final XeroConnectionService connections=mock(XeroConnectionService.class);
  final XeroContactClient contacts=mock(XeroContactClient.class);
  final ScheduleContactRepository repo=mock(ScheduleContactRepository.class);
  final TenantAccess access=new TenantAccess(entity,tenant,grant,"synthetic",Set.of(XeroScopes.CONTACTS_READ));
  final Clock clock=Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"),ZoneOffset.UTC);
  final ScheduleContactService service=new ScheduleContactService(connections,contacts,repo,clock);
  XeroContactClient.Contact contact(List<XeroContactClient.Address> addresses) {
    return new XeroContactClient.Contact(id,"Customer","Alex","Example","alex@example.invalid",addresses,
        List.of(new XeroContactClient.Phone("MOBILE","021 0123",null,null)),List.of());
  }
  @Test void scheduleContact_populatesStreetAndContactDetailsWithoutUsingPostalAsSite() {
    when(connections.authorisedAccess(user,entity)).thenReturn(access);
    when(contacts.detail(access,id)).thenReturn(contact(List.of(new XeroContactClient.Address("POBOX","PO Box 1",null,null,null,"Auckland",null,"1010","NZ",null))));
    var result=service.resolve(user,entity,id);
    assertThat(result.streetAddress()).isEmpty();assertThat(result.postalAddress()).contains("PO Box 1");
    assertThat(result.contactDetails()).contains("Alex Example","alex@example.invalid","021 0123");
    verify(repo).remember(user,access,result);
  }
  @Test void scheduleContact_connectionRemapDuringReadNeverCachesCrossEntityData() {
    when(connections.authorisedAccess(user,entity)).thenReturn(access,new TenantAccess(entity,UUID.randomUUID(),grant,"synthetic",Set.of(XeroScopes.CONTACTS_READ)));
    when(contacts.detail(access,id)).thenReturn(contact(List.of()));
    assertThatThrownBy(()->service.resolve(user,entity,id)).hasMessageContaining("connection changed");verifyNoInteractions(repo);
  }
  @Test void scheduleContact_inactiveUsersAndMissingScopesNeverCallProvider() {
    assertThatThrownBy(()->service.search(new CurrentUser(user.subject(),null),entity,"Customer")).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    when(connections.authorisedAccess(user,entity)).thenReturn(new TenantAccess(entity,tenant,grant,"synthetic",Set.of()));
    assertThatThrownBy(()->service.resolve(user,entity,id)).isInstanceOf(RuntimeException.class);verifyNoInteractions(contacts,repo);
  }
}
