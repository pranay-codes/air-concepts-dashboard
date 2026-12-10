package com.airconcepts.dashboard.scheduling;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.xero.TenantAccess;
import java.sql.Timestamp;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Cache only a provider-confirmed selection in the still-authorised entity/tenant context. */
@Repository
public class ScheduleContactRepository {
  private final JdbcTemplate jdbc;
  public ScheduleContactRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
  @Transactional
  public void remember(CurrentUser user,TenantAccess access,ScheduleContactService.Details contact){
    SchedulePolicy.active(user);
    if(!contact.entityId().equals(access.entityId())||jdbc.queryForList("""
        select c.entity_id from public.xero_entity_connections c join public.entities e on e.id=c.entity_id
        where c.entity_id=? and c.tenant_id=? and c.grant_id=? and e.archived_at is null for share of c,e
        """,access.entityId(),access.tenantId(),access.grantId()).isEmpty())throw new ApiFailure(HttpStatus.CONFLICT,"XERO_CONNECTION_CHANGED","The Xero connection changed. Search again.");
    jdbc.update("""
        insert into public.schedule_xero_contacts(entity_id,tenant_id,contact_id,name,contact_details,street_address,postal_address,fetched_at)
        values (?,?,?,?,?,?,?,?) on conflict(entity_id,tenant_id,contact_id) do update set name=excluded.name,
        contact_details=excluded.contact_details,street_address=excluded.street_address,postal_address=excluded.postal_address,fetched_at=excluded.fetched_at
        """,access.entityId(),access.tenantId(),contact.id(),contact.name(),contact.contactDetails(),contact.streetAddress(),contact.postalAddress(),Timestamp.from(contact.fetchedAt()));
  }
}
