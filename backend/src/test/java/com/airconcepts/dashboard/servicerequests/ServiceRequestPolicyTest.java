package com.airconcepts.dashboard.servicerequests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/** SR-INT-07 and the spec's permission table. */
class ServiceRequestPolicyTest {
  static CurrentUser user(Role role) { return new CurrentUser(UUID.randomUUID().toString(), role); }
  final CurrentUser director = user(Role.DIRECTOR), finance = user(Role.FINANCIAL_ADMIN), standard = user(Role.STANDARD_USER);

  @Test void srFr01_onlyDirectorAndFinancialAdminCreate() {
    ServiceRequestPolicy.create(director, com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole());
    ServiceRequestPolicy.create(finance, com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole());
    assertThatThrownBy(() -> ServiceRequestPolicy.create(standard, com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole())).isInstanceOf(AccessDeniedException.class);
  }

  @Test void srFr06_theEntityServiceManagerMayEditAndLinkButOtherStandardUsersMayNot() {
    ServiceRequestPolicy.edit(standard, true);
    ServiceRequestPolicy.edit(finance, false);
    assertThatThrownBy(() -> ServiceRequestPolicy.edit(standard, false)).isInstanceOf(AccessDeniedException.class);
  }

  @Test void srFr09_unlinkCloseAndReopenAreNeverOpenToStandardUsers() {
    ServiceRequestPolicy.manage(director);
    ServiceRequestPolicy.manage(finance);
    assertThatThrownBy(() -> ServiceRequestPolicy.manage(standard)).isInstanceOf(AccessDeniedException.class);
  }

  @Test void srFr09_closingUnfinishedWorkNeedsADirectorWhoConfirms() {
    ServiceRequestPolicy.closeUnfinished(director, true);
    assertThatThrownBy(() -> ServiceRequestPolicy.closeUnfinished(director, false)).hasMessageContaining("Confirm");
    assertThatThrownBy(() -> ServiceRequestPolicy.closeUnfinished(finance, true)).isInstanceOf(AccessDeniedException.class);
  }

  @Test void srInt07_anInactiveAccountHasNoAccess() {
    assertThatThrownBy(() -> ServiceRequestPolicy.view(new CurrentUser(UUID.randomUUID().toString(), null)))
        .isInstanceOf(AccessDeniedException.class);
    assertThat(ServiceRequestPolicy.manager(standard)).isFalse();
  }
}
