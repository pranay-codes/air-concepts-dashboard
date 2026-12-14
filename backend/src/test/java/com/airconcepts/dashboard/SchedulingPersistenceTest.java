package com.airconcepts.dashboard;

import static org.assertj.core.api.Assertions.*;
import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import com.airconcepts.dashboard.entities.*;
import com.airconcepts.dashboard.scheduling.*;
import com.airconcepts.dashboard.security.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Real transactions/constraints on disposable PostgreSQL. No provider or hosted database access. */
class SchedulingPersistenceTest {
  static PostgreSQLContainer postgres; static JdbcTemplate jdbc; static TransactionTemplate tx; static ScheduleService service;
  static final UUID A=UUID.randomUUID(),B=UUID.randomUUID(),STAFF=UUID.randomUUID(),OTHER=UUID.randomUUID();
  static final Instant NOW=Instant.parse("2026-12-10T00:00:00Z");
  static final CurrentUser DIRECTOR=new CurrentUser(STAFF.toString(),Role.DIRECTOR), STANDARD=new CurrentUser(STAFF.toString(),Role.STANDARD_USER);
  @BeforeAll static void setup() throws Exception {
    DockerRequirement.check("true".equals(System.getenv("CI")),DockerClientFactory.instance().isDockerAvailable());
    postgres=new PostgreSQLContainer("postgres:17-alpine");postgres.start();
    var ds=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
    jdbc=new JdbcTemplate(ds); tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    jdbc.execute("create role anon;create role authenticated;create role service_role;create role supabase_auth_admin;create schema auth;create table auth.users(id uuid primary key)");
    try(var files=Files.list(Path.of("..","supabase","migrations"))) { for(var file:files.filter(p->p.toString().endsWith(".sql")).sorted().toList())jdbc.execute(Files.readString(file)); }
    for(var entity:List.of(A,B)) {
      jdbc.update("insert into public.entities(id,code,display_name) values (?,?,?)",entity,entity.toString(),"Entity "+entity);
      UUID grant=UUID.randomUUID();jdbc.update("insert into public.xero_grants(id,access_ciphertext,refresh_ciphertext,expires_at,status) values (?,?,?,now()+interval '1 hour','ACTIVE')",grant,"synthetic-".repeat(5),"synthetic-".repeat(5));
      jdbc.update("insert into public.xero_entity_connections(entity_id,grant_id,tenant_id,connection_id,tenant_name,verified_at) values (?,?,?,?,?,now())",entity,grant,UUID.randomUUID(),UUID.randomUUID(),"Synthetic");
    }
    for(var staff:List.of(STAFF,OTHER)) { jdbc.update("insert into auth.users(id) values (?)",staff); jdbc.update("insert into public.staff_users(id,email,display_name,role) values (?,?,?,'DIRECTOR')",staff,staff+"@example.invalid","Employee "+staff); }
    service=new ScheduleService(new ScheduleRepository(jdbc),new EntityService(new EntityRepository(jdbc)),Clock.fixed(NOW,ZoneOffset.UTC));
    // A new quoting appointment must link a service request or a contact (SR-FR-12); each entity gets a cached contact.
    var cache=new ScheduleContactRepository(jdbc);
    for(var entity:List.of(A,B)) {
      UUID tenant=jdbc.queryForObject("select tenant_id from public.xero_entity_connections where entity_id=?",UUID.class,entity);
      UUID grant=jdbc.queryForObject("select grant_id from public.xero_entity_connections where entity_id=?",UUID.class,entity);
      var access=new com.airconcepts.dashboard.xero.TenantAccess(entity,tenant,grant,"synthetic");
      UUID contact=UUID.randomUUID();CONTACTS.put(entity,contact);
      tx.executeWithoutResult(s->cache.remember(DIRECTOR,access,new ScheduleContactService.Details(contact,entity,"Linked customer","021 000","Auckland","",NOW)));
    }
  }
  @AfterAll static void stop(){if(postgres!=null)postgres.stop();}
  static final Map<UUID,UUID> CONTACTS=new HashMap<>();
  ScheduleDraft draft(UUID entity,Instant start,List<UUID> employees,UUID responsible,String ack,int version) {
    return new ScheduleDraft(entity,"QUOTING",null,"Synthetic customer","021 000","Auckland","Quote visit","",start,start.plusSeconds(3600),employees,responsible,version,ack,CONTACTS.get(entity));
  }
  ScheduleSave save(UUID id,ScheduleDraft d) { return tx.execute(s->service.save(DIRECTOR,id,d)); }
  int count(String table,UUID entry){return jdbc.queryForObject("select count(*) from public."+table+" where entry_id=?",Integer.class,entry);}
  @Test void ac03_04_05_15_oneAppointmentManyEmployeesAndOneAtomicPreparationTask() {
    UUID id=UUID.randomUUID();var draft=draft(A,NOW.minusSeconds(72000),List.of(STAFF,OTHER),STAFF,null,-1);
    assertThat(save(id,draft).saved()).isTrue();assertThat(count("schedule_assignments",id)).isEqualTo(2);
    assertThat(save(id,draft).entry().id()).isEqualTo(id);
    tx.execute(s->service.complete(STANDARD,id,0));tx.execute(s->service.complete(STANDARD,id,0));
    assertThat(count("schedule_preparation_tasks",id)).isEqualTo(1);
    assertThat(service.tasks(STANDARD)).extracting(PreparationTask::entryId).contains(id);
    UUID quote=UUID.randomUUID();UUID wrong=UUID.randomUUID();
    for(var pair:List.of(Map.entry(A,quote),Map.entry(B,wrong)))jdbc.update("insert into public.work_items(id,entity_id,xero_tenant_id,xero_quote_id,quote_number,xero_quote_status,stage) select ?,?,tenant_id,?,'QU-SCHED','DRAFT','QUOTED' from public.xero_entity_connections where entity_id=?",pair.getValue(),pair.getKey(),UUID.randomUUID(),pair.getKey());
    assertThatThrownBy(()->tx.execute(s->service.linkQuote(STANDARD,id,1,wrong))).hasMessageContaining("same entity");
    tx.execute(s->service.linkQuote(STANDARD,id,1,quote));tx.execute(s->service.linkQuote(STANDARD,id,1,quote));
    assertThat(jdbc.queryForObject("select status from public.schedule_preparation_tasks where entry_id=?",String.class,id)).isEqualTo("COMPLETED");
    assertThat(service.get(STANDARD,id).status()).isEqualTo("QUOTED");
    assertThat(count("schedule_events",id)).isEqualTo(3);
  }
  @Test void myWork_everyAssignedEmployeeSeesTheOpenAppointmentUntilItIsDone() {
    UUID id=UUID.randomUUID();var assistant=new CurrentUser(OTHER.toString(),Role.STANDARD_USER);
    var uninvolved=new CurrentUser(UUID.randomUUID().toString(),Role.STANDARD_USER);
    // STAFF is responsible; OTHER is only an assigned employee, and must still see the visit.
    assertThat(save(id,draft(A,NOW.plusSeconds(500000),List.of(STAFF,OTHER),STAFF,null,-1)).saved()).isTrue();
    assertThat(service.assigned(assistant)).extracting(ScheduleEntry::id).contains(id);
    assertThat(service.assigned(STANDARD)).extracting(ScheduleEntry::id).contains(id);
    assertThat(service.assigned(uninvolved)).extracting(ScheduleEntry::id).doesNotContain(id);
    tx.execute(s->service.cancel(DIRECTOR,id,0));
    assertThat(service.assigned(assistant)).extracting(ScheduleEntry::id).doesNotContain(id);
  }
  @Test void ac10_concurrentCrossEntitySavesRequireFreshConflictAcknowledgement() throws Exception {
    Instant start=NOW.plusSeconds(100000);UUID one=UUID.randomUUID(),two=UUID.randomUUID();
    var executor=Executors.newFixedThreadPool(2);
    try {
      var results=executor.invokeAll(List.<Callable<ScheduleSave>>of(()->save(one,draft(A,start,List.of(STAFF),STAFF,null,-1)),()->save(two,draft(B,start,List.of(STAFF),STAFF,null,-1))));
      var first=results.get(0).get();var second=results.get(1).get();assertThat(first.saved()^second.saved()).isTrue();
      var blocked=first.saved()?second:first;UUID blockedId=first.saved()?two:one;UUID entity=first.saved()?B:A;
      assertThat(blocked.conflicts()).hasSize(1);
      assertThat(save(blockedId,draft(entity,start,List.of(STAFF),STAFF,blocked.acknowledgement(),-1)).saved()).isTrue();
    } finally {executor.shutdownNow();}
  }
  @Test void def006_onlyTheEarliestActivePeriodIsSentAndItsResultKeepsTheVersion() {
    UUID job=UUID.randomUUID();jdbc.update("insert into public.vwork_jobs(id,entity_id,vwork_job_id,customer_name,description,vwork_status,fetched_at) values (?,?,?,'Customer','Service','ASSIGNED',now())",job,A,"def6-"+job);
    UUID first=UUID.randomUUID(),later=UUID.randomUUID();Instant start=NOW.plusSeconds(1500000);
    save(later,new ScheduleDraft(A,"OPERATIONAL",job,null,null,null,null,"",start.plusSeconds(86400),start.plusSeconds(90000),List.of(STAFF),null,-1,null));
    save(first,new ScheduleDraft(A,"OPERATIONAL",job,null,null,null,null,"",start,start.plusSeconds(7200),List.of(STAFF),null,-1,null));
    var repo=new ScheduleRepository(jdbc);
    var target=repo.pushTarget(job).orElseThrow();
    assertThat(target.entryId()).isEqualTo(first);
    assertThat(target.vworkJobId()).isEqualTo("def6-"+job);
    assertThat(target.jobClosed()).isFalse();
    tx.executeWithoutResult(s->repo.syncResult(job,target,"SYNCED",null));
    var sent=repo.find(first).orElseThrow();var notSent=repo.find(later).orElseThrow();
    assertThat(sent.syncStatus()).isEqualTo("SYNCED");assertThat(sent.lastSyncedAt()).isNotNull();assertThat(sent.version()).isZero();
    assertThat(notSent.syncStatus()).isEqualTo("FAILED");assertThat(notSent.syncError()).isEqualTo("VWORK_LATER_PERIOD_NOT_SENT");
    // A result for a time that has since changed is not recorded against the period.
    jdbc.update("update public.schedule_entries set starts_at=starts_at+interval '1 hour',ends_at=ends_at+interval '1 hour' where id=?",first);
    tx.executeWithoutResult(s->repo.syncResult(job,target,"FAILED","VWORK_UNAVAILABLE"));
    assertThat(repo.find(first).orElseThrow().syncStatus()).isEqualTo("SYNCED");
    tx.execute(s->service.cancel(DIRECTOR,first,0));
    assertThat(repo.pushTarget(job).orElseThrow().entryId()).isEqualTo(later);
    // Leave no pushed state behind for tests that read every schedule row.
    jdbc.update("update public.schedule_entries set sync_status='PENDING',sync_error=null,last_synced_at=null where job_id=?",job);
  }
  @Test void def005_theJobTypeIsStoredOnlyForAQuoteNeededVisit() {
    UUID id=UUID.randomUUID();Instant start=NOW.plusSeconds(2500000);
    save(id,draft(A,start,List.of(STAFF),STAFF,null,-1));
    assertThatThrownBy(()->jdbc.update("update public.schedule_entries set vwork_template_ref='12' where id=?",id)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    jdbc.update("update public.schedule_entries set outcome='QUOTE_NEEDED',findings='x',vwork_template_ref='12' where id=?",id);
    assertThat(new ScheduleRepository(jdbc).find(id).orElseThrow().vworkTemplateRef()).isEqualTo("12");
    assertThatThrownBy(()->jdbc.update("update public.schedule_entries set vwork_template_ref='abc' where id=?",id)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  }
  @Test void ac06_08_09_20_jobPeriodsSupportIndependentWorkersAndNeverChangeBilling() {
    UUID job=UUID.randomUUID();jdbc.update("insert into public.vwork_jobs(id,entity_id,vwork_job_id,customer_name,description,vwork_status,fetched_at) values (?,?,?,'Customer','Service','ASSIGNED',now())",job,A,"job-"+job);
    var ids=new ArrayList<UUID>();
    for(int day=0;day<3;day++) {
      UUID id=UUID.randomUUID();ids.add(id);Instant start=NOW.plusSeconds(200000+day*86400);
      var d=new ScheduleDraft(A,"OPERATIONAL",job,null,null,null,null,"",start,start.plusSeconds(3600),List.of(STAFF),null,-1,null);
      var saved=save(id,d).entry();
      // DEF-006: a saved work period waits for the vWork push instead of being marked unsupported.
      assertThat(saved.syncStatus()).isEqualTo("PENDING");
      assertThat(saved.syncError()).isNull();
      assertThat(saved.jobStatus()).isEqualTo("ASSIGNED");
      assertThat(saved.customerName()).isEqualTo("Customer");
      assertThat(saved.description()).isEqualTo("Service");
    }
    var choices=service.choices(DIRECTOR,A,"JOBS","job-"+job,1);assertThat(choices.items().getFirst().schedulingStatus()).isEqualTo("Scheduled");
    var other=new ScheduleDraft(A,"OPERATIONAL",job,null,null,null,null,"",NOW.plusSeconds(900000),NOW.plusSeconds(903600),List.of(STAFF,OTHER),null,-1,null);
    UUID otherId=UUID.randomUUID(); ids.add(otherId);
    assertThat(save(otherId,other).entry().employeeIds()).containsExactlyInAnyOrder(STAFF,OTHER);
    for(var id:ids)tx.execute(s->service.cancel(DIRECTOR,id,0));
    assertThat(service.choices(DIRECTOR,A,"JOBS","job-"+job,1).items().getFirst().schedulingStatus()).isEqualTo("Unscheduled");
    assertThat(jdbc.queryForObject("select invoicing_status from public.vwork_jobs where id=?",String.class,job)).isEqualTo("NOT_COMPLETED");
    assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_operations where job_id=?",Integer.class,job)).isZero();
  }
  @Test void ac13_standardCannotUseApiToModifySharedOrHistoricAssignments() {
    UUID id=UUID.randomUUID();var d=draft(A,NOW.plusSeconds(9000000),List.of(STAFF,OTHER),STAFF,null,-1);save(id,d);
    assertThatThrownBy(()->tx.execute(s->service.save(STANDARD,id,draft(A,d.startsAt(),List.of(STAFF),STAFF,null,0)))).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThat(count("schedule_assignments",id)).isEqualTo(2);
  }
  @Test void ac23_schemaRetainsLegacyJobsAndHasNoAutomaticExternalReplay() {
    assertThat(jdbc.queryForObject("select count(*) from public.schedule_entries where sync_status='SYNCED'",Integer.class)).isZero();
    assertThat(jdbc.queryForObject("select relrowsecurity from pg_class where oid='public.schedule_entries'::regclass",Boolean.class)).isTrue();
    assertThat(jdbc.queryForObject("select has_table_privilege('authenticated','public.schedule_entries','SELECT')",Boolean.class)).isFalse();
    assertThat(jdbc.queryForObject("select has_table_privilege('service_role','public.schedule_events','UPDATE')",Boolean.class)).isFalse();
  }
  @Test void ac10_newConcurrentConflictInvalidatesPreviousAcknowledgement() {
    Instant start=NOW.plusSeconds(4000000);UUID first=UUID.randomUUID(),second=UUID.randomUUID(),third=UUID.randomUUID();
    save(first,draft(A,start,List.of(STAFF),STAFF,null,-1));
    var preview=save(second,draft(B,start,List.of(STAFF),STAFF,null,-1));
    var thirdPreview=save(third,draft(A,start,List.of(STAFF),STAFF,null,-1));
    assertThat(save(third,draft(A,start,List.of(STAFF),STAFF,thirdPreview.acknowledgement(),-1)).saved()).isTrue();
    var recheck=save(second,draft(B,start,List.of(STAFF),STAFF,preview.acknowledgement(),-1));
    assertThat(recheck.saved()).isFalse();assertThat(recheck.conflicts()).hasSize(2);assertThat(recheck.acknowledgement()).isNotEqualTo(preview.acknowledgement());
  }
  @Test void ac07_missingWrongEntityAndTerminalJobsCannotBecomeNewWork() {
    UUID job=UUID.randomUUID();jdbc.update("insert into public.vwork_jobs(id,entity_id,vwork_job_id,vwork_status,fetched_at) values (?,?,?,'COMPLETED',now())",job,A,"terminal-"+job);
    for(var entry:List.of(Map.entry(A,job),Map.entry(B,job),Map.entry(A,UUID.randomUUID()))){
      var d=new ScheduleDraft(entry.getKey(),"OPERATIONAL",entry.getValue(),null,null,null,null,"",NOW.plusSeconds(5000000),NOW.plusSeconds(5003600),List.of(STAFF),null,-1,null);
      assertThatThrownBy(()->save(UUID.randomUUID(),d)).hasMessageContaining("existing active");
    }
  }
  @Test void ac14_inactiveHistoryCanBeRetainedButNotNewlyAssignedOrMovedIntoFuture() {
    Instant start=NOW.minusSeconds(1000000);UUID id=UUID.randomUUID();
    save(id,draft(A,start,List.of(STAFF,OTHER),STAFF,null,-1));
    jdbc.update("update public.staff_users set active=false where id=?",OTHER);
    try {
      assertThat(save(id,draft(A,start,List.of(STAFF,OTHER),STAFF,null,0)).saved()).isTrue();
      assertThat(count("schedule_assignments",id)).isEqualTo(2);
      assertThatThrownBy(()->save(UUID.randomUUID(),draft(A,start.minusSeconds(7200),List.of(OTHER),OTHER,null,-1))).hasMessageContaining("active employees");
      assertThatThrownBy(()->save(id,draft(A,NOW.plusSeconds(6000000),List.of(STAFF,OTHER),STAFF,null,1))).hasMessageContaining("active employees");
    } finally {jdbc.update("update public.staff_users set active=true where id=?",OTHER);}
  }
  @Test void ac08_archiveBetweenAccessCheckAndContextLockRejectsMutation() {
    UUID id=UUID.randomUUID();
    var repository=org.mockito.Mockito.spy(new ScheduleRepository(jdbc));
    org.mockito.Mockito.doAnswer(call->{
      try(var independent=DriverManager.getConnection(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());var statement=independent.prepareStatement("update public.entities set archived_at=now() where id=?")) {statement.setObject(1,A);statement.executeUpdate();}
      return call.callRealMethod();
    }).when(repository).lockContext(A);
    var checked=new ScheduleService(repository,new EntityService(new EntityRepository(jdbc)),Clock.fixed(NOW,ZoneOffset.UTC));
    try {
      assertThatThrownBy(()->tx.execute(s->checked.save(DIRECTOR,id,draft(A,NOW.plusSeconds(7000000),List.of(STAFF),STAFF,null,-1)))).hasMessageContaining("connected");
      assertThat(jdbc.queryForObject("select count(*) from public.schedule_entries where id=?",Integer.class,id)).isZero();
    } finally {jdbc.update("update public.entities set archived_at=null where id=?",A);}
  }
  @Test void srFr12_aNewQuotingAppointmentWithNeitherRequestNorContactIsRejectedAndNothingIsStored() {
    UUID id=UUID.randomUUID();
    var d=new ScheduleDraft(A,"QUOTING",null,"Customer","021 000","Auckland","Visit","",NOW.plusSeconds(12000000),NOW.plusSeconds(12003600),List.of(STAFF),STAFF,-1,null);
    assertThatThrownBy(()->save(id,d)).hasMessageContaining("Link a service request or a contact");
    assertThat(jdbc.queryForObject("select count(*) from public.schedule_entries where id=?",Integer.class,id)).isZero();
  }
  @Test void scheduleContact_linksAreEntityTenantScopedAndDoNotOverwriteScheduleSnapshots() {
    UUID contact=UUID.randomUUID(),id=UUID.randomUUID();
    UUID tenant=jdbc.queryForObject("select tenant_id from public.xero_entity_connections where entity_id=?",UUID.class,A);
    UUID grant=jdbc.queryForObject("select grant_id from public.xero_entity_connections where entity_id=?",UUID.class,A);
    var access=new com.airconcepts.dashboard.xero.TenantAccess(A,tenant,grant,"synthetic");
    var cache=new ScheduleContactRepository(jdbc);
    var profile=new ScheduleContactService.Details(contact,A,"Xero customer","021 000","1 Contact Street","PO Box 1",NOW);
    tx.executeWithoutResult(s->cache.remember(DIRECTOR,access,profile));
    var d=new ScheduleDraft(A,"QUOTING",null,"Customer","Copied phone","Actual visit address","Visit","",NOW.plusSeconds(11000000),NOW.plusSeconds(11003600),List.of(STAFF),STAFF,-1,null,contact);
    var created=save(id,d).entry();assertThat(created.xeroContactId()).isEqualTo(contact);assertThat(created.xeroContactName()).isEqualTo("Xero customer");
    tx.executeWithoutResult(s->cache.remember(DIRECTOR,access,new ScheduleContactService.Details(contact,A,"Xero customer","New phone","New contact address","",NOW.plusSeconds(1))));
    assertThat(service.get(DIRECTOR,id).siteAddress()).isEqualTo("Actual visit address");assertThat(service.get(DIRECTOR,id).contactDetails()).isEqualTo("Copied phone");
    var other=new ScheduleDraft(B,"QUOTING",null,"Customer","Phone","Address","Visit","",d.startsAt(),d.endsAt(),List.of(OTHER),OTHER,-1,null,contact);
    assertThatThrownBy(()->save(UUID.randomUUID(),other)).hasMessageContaining("contact");
    jdbc.update("update public.xero_entity_connections set tenant_id=? where entity_id=?",UUID.randomUUID(),A);
    try {
      var edit=new ScheduleDraft(A,"QUOTING",null,d.customerName(),d.contactDetails(),d.siteAddress(),d.description(),"Note",d.startsAt(),d.endsAt(),d.employeeIds(),d.responsibleId(),0,null,contact);
      assertThatThrownBy(()->save(id,edit)).hasMessageContaining("contact");
      var unlinked=new ScheduleDraft(A,"QUOTING",null,d.customerName(),d.contactDetails(),d.siteAddress(),d.description(),"Note",d.startsAt(),d.endsAt(),d.employeeIds(),d.responsibleId(),0,null,null);
      assertThat(save(id,unlinked).entry().xeroContactId()).isNull();assertThat(service.get(DIRECTOR,id).siteAddress()).isEqualTo("Actual visit address");
    } finally {jdbc.update("update public.xero_entity_connections set tenant_id=? where entity_id=?",tenant,A);}
    assertThat(jdbc.queryForObject("select has_table_privilege('authenticated','public.schedule_xero_contacts','SELECT')",Boolean.class)).isFalse();
  }
  @Test void def008_jobsAreLabelledAndSearchedByThirdPartyIdWithTheVworkIdAsFallback() {
    UUID named=UUID.randomUUID(),unnamed=UUID.randomUUID();
    jdbc.update("insert into public.vwork_jobs(id,entity_id,vwork_job_id,reference,customer_name,vwork_status,fetched_at) values (?,?,?,?,'Customer','ASSIGNED',now())",named,A,"def8a-"+named,"QU-"+named);
    jdbc.update("insert into public.vwork_jobs(id,entity_id,vwork_job_id,reference,customer_name,vwork_status,fetched_at) values (?,?,?,' ','Customer','ASSIGNED',now())",unnamed,A,"def8b-"+unnamed);
    for(var type:List.of("JOBS","UNSCHEDULED")) {
      for(var search:List.of("QU-"+named,"def8a-"+named))
        assertThat(service.choices(DIRECTOR,A,type,search,1).items()).extracting(ScheduleChoice::label).containsExactly("QU-"+named);
      assertThat(service.choices(DIRECTOR,A,type,"def8b-"+unnamed,1).items()).extracting(ScheduleChoice::label).containsExactly("def8b-"+unnamed);
    }
    Instant start=NOW.plusSeconds(13000000);
    var saved=save(UUID.randomUUID(),new ScheduleDraft(A,"OPERATIONAL",named,null,null,null,null,"",start,start.plusSeconds(3600),List.of(STAFF),null,-1,null)).entry();
    assertThat(saved.jobReference()).isEqualTo("QU-"+named);
    assertThat(saved.externalJobId()).isEqualTo("def8a-"+named);
  }
  @Test void def009_aWorkPeriodShowsCompletedWhileItsVworkJobIsCompleted() {
    UUID job=UUID.randomUUID(),id=UUID.randomUUID();var worker=new CurrentUser(OTHER.toString(),Role.STANDARD_USER);
    jdbc.update("insert into public.vwork_jobs(id,entity_id,vwork_job_id,customer_name,vwork_status,fetched_at) values (?,?,?,'Customer','ASSIGNED',now())",job,A,"def9-"+job);
    Instant start=NOW.plusSeconds(14000000);
    save(id,new ScheduleDraft(A,"OPERATIONAL",job,null,null,null,null,"",start,start.plusSeconds(3600),List.of(OTHER),null,-1,null));
    assertThat(service.get(DIRECTOR,id).status()).isEqualTo("SCHEDULED");
    assertThat(service.assigned(worker)).extracting(ScheduleEntry::id).contains(id);

    jdbc.update("update public.vwork_jobs set vwork_status='COMPLETED' where id=?",job);
    assertThat(service.get(DIRECTOR,id).status()).isEqualTo("COMPLETED");
    assertThat(service.assigned(worker)).extracting(ScheduleEntry::id).doesNotContain(id);
    assertThatThrownBy(()->tx.execute(s->service.cancel(DIRECTOR,id,0))).hasMessageContaining("vWork job is completed");
    var moved=new ScheduleDraft(A,"OPERATIONAL",job,null,null,null,null,"",start.plusSeconds(3600),start.plusSeconds(7200),List.of(OTHER),null,0,null);
    assertThatThrownBy(()->save(id,moved)).hasMessageContaining("Terminal entries");
    // Derived from the job, so nothing is written and a job reopened in vWork is scheduled again.
    assertThat(jdbc.queryForObject("select status from public.schedule_entries where id=?",String.class,id)).isEqualTo("SCHEDULED");
    jdbc.update("update public.vwork_jobs set vwork_status='STARTED' where id=?",job);
    assertThat(service.get(DIRECTOR,id).status()).isEqualTo("SCHEDULED");
    // A cancelled period stays cancelled when the job completes.
    tx.execute(s->service.cancel(DIRECTOR,id,0));
    jdbc.update("update public.vwork_jobs set vwork_status='COMPLETED' where id=?",job);
    assertThat(service.get(DIRECTOR,id).status()).isEqualTo("CANCELLED");
  }
}
