package com.airconcepts.dashboard.forecast;
import com.airconcepts.dashboard.entities.*;
import com.airconcepts.dashboard.security.*;
import java.util.UUID;
import org.springframework.stereotype.Component;
@Component
public class ForecastAccess {
  private final EntityService entities;
  private final ModulePermissionService permissions;
  public ForecastAccess(EntityService entities,ModulePermissionService permissions) {this.entities=entities;this.permissions=permissions;}
  public void requireModuleRead(CurrentUser user) {permissions.require(user,"forecast",false);}
  public Entity requireRead(CurrentUser user,UUID entity) {requireModuleRead(user);return entities.get(user,entity);}
  public Entity requireWrite(CurrentUser user,UUID entity) {
    permissions.require(user,"forecast",true);
    return entities.get(user,entity);
  }
}
