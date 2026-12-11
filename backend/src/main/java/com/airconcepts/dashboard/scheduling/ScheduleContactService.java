package com.airconcepts.dashboard.scheduling;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.xero.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Explicit read-only provider lookup. Persisted schedules never depend on this service for reads. */
@Service
public class ScheduleContactService {
  @io.swagger.v3.oas.annotations.media.Schema(name="ScheduleContactOption",requiredProperties={"id","name"})
  public record Option(UUID id,String name) {}
  @io.swagger.v3.oas.annotations.media.Schema(name="ScheduleContactDetails",requiredProperties={"id","entityId","name","contactDetails","streetAddress","postalAddress","fetchedAt","contactName","email","phone","mobile"})
  public record Details(UUID id,UUID entityId,String name,String contactDetails,String streetAddress,String postalAddress,Instant fetchedAt,
      String contactName,String email,String phone,String mobile) {
    public Details(UUID id,UUID entityId,String name,String contactDetails,String streetAddress,String postalAddress,Instant fetchedAt){
      this(id,entityId,name,contactDetails,streetAddress,postalAddress,fetchedAt,"","","","");
    }
    @Override public String toString(){return "ScheduleContactDetails[redacted]";}
  }
  private final XeroConnectionService connections;private final XeroContactClient contacts;
  private final ScheduleContactRepository repo;private final Clock clock;
  public ScheduleContactService(XeroConnectionService connections,XeroContactClient contacts,ScheduleContactRepository repo,Clock clock){this.connections=connections;this.contacts=contacts;this.repo=repo;this.clock=clock;}
  public List<Option> search(CurrentUser user,UUID entity,String term){
    SchedulePolicy.active(user);
    if(term==null||term.strip().length()<2||term.strip().length()>100||term.chars().anyMatch(Character::isISOControl))throw new ApiFailure(HttpStatus.BAD_REQUEST,"CONTACT_SEARCH_INVALID","Search for 2 to 100 characters.");
    var access=access(user,entity);var result=contacts.search(access,term.strip());same(access,access(user,entity));
    return result.stream().map(c->new Option(c.id(),c.name())).toList();
  }
  public Details resolve(CurrentUser user,UUID entity,UUID id){
    SchedulePolicy.active(user);var access=access(user,entity);var contact=contacts.detail(access,id);
    same(access,access(user,entity));
    if(contact==null||!id.equals(contact.id())||contact.name()==null||contact.name().isBlank())throw new ApiFailure(HttpStatus.BAD_GATEWAY,"XERO_INVALID_RESPONSE","Xero returned incomplete contact details.");
    var result=new Details(id,entity,contact.name(),details(contact),address(contact,"STREET"),address(contact,"POBOX"),clock.instant(),
        contactName(contact),email(contact),phone(contact,"DEFAULT","DDI"),phone(contact,"MOBILE"));
    repo.remember(user,access,result);return result;
  }
  private TenantAccess access(CurrentUser user,UUID entity){var access=connections.authorisedAccess(user,entity);XeroScopes.require(access.grantedScopes(),XeroScopes.CONTACTS_READ);return access;}
  private static void same(TenantAccess before,TenantAccess after){if(!before.entityId().equals(after.entityId())||!before.tenantId().equals(after.tenantId())||!before.grantId().equals(after.grantId()))throw new ApiFailure(HttpStatus.CONFLICT,"XERO_CONNECTION_CHANGED","The Xero connection changed. Search again.");}
  private static String details(XeroContactClient.Contact contact){
    var result=new LinkedHashSet<String>();String name=join(contact.firstName(),contact.lastName());if(!name.isBlank())result.add(name);
    if(contact.email()!=null&&!contact.email().isBlank())result.add(contact.email().strip());
    if(contact.persons()!=null)for(var person:contact.persons()){String value=join(person.firstName(),person.lastName(),person.email());if(!value.isBlank())result.add(value);}
    if(contact.phones()!=null)for(var phone:contact.phones())if(phone.number()!=null&&!phone.number().isBlank()&&!"FAX".equalsIgnoreCase(phone.type()))result.add(join(phone.countryCode(),phone.areaCode(),phone.number()));
    return String.join("\n",result);
  }
  private static String contactName(XeroContactClient.Contact contact){
    String name=join(contact.firstName(),contact.lastName());
    if(name.isEmpty()&&contact.persons()!=null)for(var person:contact.persons()){name=join(person.firstName(),person.lastName());if(!name.isEmpty())break;}
    return name;
  }
  private static String email(XeroContactClient.Contact contact){
    String email=join(contact.email());
    if(email.isEmpty()&&contact.persons()!=null)for(var person:contact.persons()){email=join(person.email());if(!email.isEmpty())break;}
    return email;
  }
  /** The first number of the earliest listed type that has one. */
  private static String phone(XeroContactClient.Contact contact,String... types){
    if(contact.phones()!=null)for(String type:types)for(var phone:contact.phones())
      if(type.equalsIgnoreCase(phone.type())&&!join(phone.number()).isEmpty())return join(phone.countryCode(),phone.areaCode(),phone.number());
    return "";
  }
  private static String address(XeroContactClient.Contact contact,String type){
    if(contact.addresses()!=null)for(var a:contact.addresses())if(type.equalsIgnoreCase(a.type())){
      String value=join(a.line1(),a.line2(),a.line3(),a.line4(),a.city(),a.region(),a.postalCode(),a.country());if(!value.isBlank())return value;
    }return "";
  }
  private static String join(String... parts){return Arrays.stream(parts).filter(Objects::nonNull).map(String::strip).filter(s->!s.isEmpty()).reduce((a,b)->a+" "+b).orElse("");}
}
