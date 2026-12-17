package com.airconcepts.dashboard.forecast;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.*;
import org.springframework.security.access.AccessDeniedException;

/** Existing workflow tests use explicit grants equivalent to their original role fixtures. */
final class ForecastAccessFixtures {
  private ForecastAccessFixtures() {}
  static ForecastAccess roleBased(EntityService entities) {
    var permissions = mock(ModulePermissionService.class);
    doAnswer(call -> {
      CurrentUser user = call.getArgument(0);
      if (user.role() != Role.DIRECTOR && user.role() != Role.FINANCIAL_ADMIN)
        throw new AccessDeniedException("No forecast grant");
      return null;
    }).when(permissions).require(any(), eq("forecast"), anyBoolean());
    return new ForecastAccess(entities, permissions);
  }
}
