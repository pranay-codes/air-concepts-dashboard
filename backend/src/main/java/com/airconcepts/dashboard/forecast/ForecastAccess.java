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
  /** The forecast step of Sync Workflows only: also open to a Service Requests write grant. */
  public Entity requireSync(CurrentUser user,UUID entity) {
    if(!RequestAccessPolicy.maySync(permissions,user))
      throw new org.springframework.security.access.AccessDeniedException("You do not have permission to sync.");
    return entities.get(user,entity);
  }
  public Entity requireWrite(CurrentUser user,UUID entity) {
    permissions.require(user,"forecast",true);
    return entities.get(user,entity);
  }
}
