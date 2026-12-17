package com.airconcepts.dashboard.forecast;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class ForecastIndividualAccessTest {
  @Test void def087_standardUserWithReadOnlyGrantCanReadButNotWrite() {
    var entities=mock(EntityService.class);
    var permissions=mock(ModulePermissionService.class);
    var user=new CurrentUser(UUID.randomUUID().toString(),Role.STANDARD_USER);
    var entity=UUID.randomUUID();
    doThrow(new AccessDeniedException("read only")).when(permissions).require(user,"forecast",true);
    var access=new ForecastAccess(entities,permissions);
    access.requireRead(user,entity);
    verify(entities).get(user,entity);
    assertThrows(AccessDeniedException.class,()->access.requireWrite(user,entity));
    verify(entities,times(1)).get(user,entity);
  }
}
