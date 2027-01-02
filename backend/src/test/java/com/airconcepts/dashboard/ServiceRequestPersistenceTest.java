package com.airconcepts.dashboard;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import static org.assertj.core.api.Assertions.*;

import com.airconcepts.dashboard.entities.*;
import com.airconcepts.dashboard.scheduling.*;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.servicerequests.*;
import com.airconcepts.dashboard.vworkjobs.ExternalLinks;
import com.airconcepts.dashboard.vworkjobs.StoredInvoiceRepository;
import com.airconcepts.dashboard.vworkjobs.VworkJobRepository;
import com.airconcepts.dashboard.workitems.QuoteRetentionProcessor;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Real SQL and constraints for service requests on disposable PostgreSQL. No provider or hosted database access. */
class ServiceRequestPersistenceTest {
  static PostgreSQLContainer postgres;
  static JdbcTemplate jdbc;
  static TransactionTemplate tx;
  static ServiceRequestRepository repo;
  static ServiceRequestService service;
  static ServiceRequestSettingsService settings;
  static final UUID A = UUID.randomUUID(), B = UUID.randomUUID(), STAFF = UUID.randomUUID(), MANAGER = UUID.randomUUID();
  static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");
  static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  static final CurrentUser DIRECTOR = new CurrentUser(STAFF.toString(), Role.DIRECTOR),
      STANDARD = new CurrentUser(MANAGER.toString(), Role.STANDARD_USER);

  @BeforeAll static void setup() throws Exception {
    DockerRequirement.check("true".equals(System.getenv("CI")), DockerClientFactory.instance().isDockerAvailable());
    postgres = new PostgreSQLContainer("postgres:17-alpine");
    postgres.start();
    var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    jdbc = new JdbcTemplate(ds);
    tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
    jdbc.execute("create role anon;create role authenticated;create role service_role;create role supabase_auth_admin;"
        + "create schema auth;create table auth.users(id uuid primary key)");
    try (var files = Files.list(Path.of("..", "supabase", "migrations"))) {
      for (var file : files.filter(p -> p.toString().endsWith(".sql")).sorted().toList()) jdbc.execute(Files.readString(file));
    }
    for (var staff : List.of(STAFF, MANAGER)) {
      jdbc.update("insert into auth.users(id) values (?)", staff);
      jdbc.update("insert into public.staff_users(id,email,display_name,role) values (?,?,?,?)", staff, staff + "@example.invalid",
          "Employee " + staff, staff.equals(STAFF) ? "DIRECTOR" : "STANDARD_USER");
    }
    for (var entity : List.of(A, B)) {
      jdbc.update("insert into public.entities(id,code,display_name) values (?,?,?)", entity, entity.toString(), "Entity " + entity);
      UUID grant = UUID.randomUUID();
      jdbc.update("insert into public.xero_grants(id,access_ciphertext,refresh_ciphertext,expires_at,status) values (?,?,?,now()+interval '1 hour','ACTIVE')",
          grant, "synthetic-".repeat(5), "synthetic-".repeat(5));
      jdbc.update("insert into public.xero_entity_connections(entity_id,grant_id,tenant_id,connection_id,tenant_name,verified_at) values (?,?,?,?,?,now())",
          entity, grant, UUID.randomUUID(), UUID.randomUUID(), "Synthetic");
    }
    jdbc.update("insert into public.green_line_entity_settings(entity_id,service_manager_id,default_owner_id) values (?,?,?)", A, MANAGER, STAFF);
    repo = new ServiceRequestRepository(jdbc);
    var entities = new EntityService(new EntityRepository(jdbc));
    service = new ServiceRequestService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), repo, new ServiceRequestRefresher(repo, CLOCK), entities, ExternalLinks.withoutVwork(), CLOCK);
    settings = new ServiceRequestSettingsService(repo, entities);
  }

  @AfterAll static void stop() { if (postgres != null) postgres.stop(); }

  static ServiceRequestDraft draft(UUID entity, String site) {
    return new ServiceRequestDraft(entity, "Synthetic customer", "021 000", site, "No cooling", "", null, "", null, null, null, -1);
  }

  static ServiceRequestDetail create(UUID entity, UUID id, String site) {
    return tx.execute(s -> service.save(DIRECTOR, id, draft(entity, site)));
  }

  static UUID quote(UUID entity, String status, String stage, String vworkJobId, LocalDate expiry) {
    UUID id = UUID.randomUUID();
    jdbc.update("""
        insert into public.work_items(id,entity_id,xero_tenant_id,xero_quote_id,quote_number,xero_quote_status,stage,vwork_job_id,
          quote_expiry_date,quote_total,quote_currency)
        select ?,?,tenant_id,?,?,?,?,?,?,100,'NZD' from public.xero_entity_connections where entity_id=?
        """, id, entity, UUID.randomUUID(), "QU-" + id.toString().substring(0, 8), status, stage, vworkJobId,
        expiry == null ? null : java.sql.Date.valueOf(expiry), entity);
    return id;
  }

  @Test void quoteUer03_retentionKeepsLinkedWorkAndOnlyRemovesDueSentQuotes() {
    UUID entity = UUID.randomUUID(), grant = UUID.randomUUID();
    jdbc.update("insert into public.entities(id,code,display_name) values (?,?,?)", entity, entity.toString(), "Retention test");
    jdbc.update("insert into public.xero_grants(id,access_ciphertext,refresh_ciphertext,expires_at,status) values (?,?,?,now()+interval '1 hour','ACTIVE')",
        grant, "synthetic-".repeat(5), "synthetic-".repeat(5));
    jdbc.update("insert into public.xero_entity_connections(entity_id,grant_id,tenant_id,connection_id,tenant_name,verified_at) values (?,?,?,?,?,now())",
        entity, grant, UUID.randomUUID(), UUID.randomUUID(), "Synthetic");
    jdbc.update("insert into public.green_line_entity_settings(entity_id,enabled) values (?,true)", entity);
    var today = com.airconcepts.dashboard.time.BusinessTime.today(CLOCK);
    UUID due = quote(entity, "SENT", "QUOTED", null, today.minusDays(90));
    UUID linkedDue = quote(entity, "SENT", "QUOTED", null, today.minusDays(90));
    UUID renewed = quote(entity, "SENT", "QUOTED", null, today.minusDays(95));
    UUID recent = quote(entity, "SENT", "QUOTED", null, today.minusDays(89));
    UUID job = quote(entity, "SENT", "QUOTED", "retention-job-" + UUID.randomUUID(), today.minusDays(100));
    UUID invoice = quote(entity, "SENT", "QUOTED", null, today.minusDays(100));
    UUID pending = quote(entity, "SENT", "QUOTED", null, today.minusDays(100));
    jdbc.update("""
        insert into public.external_operations(id,entity_id,work_item_id,kind,status,lookup_reference,request_fingerprint,requested_by)
        values (?,?,?,'VWORK_CREATE_JOB','PENDING','synthetic',?,?)
        """, UUID.randomUUID(), entity, pending, "a".repeat(64), STAFF);
    jdbc.update("update public.work_items set xero_invoice_id=? where id=?", UUID.randomUUID(), invoice);
    UUID accepted = quote(entity, "ACCEPTED", "TO_SCHEDULE", null, today.minusDays(100));
    var refresher = new ServiceRequestRefresher(repo, CLOCK);
    UUID request = UUID.randomUUID();
    tx.execute(s -> service.save(DIRECTOR, request, draft(entity, "Retention site")));
    link(request, ServiceRequestRecordType.QUOTE, linkedDue);
    try {
      tx.executeWithoutResult(s -> new QuoteRetentionProcessor(jdbc, CLOCK, refresher).removeDueQuotes());
      assertThat(jdbc.queryForObject("select dashboard_removed_at is not null from public.work_items where id=?", Boolean.class, due)).isTrue();
      assertThat(jdbc.queryForObject("select dashboard_removed_at is not null from public.work_items where id=?", Boolean.class, renewed)).isTrue();
      var requestAfterRemoval = service.get(DIRECTOR, request);
      assertThat(requestAfterRemoval.summary().status()).isEqualTo(ServiceRequestStatus.QUOTE_DECISION);
      assertThat(requestAfterRemoval.quotes()).anySatisfy(q -> {
        assertThat(q.id()).isEqualTo(linkedDue);
        assertThat(q.removed()).isTrue();
      });
      tx.execute(s -> service.unlink(DIRECTOR, request,
          new ServiceRequestLinkAction(requestAfterRemoval.summary().version(), ServiceRequestRecordType.QUOTE, linkedDue)));
      assertThat(jdbc.queryForObject("select service_request_id is null from public.work_items where id=?", Boolean.class, linkedDue)).isTrue();
      UUID xeroId = jdbc.queryForObject("select xero_quote_id from public.work_items where id=?", UUID.class, renewed);
      int renewedVersion = jdbc.queryForObject("select version from public.work_items where id=?", Integer.class, renewed);
      var renewedQuote = new com.airconcepts.dashboard.xero.XeroQuoteClient.Quote(xeroId, "QU-RENEWED", null,
          com.airconcepts.dashboard.xero.XeroQuoteClient.Status.SENT, null, "Customer", today, today.plusDays(14), NOW,
          java.math.BigDecimal.TEN, "NZD", null, null);
      var quoteState = new com.airconcepts.dashboard.workitems.StageMachine.State(
          com.airconcepts.dashboard.workitems.WorkItemStage.QUOTED, null, null, null, false, Set.of());
      assertThat(new com.airconcepts.dashboard.workitems.sync.QuoteMirrorRepository(jdbc)
          .update(entity, renewed, renewedQuote, quoteState, renewedVersion, NOW, false, null)).isEqualTo(1);
      assertThat(jdbc.queryForObject("select dashboard_removed_at is null from public.work_items where id=?", Boolean.class, renewed)).isTrue();
      for (var kept : List.of(recent, job, invoice, accepted, pending))
        assertThat(jdbc.queryForObject("select dashboard_removed_at is null from public.work_items where id=?", Boolean.class, kept)).isTrue();
      String manualJob = "manual-" + UUID.randomUUID();
      job(entity, manualJob);
      assertThat(new VworkJobRepository(jdbc).attachQuote(entity, manualJob, due)).isZero();
      int version = jdbc.queryForObject("select version from public.work_items where id=?", Integer.class, due);
      var mirroredJob = new com.airconcepts.dashboard.vwork.VworkClient.Job("restored-" + UUID.randomUUID(), "reference", null, null,
          com.airconcepts.dashboard.vwork.VworkClient.Status.UNASSIGNED, null, null, null);
      var state = new com.airconcepts.dashboard.workitems.StageMachine.State(
          com.airconcepts.dashboard.workitems.WorkItemStage.JOB_CREATED, null, null, null, true, Set.of());
      assertThat(new com.airconcepts.dashboard.workitems.sync.VworkMirrorRepository(jdbc)
          .link(entity, due, mirroredJob, state, version, NOW)).isEqualTo(1);
      assertThat(jdbc.queryForObject("select dashboard_removed_at is null from public.work_items where id=?", Boolean.class, due)).isTrue();
      var lifecycle = new com.airconcepts.dashboard.workitems.QuoteLifecycleService(
          new com.airconcepts.dashboard.workitems.WorkItemRepository(jdbc),
          new com.airconcepts.dashboard.workitems.WorkItemReadService(jdbc, CLOCK), jdbc, CLOCK, refresher);
      int initialVersion = jdbc.queryForObject("select version from public.work_items where id=?", Integer.class, recent);
      assertThatThrownBy(() -> tx.execute(s -> lifecycle.setArchived(DIRECTOR, A, recent, initialVersion, true)))
          .isInstanceOf(com.airconcepts.dashboard.web.ApiFailure.class);
      var archived = tx.execute(s -> lifecycle.setArchived(DIRECTOR, entity, recent, initialVersion, true));
      assertThat(archived.summary().archived()).isTrue();
      var restored = tx.execute(s -> lifecycle.setArchived(DIRECTOR, entity, recent, archived.summary().version(), false));
      assertThat(restored.summary().archived()).isFalse();
      var myWork = new com.airconcepts.dashboard.workitems.MyWorkService(jdbc,
          new com.airconcepts.dashboard.workitems.WorkItemReadService(jdbc, CLOCK), CLOCK,
          org.mockito.Mockito.mock(com.airconcepts.dashboard.vworkjobs.VworkJobQueries.class));
      var directorWork = tx.execute(s -> myWork.get(DIRECTOR, entity));
      assertThat(directorWork.needsAction()).extracting(com.airconcepts.dashboard.workitems.WorkItemReadService.Summary::id)
          .contains(recent).doesNotContain(linkedDue);
      var standardWork = tx.execute(s -> myWork.get(STANDARD, entity));
      assertThat(standardWork.needsAction()).isEmpty();
    } finally {
      jdbc.update("update public.green_line_entity_settings set enabled=false where entity_id=?", entity);
    }
  }

  static UUID job(UUID entity, String vworkJobId) {
    UUID id = UUID.randomUUID();
    jdbc.update("insert into public.vwork_jobs(id,entity_id,vwork_job_id,customer_name,vwork_status,fetched_at) values (?,?,?,'Customer','UNASSIGNED',now())",
        id, entity, vworkJobId);
    return id;
  }

  static ServiceRequestDetail link(UUID request, ServiceRequestRecordType type, UUID record) {
    return tx.execute(s -> service.link(DIRECTOR, request,
        new ServiceRequestLinkAction(service.get(DIRECTOR, request).summary().version(), type, record)));
  }

  @Test void def003_confirmedDraftLinksTheExactAssessmentAndAssignsFinance() {
    tx.executeWithoutResult(transaction -> {
      jdbc.update("update public.staff_users set role='FINANCIAL_ADMIN' where id=?",STAFF);
      jdbc.update("update public.green_line_entity_settings set enabled=true,default_owner_id=? where entity_id=?",STAFF,A);
      UUID request=UUID.randomUUID(),visit=UUID.randomUUID(),contact=UUID.randomUUID();
      var created=service.save(DIRECTOR,request,draft(A,"99 Synthetic Road"));
      UUID tenant=jdbc.queryForObject("select tenant_id from public.xero_entity_connections where entity_id=?",UUID.class,A);
      jdbc.update("insert into public.schedule_xero_contacts(entity_id,tenant_id,contact_id,name,contact_details,street_address,postal_address,fetched_at) values (?,?,?,'Synthetic','021','Site','',now())",A,tenant,contact);
      jdbc.update("update public.service_requests set xero_contact_id=?,contact_tenant_id=? where id=?",contact,tenant,request);
      var scheduling=new ScheduleService(new ScheduleRepository(jdbc),new EntityService(new EntityRepository(jdbc)),CLOCK,
          new ServiceRequestScheduleHooks(repo,new ServiceRequestRefresher(repo,CLOCK)));
      Instant start=NOW.plusSeconds(86400L*500);
      scheduling.save(DIRECTOR,visit,new ScheduleViews.ScheduleDraft(A,"QUOTING",null,"Synthetic customer","021","Site","Visit","",
          start,start.plusSeconds(3600),List.of(MANAGER),MANAGER,-1,null,null,request));
      scheduling.complete(DIRECTOR,visit,0,"QUOTE_NEEDED","Inspection",false);
      scheduling.complete(DIRECTOR,visit,0,"QUOTE_NEEDED","Inspection",false);
      assertThat(jdbc.queryForObject("select count(*) from public.schedule_draft_quote_operations where entry_id=?",Integer.class,visit)).isEqualTo(1);
      assertThat(jdbc.queryForObject("select employee_id from public.schedule_preparation_tasks where entry_id=?",UUID.class,visit)).isEqualTo(STAFF);
      assertThat(jdbc.queryForObject("select relrowsecurity from pg_class where oid='public.schedule_draft_quote_operations'::regclass",Boolean.class)).isTrue();
      assertThat(jdbc.queryForObject("select has_table_privilege('authenticated','public.schedule_draft_quote_operations','SELECT')",Boolean.class)).isFalse();
      jdbc.update("update public.schedule_draft_quote_operations set created_at='2000-01-01T00:00:00Z' where entry_id=?",visit);
      var operations=new DraftQuoteOperationRepository(jdbc);
      var operation=operations.claim().orElseThrow();
      assertThat(operation.entryId()).isEqualTo(visit);
      assertThat(operations.stillEligible(operation,tenant)).isTrue();
      assertThat(operations.stillEligible(operation,UUID.randomUUID())).isFalse();
      assertThat(operations.setTenant(operation,tenant)).isTrue();
      UUID providerQuote=UUID.randomUUID(),item=UUID.randomUUID();
      operations.confirmed(operation,providerQuote);
      var pendingLink=operations.confirmed().stream().filter(o->o.entryId().equals(visit)).findFirst().orElseThrow();
      for (int i=0;i<5;i++) operations.linkRetry(pendingLink);
      assertThat(jdbc.queryForObject("select error_code from public.schedule_draft_quote_operations where entry_id=?",String.class,visit)).isEqualTo("QUOTE_LINK_REVIEW_REQUIRED");
      assertThat(jdbc.queryForObject("select link_attempts from public.schedule_draft_quote_operations where entry_id=?",Integer.class,visit)).isEqualTo(5);
      assertThat(operations.confirmed()).noneMatch(o->o.entryId().equals(visit));
      jdbc.update("update public.schedule_draft_quote_operations set error_code=null,link_attempts=0,next_attempt_at=now() where entry_id=?",visit);
      jdbc.update("""
          insert into public.work_items(id,entity_id,xero_tenant_id,xero_quote_id,quote_number,xero_quote_status,stage,customer_name)
          values (?,?,?,?,?,'DRAFT','QUOTED','Synthetic customer')
          """,item,A,tenant,providerQuote,"QU-DEF003");
      var confirmed=operations.confirmed().stream().filter(o->o.entryId().equals(visit)).findFirst().orElseThrow();
      assertThat(confirmed.reference()).isEqualTo(created.summary().reference());
      UUID changedContact=UUID.randomUUID();
      jdbc.update("insert into public.schedule_xero_contacts(entity_id,tenant_id,contact_id,name,contact_details,street_address,postal_address,fetched_at) values (?,?,?,'Other','021','Site','',now())",A,tenant,changedContact);
      jdbc.update("update public.service_requests set xero_contact_id=? where id=?",changedContact,request);
      assertThat(operations.link(confirmed)).isFalse();
      jdbc.update("update public.service_requests set xero_contact_id=? where id=?",contact,request);
      assertThat(operations.link(confirmed)).isTrue();
      assertThat(jdbc.queryForObject("select status from public.schedule_draft_quote_operations where entry_id=?",String.class,visit)).isEqualTo("LINKED");
      assertThat(jdbc.queryForObject("select quote_item_id from public.schedule_entries where id=?",UUID.class,visit)).isEqualTo(item);
      assertThat(jdbc.queryForObject("select service_request_id from public.work_items where id=?",UUID.class,item)).isEqualTo(request);
      assertThat(jdbc.queryForObject("select owner_id from public.work_items where id=?",UUID.class,item)).isEqualTo(STAFF);
      assertThat(jdbc.queryForObject("select status from public.schedule_preparation_tasks where entry_id=?",String.class,visit)).isEqualTo("COMPLETED");
      transaction.setRollbackOnly();
    });
  }

  @Test void def003_quoteAlreadyOnAnotherVisitDoesNotCancelTheQueuedDraft() {
    tx.executeWithoutResult(transaction -> {
      UUID request=UUID.randomUUID(),first=UUID.randomUUID(),second=UUID.randomUUID();
      service.save(DIRECTOR,request,draft(A,"99 Synthetic Road"));
      var scheduling=new ScheduleService(new ScheduleRepository(jdbc),new EntityService(new EntityRepository(jdbc)),CLOCK,
          new ServiceRequestScheduleHooks(repo,new ServiceRequestRefresher(repo,CLOCK)));
      Instant start=NOW.plusSeconds(86400L*600);
      for (var pair:List.of(Map.entry(first,start),Map.entry(second,start.plusSeconds(7200))))
        scheduling.save(DIRECTOR,pair.getKey(),new ScheduleViews.ScheduleDraft(A,"QUOTING",null,"Synthetic customer","021","Site","Visit","",
            pair.getValue(),pair.getValue().plusSeconds(3600),List.of(MANAGER),MANAGER,-1,null,null,request));
      scheduling.complete(DIRECTOR,second,0,"QUOTE_NEEDED","Inspection",false);
      UUID item=quote(A,"DRAFT","QUOTED",null,null);
      jdbc.update("update public.schedule_entries set status='QUOTED',quote_item_id=? where id=?",item,first);
      repo.lockScheduling();
      repo.matchOnlyAwaitingVisit(A,request,item,STAFF);
      assertThat(jdbc.queryForObject("select status from public.schedule_entries where id=?",String.class,second)).isEqualTo("AWAITING_QUOTE");
      assertThat(jdbc.queryForObject("select status from public.schedule_draft_quote_operations where entry_id=?",String.class,second)).isEqualTo("QUEUED");
      transaction.setRollbackOnly();
    });
  }

  @Test void srFr07_quoteAutoLinkChecksCreationTimeEntityAndManualUnlink() {
    UUID request = UUID.randomUUID();
    var detail = create(A, request, "98 Auto Link Road");
    String ref = detail.summary().reference();
    var scheduling = new ScheduleService(new ScheduleRepository(jdbc), new EntityService(new EntityRepository(jdbc)), CLOCK,
        new ServiceRequestScheduleHooks(repo, new ServiceRequestRefresher(repo, CLOCK)));
    UUID visit = UUID.randomUUID();
    Instant start = NOW.plusSeconds(86400L * 400);
    tx.execute(s -> scheduling.save(DIRECTOR, visit, new ScheduleViews.ScheduleDraft(A, "QUOTING", null, "Synthetic customer",
        "021 000", "98 Auto Link Road", "No cooling", "", start, start.plusSeconds(3600), List.of(MANAGER), MANAGER,
        -1, null, null, request)));
    tx.execute(s -> scheduling.complete(STANDARD, visit, 0, "QUOTE_NEEDED", "Inspection needed", false));
    UUID item = quote(A, "DRAFT", "QUOTED", null, null);
    UUID quoteId = jdbc.queryForObject("select xero_quote_id from public.work_items where id=?", UUID.class, item);
    jdbc.update("update public.work_items set xero_quote_reference=? where id=?", "Job " + ref, item);
    UUID tenant = jdbc.queryForObject("select tenant_id from public.xero_entity_connections where entity_id=?", UUID.class, A);
    UUID grant = jdbc.queryForObject("select grant_id from public.xero_entity_connections where entity_id=?", UUID.class, A);
    var access = new com.airconcepts.dashboard.xero.TenantAccess(A, tenant, grant, "synthetic", Set.of("accounting.invoices.read"));
    var provider = org.mockito.Mockito.mock(com.airconcepts.dashboard.xero.XeroQuoteClient.class);
    var row = new com.airconcepts.dashboard.xero.XeroQuoteClient.Quote(quoteId, "QU-AUTO", "Job " + ref,
        com.airconcepts.dashboard.xero.XeroQuoteClient.Status.DRAFT, null, null, null, null, NOW, null, null, null, List.of());
    var created = jdbc.queryForObject("select created_at from public.service_requests where id=?", java.sql.Timestamp.class, request).toInstant();
    var linking = new QuoteRequestAutoLink(jdbc, provider, repo, new ServiceRequestRefresher(repo, CLOCK), tx);
    org.mockito.Mockito.when(provider.creationEvents(access, quoteId)).thenReturn(List.of(), List.of(created),
        List.of(created.minusSeconds(1)), List.of(created.plusSeconds(1)));
    UUID otherTenant = jdbc.queryForObject("select tenant_id from public.xero_entity_connections where entity_id=?", UUID.class, B);
    UUID otherGrant = jdbc.queryForObject("select grant_id from public.xero_entity_connections where entity_id=?", UUID.class, B);
    var otherAccess = new com.airconcepts.dashboard.xero.TenantAccess(B, otherTenant, otherGrant, "synthetic", Set.of("accounting.invoices.read"));
    linking.link(() -> otherAccess, row);
    org.mockito.Mockito.verifyNoInteractions(provider);
    for (int i = 0; i < 3; i++) {
      linking.link(() -> access, row);
      assertThat(jdbc.queryForObject("select service_request_id from public.work_items where id=?", UUID.class, item)).isNull();
    }
    linking.link(() -> access, row);
    assertThat(jdbc.queryForObject("select service_request_id from public.work_items where id=?", UUID.class, item)).isEqualTo(request);
    assertThat(jdbc.queryForObject("select status from public.schedule_entries where id=?", String.class, visit)).isEqualTo("QUOTED");
    assertThat(jdbc.queryForObject("select count(*) from public.schedule_events where entry_id=? and source='SYSTEM' and actor_id is null and event_type='QUOTE_LINKED'", Integer.class, visit)).isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from public.service_request_events where request_id=? and source='SYSTEM' and event_type='LINKED'", Integer.class, request)).isEqualTo(1);
    tx.execute(s -> service.unlink(DIRECTOR, request, new ServiceRequestLinkAction(service.get(DIRECTOR, request).summary().version(), ServiceRequestRecordType.QUOTE, item)));
    linking.link(() -> access, row);
    assertThat(jdbc.queryForObject("select service_request_id from public.work_items where id=?", UUID.class, item)).isNull();
  }

  @Test void srFr03_srFr04_referencesArePerEntityAndRetriesDoNotConsumeThem() {
    UUID first = UUID.randomUUID();
    var a = create(A, first, "1 Reference Street");
    var again = create(A, first, "1 Reference Street");
    var next = create(A, UUID.randomUUID(), "2 Reference Street");
    var other = create(B, UUID.randomUUID(), "1 Reference Street");
    assertThat(again.summary().reference()).isEqualTo(a.summary().reference());
    assertThat(number(next)).isEqualTo(number(a) + 1);
    assertThat(other.summary().reference()).startsWith("SR-");
    assertThat(a.summary().owner().id()).isEqualTo(MANAGER);
    assertThat(other.summary().owner()).isNull();
    assertThat(other.summary().flags()).contains(ServiceRequestFlag.UNASSIGNED);
  }

  @Test void srFr01_separateContactFieldsSurviveSaveAndReload() {
    UUID id = UUID.randomUUID();
    var fields = new ServiceRequestContactFields("Jo", "jo@example.invalid", "09 000 0000", "021 000 000");
    tx.execute(s -> service.save(DIRECTOR, id, new ServiceRequestDraft(A, "Synthetic customer", null, "4 Contact Street",
        "No cooling", "", null, "", null, null, null, -1, fields)));
    var saved = tx.execute(s -> service.get(DIRECTOR, id));
    assertThat(saved.contactFields()).isEqualTo(fields);
    assertThat(saved.contactDetails()).contains("jo@example.invalid", "Mobile: 021 000 000");
  }

  static int number(ServiceRequestDetail detail) { return Integer.parseInt(detail.summary().reference().substring(3)); }

  @Test void srFr12_unscheduledQueueExcludesScheduledRequestsQuotesAndJobs() {
    UUID request = UUID.randomUUID();
    create(A, request, "Queue eligibility street");
    java.util.function.Supplier<List<UUID>> queue = () -> repo.list(List.of(A), ServiceRequestFilter.UNSCHEDULED, null,
        "Queue eligibility", STAFF, LocalDate.of(2026, 12, 11), ServiceRequestSort.CUSTOMER,
        ServiceRequestSortDirection.ASC, 51, 0).stream().map(ServiceRequestRepository.Row::id).toList();
    assertThat(queue.get()).containsExactly(request);
    UUID visit = UUID.randomUUID();
    tx.executeWithoutResult(s -> {
      jdbc.update("""
          insert into public.schedule_entries(id,entity_id,kind,customer_name,contact_details,site_address,description,
            starts_at,ends_at,responsible_id,created_by,request_hash,service_request_id)
          values (?,?,'QUOTING','Customer','021','Street','Visit',now()+interval '1 day',now()+interval '2 days',?,?,?,?)
          """, visit, A, STAFF, STAFF, "a".repeat(64), request);
      jdbc.update("insert into public.schedule_assignments(entry_id,employee_id) values (?,?)", visit, STAFF);
    });
    assertThat(queue.get()).isEmpty();
    jdbc.update("update public.schedule_entries set status='CANCELLED' where id=?", visit);
    assertThat(queue.get()).containsExactly(request);
    UUID q = quote(A, "DRAFT", "QUOTED", null, null);
    jdbc.update("update public.work_items set service_request_id=? where id=?", request, q);
    assertThat(queue.get()).isEmpty();
    jdbc.update("update public.work_items set service_request_id=null where id=?", q);
    UUID j = job(A, "queue-" + UUID.randomUUID());
    jdbc.update("update public.vwork_jobs set service_request_id=? where id=?", request, j);
    assertThat(queue.get()).isEmpty();
    assertThat(repo.list(List.of(B), ServiceRequestFilter.UNSCHEDULED, null, "Queue eligibility", STAFF,
        LocalDate.of(2026, 12, 11), ServiceRequestSort.CUSTOMER, ServiceRequestSortDirection.ASC, 51, 0)).isEmpty();
  }

  @Test void srInt07_concurrentCreatesOfOneRequestMakeOneRow() throws Exception {
    UUID id = UUID.randomUUID();
    var executor = Executors.newFixedThreadPool(2);
    try {
      var results = executor.invokeAll(List.<Callable<ServiceRequestDetail>>of(
          () -> create(A, id, "3 Race Street"), () -> create(A, id, "3 Race Street")));
      assertThat(results.get(0).get().summary().reference()).isEqualTo(results.get(1).get().summary().reference());
    } finally {
      executor.shutdownNow();
    }
    assertThat(jdbc.queryForObject("select count(*) from public.service_requests where id=?", Integer.class, id)).isEqualTo(1);
  }

  @Test void srFr06_srFr07_srFr08_linksCarryRelatedRecordsAndDeriveTheStatus() {
    UUID id = UUID.randomUUID();
    create(A, id, "4 Link Street");
    String vwork = "sr-" + UUID.randomUUID();
    UUID job = job(A, vwork);
    UUID quote = quote(A, "ACCEPTED", "JOB_CREATED", vwork, null);
    var linked = link(id, ServiceRequestRecordType.QUOTE, quote);
    assertThat(linked.quotes()).hasSize(1);
    assertThat(linked.jobs()).extracting(ServiceRequestJob::id).containsExactly(job);
    assertThat(linked.summary().status()).isEqualTo(ServiceRequestStatus.JOB_TO_SCHEDULE);
    jdbc.update("update public.vwork_jobs set vwork_status='COMPLETED',invoicing_status='READY_TO_INVOICE' where id=?", job);
    var ready = tx.execute(s -> service.get(DIRECTOR, id));
    assertThat(ready.summary().status()).isEqualTo(ServiceRequestStatus.READY_TO_INVOICE);
    assertThat(ready.summary().actionOwner().id()).isEqualTo(STAFF);
    assertThat(tx.execute(s -> service.timeline(DIRECTOR, id)).items()).extracting(ServiceRequestTimelineEntry::eventType)
        .contains("CREATED", "LINKED", "STATUS_CHANGED");
    var unlinked = tx.execute(s -> service.unlink(DIRECTOR, id,
        new ServiceRequestLinkAction(service.get(DIRECTOR, id).summary().version(), ServiceRequestRecordType.QUOTE, quote)));
    assertThat(unlinked.quotes()).isEmpty();
    assertThat(unlinked.jobs()).isEmpty();
    assertThat(unlinked.summary().status()).isEqualTo(ServiceRequestStatus.NEW);
  }

  @Test void srInt02_recordsOfAnotherEntityCannotBeLinkedByTheServiceOrTheDatabase() {
    UUID id = UUID.randomUUID();
    create(A, id, "5 Isolation Street");
    UUID foreign = quote(B, "SENT", "QUOTED", null, null);
    assertThatThrownBy(() -> link(id, ServiceRequestRecordType.QUOTE, foreign)).hasMessageContaining("unavailable");
    assertThatThrownBy(() -> jdbc.update("update public.work_items set service_request_id=? where id=?", id, foreign))
        .hasMessageContaining("work_items_service_request");
  }

  @Test void srFr30_aPaidInvoiceClosesTheRequestAndAReopenStaysOpen() {
    UUID id = UUID.randomUUID();
    create(A, id, "6 Paid Street");
    UUID job = job(A, "sr-" + UUID.randomUUID());
    link(id, ServiceRequestRecordType.JOB, job);
    jdbc.update("""
        update public.vwork_jobs set vwork_status='COMPLETED',invoicing_status='INVOICED',xero_invoice_id=?,
          invoice_status='PAID' where id=?
        """, UUID.randomUUID(), job);
    var closed = tx.execute(s -> service.get(DIRECTOR, id));
    assertThat(closed.summary().status()).isEqualTo(ServiceRequestStatus.CLOSED);
    assertThat(closed.closeReason()).isEqualTo(ServiceRequestCloseReason.PAID);
    var reopened = tx.execute(s -> service.reopen(DIRECTOR, id, new ServiceRequestReopen(closed.summary().version())));
    assertThat(reopened.summary().status()).isEqualTo(ServiceRequestStatus.PAID);
  }

  @Test void srInt07_manualCloseRejectsAnOutdatedVersionAtomically() {
    UUID id = UUID.randomUUID();
    var created = create(A, id, "17 Version Street");
    jdbc.update("update public.service_requests set version=version+1 where id=?", id);
    assertThat(repo.closeIfVersion(id, ServiceRequestCloseReason.OTHER, "Done", NOW, created.summary().version())).isZero();
    assertThat(tx.execute(s -> service.get(DIRECTOR, id)).summary().status()).isNotEqualTo(ServiceRequestStatus.CLOSED);
  }

  @Test void srFr30_aSentUnpaidInvoiceKeepsTheEntityOnTheInvoiceRefresh() {
    UUID id = UUID.randomUUID();
    create(B, id, "11 Unpaid Street");
    UUID job = job(B, "sr-" + UUID.randomUUID());
    link(id, ServiceRequestRecordType.JOB, job);
    UUID invoice = UUID.randomUUID();
    UUID tenant = jdbc.queryForObject("select tenant_id from public.xero_entity_connections where entity_id=?", UUID.class, B);
    jdbc.update("""
        update public.vwork_jobs set vwork_status='COMPLETED',invoicing_status='INVOICED',xero_invoice_id=?,invoice_tenant_id=?,
          invoice_status='AUTHORISED' where id=?
        """, invoice, tenant, job);
    jdbc.update("insert into public.green_line_entity_settings(entity_id,enabled) values (?,true) on conflict(entity_id) do update set enabled=true", B);
    assertThat(repo.awaitingPayment(B)).isTrue();
    assertThat(new VworkJobRepository(jdbc).invoiceRefreshDue(NOW)).contains(B);
    assertThat(new StoredInvoiceRepository(jdbc).linkedToRead(B, tenant)).contains(invoice);
    jdbc.update("insert into public.xero_sales_invoices(entity_id,tenant_id,invoice_id,status) values (?,?,?,'PAID')", B, tenant, invoice);
    assertThat(repo.awaitingPayment(B)).isFalse();
    assertThat(new StoredInvoiceRepository(jdbc).linkedToRead(B, tenant)).doesNotContain(invoice);
    assertThat(tx.execute(s -> service.get(DIRECTOR, id)).closeReason()).isEqualTo(ServiceRequestCloseReason.PAID);
  }

  @Test void srFr19_refreshedVoidedInvoiceOverridesTheJobsCachedStatus() {
    UUID request = UUID.randomUUID();
    create(A, request, "16 Voided Street");
    UUID job = job(A, "sr-" + UUID.randomUUID());
    link(request, ServiceRequestRecordType.JOB, job);
    UUID invoice = UUID.randomUUID();
    UUID tenant = jdbc.queryForObject("select tenant_id from public.xero_entity_connections where entity_id=?", UUID.class, A);
    jdbc.update("update public.vwork_jobs set vwork_status='COMPLETED',invoicing_status='INVOICED',xero_invoice_id=?,invoice_tenant_id=?,invoice_status='AUTHORISED' where id=?", invoice, tenant, job);
    jdbc.update("insert into public.xero_sales_invoices(entity_id,tenant_id,invoice_id,status) values (?,?,?,'VOIDED')", A, tenant, invoice);
    var result = tx.execute(s -> service.get(DIRECTOR, request));
    assertThat(result.summary().status()).isEqualTo(ServiceRequestStatus.READY_TO_INVOICE);
    assertThat(result.summary().nextAction()).isEqualTo(ServiceRequestAction.REVIEW_INVOICE);
    assertThat(result.summary().flags()).contains(ServiceRequestFlag.INVOICE_NEEDS_REVIEW);
  }

  @Test void def011_onlyTheConnectedOrganisationsInvoicesGetALink() {
    UUID request = UUID.randomUUID();
    create(A, request, "18 Invoice Link Street");
    UUID current = job(A, "sr-" + UUID.randomUUID());
    UUID stale = job(A, "sr-" + UUID.randomUUID());
    link(request, ServiceRequestRecordType.JOB, current);
    link(request, ServiceRequestRecordType.JOB, stale);
    UUID invoice = UUID.randomUUID();
    UUID tenant = jdbc.queryForObject("select tenant_id from public.xero_entity_connections where entity_id=?", UUID.class, A);
    String invoiced = "update public.vwork_jobs set invoicing_status='INVOICE_CREATED',xero_invoice_id=?,invoice_tenant_id=? where id=?";
    jdbc.update(invoiced, invoice, tenant, current);
    jdbc.update(invoiced, UUID.randomUUID(), UUID.randomUUID(), stale);
    assertThat(repo.currentInvoiceIds(A, request)).containsExactly(Map.entry(current, invoice));
    assertThat(repo.currentInvoiceIds(B, request)).isEmpty();
  }

  @Test void srFr10_srFr18_anExpiredQuoteIsMarkedOnlyWhenItIsOnARequest() {
    UUID id = UUID.randomUUID();
    create(A, id, "7 Expiry Street");
    LocalDate past = LocalDate.of(2026, 12, 1);
    UUID onRequest = quote(A, "SENT", "QUOTED", null, past);
    UUID loose = quote(A, "SENT", "QUOTED", null, past);
    var linked = link(id, ServiceRequestRecordType.QUOTE, onRequest);
    assertThat(linked.summary().status()).isEqualTo(ServiceRequestStatus.QUOTE_DECISION);
    String codes = "select array_to_string(attention_codes,',') from public.work_items where id=?";
    assertThat(jdbc.queryForObject(codes, String.class, onRequest)).contains("QUOTE_EXPIRED");
    assertThat(jdbc.queryForObject(codes, String.class, loose)).doesNotContain("QUOTE_EXPIRED");
  }

  @Test void srFr21_listFiltersSearchChoicesDuplicatesAndMyWorkRun() {
    UUID id = UUID.randomUUID();
    var created = create(A, id, "8 Search Street");
    for (var filter : ServiceRequestFilter.values()) {
      tx.execute(s -> service.list(DIRECTOR, A, filter, null, "", 1, ServiceRequestSort.WAITING,
          ServiceRequestSortDirection.DESC));
    }
    // SR-UX-03: every sort is valid SQL in both directions.
    for (var sort : ServiceRequestSort.values()) {
      for (var direction : ServiceRequestSortDirection.values()) {
        assertThat(tx.execute(s -> service.list(DIRECTOR, A, ServiceRequestFilter.ALL, null, "", 1, sort, direction))
            .items()).extracting(ServiceRequestSummary::id).contains(id);
      }
    }
    var found = tx.execute(s -> service.list(DIRECTOR, null, ServiceRequestFilter.OPEN, ServiceRequestStatus.NEW, "8 search",
        1, ServiceRequestSort.WAITING, ServiceRequestSortDirection.DESC));
    assertThat(found.items()).extracting(ServiceRequestSummary::id).contains(id);
    assertThat(tx.execute(s -> service.list(DIRECTOR, A, ServiceRequestFilter.OPEN, null, "100%", 1,
        ServiceRequestSort.WAITING, ServiceRequestSortDirection.DESC)).items()).isEmpty();
    assertThat(tx.execute(s -> service.myWork(STANDARD, null)).items()).extracting(ServiceRequestSummary::id).contains(id);
    List<ServiceRequestDuplicate> sameSite = tx.execute(s -> service.duplicates(DIRECTOR, A, "8 SEARCH STREET", null, null));
    assertThat(sameSite).extracting(ServiceRequestDuplicate::id).contains(id);
    List<ServiceRequestDuplicate> excluded = tx.execute(s -> service.duplicates(DIRECTOR, A, "8 Search Street", null, id));
    assertThat(excluded).isEmpty();
    UUID free = quote(A, "SENT", "QUOTED", null, null);
    for (var type : ServiceRequestRecordType.values()) tx.execute(s -> service.choices(DIRECTOR, A, type, ""));
    var link = tx.execute(s -> service.recordLink(DIRECTOR, A, ServiceRequestRecordType.QUOTE, free.toString()));
    assertThat(link.requestId()).isNull();
    assertThat(link.canLink()).isTrue();
    assertThat(created.customerHistory()).isEmpty();
  }

  @Test void srFr24_srFr28_directorSettingsPersist() {
    var saved = tx.execute(s -> settings.save(DIRECTOR, new ServiceRequestSettingsUpdate(A, 5, "!abc12")));
    assertThat(saved.overdueWorkingDays()).isEqualTo(5);
    assertThat(saved.xeroShortCode()).isEqualTo("!abc12");
    assertThatThrownBy(() -> settings.save(STANDARD, new ServiceRequestSettingsUpdate(A, 5, null)))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    tx.execute(s -> settings.save(DIRECTOR, new ServiceRequestSettingsUpdate(A, 3, "")));
  }

  @Test void srFr07_srFr12_srFr15_aVisitScheduledFromARequestCarriesItsQuoteAcross() {
    UUID id = UUID.randomUUID();
    create(A, id, "9 Visit Street");
    var scheduling = new ScheduleService(new ScheduleRepository(jdbc), new EntityService(new EntityRepository(jdbc)), CLOCK,
        new ServiceRequestScheduleHooks(repo, new ServiceRequestRefresher(repo, CLOCK)));
    UUID visit = UUID.randomUUID();
    Instant start = NOW.plusSeconds(86400);
    var draft = new ScheduleViews.ScheduleDraft(A, "QUOTING", null, "Synthetic customer", "021 000", "9 Visit Street", "No cooling",
        "", start, start.plusSeconds(3600), List.of(MANAGER), MANAGER, -1, null, null, id);
    var saved = tx.execute(s -> scheduling.save(DIRECTOR, visit, draft));
    assertThat(saved.entry().serviceRequestId()).isEqualTo(id);
    assertThat(saved.entry().serviceRequestReference()).startsWith("SR-");
    assertThat(tx.execute(s -> service.get(DIRECTOR, id)).summary().status()).isEqualTo(ServiceRequestStatus.ASSESSMENT_SCHEDULED);
    var done = tx.execute(s -> scheduling.complete(STANDARD, visit, 0, "QUOTE_NEEDED", "Compressor failed", true));
    assertThat(done.status()).isEqualTo("AWAITING_QUOTE");
    assertThat(done.findings()).isEqualTo("Compressor failed");
    var awaiting = tx.execute(s -> service.get(DIRECTOR, id));
    assertThat(awaiting.summary().status()).isEqualTo(ServiceRequestStatus.AWAITING_QUOTE);
    assertThat(awaiting.summary().flags()).contains(ServiceRequestFlag.CHARGEABLE_VISIT);
    UUID quote = quote(A, "SENT", "QUOTED", null, null);
    tx.execute(s -> scheduling.linkQuote(STANDARD, visit, done.version(), quote));
    var quoted = tx.execute(s -> service.get(DIRECTOR, id));
    assertThat(quoted.quotes()).extracting(ServiceRequestQuote::id).containsExactly(quote);
    assertThat(quoted.summary().status()).isEqualTo(ServiceRequestStatus.QUOTE_OUT);
  }

  @Test void srFr08_directQuoteLinkAndRemovalUpdateTheOnlyAwaitingVisit() {
    UUID id = UUID.randomUUID();
    create(A, id, "9a Direct quote Street");
    var scheduling = new ScheduleService(new ScheduleRepository(jdbc), new EntityService(new EntityRepository(jdbc)), CLOCK,
        new ServiceRequestScheduleHooks(repo, new ServiceRequestRefresher(repo, CLOCK)));
    UUID visit = UUID.randomUUID();
    Instant start = NOW.plusSeconds(86400L * 200);
    tx.execute(s -> scheduling.save(DIRECTOR, visit, new ScheduleViews.ScheduleDraft(A, "QUOTING", null, "Synthetic customer",
        "021 000", "9a Direct quote Street", "No cooling", "", start, start.plusSeconds(3600), List.of(MANAGER), MANAGER,
        -1, null, null, id)));
    tx.execute(s -> scheduling.complete(STANDARD, visit, 0, "QUOTE_NEEDED", "Compressor failed", false));
    UUID quote = quote(A, "SENT", "QUOTED", null, null);
    var linked = link(id, ServiceRequestRecordType.QUOTE, quote);
    assertThat(linked.summary().status()).isEqualTo(ServiceRequestStatus.QUOTE_OUT);
    assertThat(linked.appointments().getFirst().status()).isEqualTo("QUOTED");
    assertThat(linked.appointments().getFirst().outcome()).isEqualTo("QUOTE_NEEDED");
    assertThat(jdbc.queryForObject("select status from public.schedule_preparation_tasks where entry_id=?", String.class, visit))
        .isEqualTo("COMPLETED");
    var unlinked = tx.execute(s -> service.unlink(DIRECTOR, id,
        new ServiceRequestLinkAction(linked.summary().version(), ServiceRequestRecordType.QUOTE, quote)));
    assertThat(unlinked.summary().status()).isEqualTo(ServiceRequestStatus.AWAITING_QUOTE);
    assertThat(unlinked.appointments().getFirst().outcome()).isEqualTo("QUOTE_NEEDED");
    assertThat(jdbc.queryForObject("select status from public.schedule_preparation_tasks where entry_id=?", String.class, visit))
        .isEqualTo("OUTSTANDING");
  }

  @Test void srFr08_directQuoteLinkDoesNotGuessBetweenAwaitingVisits() {
    UUID id = UUID.randomUUID();
    create(A, id, "9b Multiple visits Street");
    var scheduling = new ScheduleService(new ScheduleRepository(jdbc), new EntityService(new EntityRepository(jdbc)), CLOCK,
        new ServiceRequestScheduleHooks(repo, new ServiceRequestRefresher(repo, CLOCK)));
    for (int n = 0; n < 2; n++) {
      UUID visit = UUID.randomUUID();
      Instant start = NOW.plusSeconds(86400L * (n + 210));
      tx.execute(s -> scheduling.save(DIRECTOR, visit, new ScheduleViews.ScheduleDraft(A, "QUOTING", null, "Synthetic customer",
          "021 000", "9b Multiple visits Street", "No cooling", "", start, start.plusSeconds(3600), List.of(MANAGER), MANAGER,
          -1, null, null, id)));
      tx.execute(s -> scheduling.complete(STANDARD, visit, 0, "QUOTE_NEEDED", "Inspection needed", false));
    }
    var linked = link(id, ServiceRequestRecordType.QUOTE, quote(A, "SENT", "QUOTED", null, null));
    assertThat(linked.summary().status()).isEqualTo(ServiceRequestStatus.QUOTE_OUT);
    assertThat(linked.appointments()).hasSize(2).allSatisfy(visit -> {
      assertThat(visit.status()).isEqualTo("AWAITING_QUOTE");
      assertThat(visit.quoteItemId()).isNull();
      assertThat(visit.outcome()).isEqualTo("QUOTE_NEEDED");
    });
  }

  @Test void qp03_qp05_eachVisitKeepsItsOwnLinesAndOnlyIncludedVisitsAreLinked() {
    UUID id = UUID.randomUUID();
    create(A, id, "9c Quote details Street");
    var preparations = new QuotePreparationRepository(jdbc);
    var scheduling = new ScheduleService(new ScheduleRepository(jdbc), new EntityService(new EntityRepository(jdbc)), CLOCK,
        new ServiceRequestScheduleHooks(repo, new ServiceRequestRefresher(repo, CLOCK)));
    var visits = new ArrayList<UUID>();
    for (int n = 0; n < 3; n++) {
      UUID visit = UUID.randomUUID();
      visits.add(visit);
      Instant start = NOW.plusSeconds(86400L * (n + 950));
      tx.execute(s -> scheduling.save(DIRECTOR, visit, new ScheduleViews.ScheduleDraft(A, "QUOTING", null, "Synthetic customer",
          "021 000", "9c Quote details Street", "No cooling", "", start, start.plusSeconds(3600), List.of(MANAGER), MANAGER,
          -1, null, null, id)));
      var line = new ScheduleViews.QuoteLineDraft("Unit " + n + "\nsecond paragraph", null, null);
      tx.execute(s -> scheduling.complete(STANDARD, visit, 0, "QUOTE_NEEDED", "Inspection", false, null, List.of(line)));
    }
    var saved = preparations.forRequest(A, id);
    assertThat(saved).extracting(ScheduleViews.QuotePreparation::entryId).containsExactlyElementsOf(visits);
    assertThat(saved.getFirst().lines().getFirst().description()).isEqualTo("Unit 0\nsecond paragraph");
    assertThat(preparations.forRequest(B, id)).isEmpty();
    // One quote per request: only the first visit queued an automatic draft.
    assertThat(jdbc.queryForObject("select count(*) from public.schedule_draft_quote_operations where request_id=?",
        Integer.class, id)).isEqualTo(1);
    var edit = List.of(new ScheduleViews.QuoteLineDraft("Edited", java.math.BigDecimal.ONE, java.math.BigDecimal.TEN));
    assertThat(preparations.save(visits.getFirst(), A, id, 0, edit, STAFF)).isTrue();
    assertThat(preparations.save(visits.getFirst(), A, id, 0, edit, STAFF)).isFalse();
    assertThat(preparations.save(visits.getFirst(), B, id, 1, edit, STAFF)).isFalse();

    UUID quote = quote(A, "DRAFT", "QUOTED", null, null);
    tx.executeWithoutResult(s -> repo.matchAwaitingVisits(A, id, quote, STAFF, visits.subList(0, 2)));
    assertThat(jdbc.queryForList("select id from public.schedule_entries where quote_item_id=?", UUID.class, quote))
        .containsExactlyInAnyOrderElementsOf(visits.subList(0, 2));
    assertThat(jdbc.queryForObject("select relrowsecurity from pg_class where oid='public.service_request_quote_preparations'::regclass",
        Boolean.class)).isTrue();
  }

  @Test void srFr13_aVisitThatNeedsNoQuoteCompletesAndWaitsForClosure() {
    UUID id = UUID.randomUUID();
    create(A, id, "10 Resolved Street");
    var scheduling = new ScheduleService(new ScheduleRepository(jdbc), new EntityService(new EntityRepository(jdbc)), CLOCK,
        new ServiceRequestScheduleHooks(repo, new ServiceRequestRefresher(repo, CLOCK)));
    UUID visit = UUID.randomUUID();
    Instant start = NOW.plusSeconds(172800);
    tx.execute(s -> scheduling.save(DIRECTOR, visit, new ScheduleViews.ScheduleDraft(A, "QUOTING", null, "Synthetic customer",
        "021 000", "10 Resolved Street", "No cooling", "", start, start.plusSeconds(3600), List.of(STAFF), STAFF, -1, null, null, id)));
    var done = tx.execute(s -> scheduling.complete(DIRECTOR, visit, 0, "RESOLVED_ON_SITE", "Reset the unit", false));
    assertThat(done.status()).isEqualTo("COMPLETED");
    assertThat(jdbc.queryForObject("select count(*) from public.schedule_preparation_tasks where entry_id=?", Integer.class, visit)).isZero();
    assertThat(tx.execute(s -> service.get(DIRECTOR, id)).summary().status()).isEqualTo(ServiceRequestStatus.CLOSURE_TO_CONFIRM);
  }

  @Test void srInt05_oneUnresolvedContactCreationPerRequestAndPerName() {
    UUID first = UUID.randomUUID(), second = UUID.randomUUID();
    create(A, first, "12 Contact Street");
    create(A, second, "13 Contact Street");
    var operations = new ServiceRequestOperationRepository(jdbc);
    UUID tenant = UUID.randomUUID();
    String name = "a".repeat(64);
    UUID attempt = UUID.randomUUID();
    operations.reserve(attempt, A, first, tenant, name, 1, STAFF, NOW);
    assertThatThrownBy(() -> operations.reserve(UUID.randomUUID(), A, first, tenant, "b".repeat(64), 2, STAFF, NOW))
        .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    assertThatThrownBy(() -> operations.reserve(UUID.randomUUID(), A, second, tenant, name, 1, STAFF, NOW))
        .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    operations.unknown(attempt, "XERO_UNAVAILABLE", null);
    assertThat(operations.active(first)).get().extracting(ServiceRequestOperationRepository.Operation::status).isEqualTo("UNKNOWN");
    operations.succeed(attempt, UUID.randomUUID(), NOW);
    assertThat(operations.active(first)).isEmpty();
    assertThat(operations.attempts(first)).isEqualTo(1);
    UUID failed = UUID.randomUUID();
    operations.reserve(failed, A, second, tenant, name, 1, STAFF, NOW);
    operations.fail(failed, "XERO_REJECTED", 400, NOW);
    assertThat(operations.active(second)).isEmpty();
  }

  @Test void srFr29_workloadReadsOpenRequestsOfTheChosenEntityOnly() {
    UUID mine = UUID.randomUUID(), other = UUID.randomUUID();
    create(A, mine, "14 Workload Street");
    create(B, other, "15 Workload Street");
    var workload = new ServiceRequestWorkloadRepository(jdbc);
    assertThat(workload.items(List.of(A), 1000)).extracting(ServiceRequestWorkloadRepository.Item::id)
        .contains(mine).doesNotContain(other);
    assertThat(workload.items(List.of(A, B), 1000)).extracting(ServiceRequestWorkloadRepository.Item::id)
        .contains(mine, other);
    assertThat(workload.statusCounts(List.of(A))).containsKey(ServiceRequestViews.ServiceRequestStatus.NEW);
    assertThat(workload.people()).containsKey(STAFF);
  }

  @Test void def096_handMadeQuoteReservationsAreSingleAndBlockDeletionAndTheAutomaticPath() {
    UUID request = UUID.randomUUID();
    var created = create(A, request, "96 Synthetic Road").summary();
    var operations = new com.airconcepts.dashboard.servicerequests.ServiceRequestQuoteRepository(jdbc);
    UUID tenant = operations.connectedTenant(A).orElseThrow(), contact = UUID.randomUUID(), first = UUID.randomUUID();
    var operation = new com.airconcepts.dashboard.servicerequests.ServiceRequestQuoteRepository.Operation(first, A, request,
        STAFF, "PENDING", tenant, contact, created.reference(), null);
    tx.executeWithoutResult(s -> {
      assertThat(repo.quoteExpiryDays(A)).isEqualTo(14);
      repo.saveQuoteExpiryDays(A, 30, STAFF);
      assertThat(repo.quoteExpiryDays(A)).isEqualTo(30);
      repo.saveQuoteExpiryDays(A, 14, STAFF);
    });
    operations.reserve(operation);
    assertThatThrownBy(() -> operations.reserve(new com.airconcepts.dashboard.servicerequests.ServiceRequestQuoteRepository.Operation(
        UUID.randomUUID(), A, request, STAFF, "PENDING", tenant, contact, created.reference(), null)))
        .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    assertThat(repo.quoteWritePending(request)).isTrue();
    assertThat(repo.usage(A, request).draftQuotePending()).isTrue();
    operations.fail(first, "XERO_OUTCOME_UNKNOWN", true);
    assertThat(operations.attempts(A, request)).extracting(a -> a.status()).containsExactly("UNKNOWN");
    tx.executeWithoutResult(s -> operations.supersedeUnconfirmed(A, request));
    assertThat(operations.attempts(A, request)).extracting(a -> a.status()).containsExactly("FAILED");

    UUID second = UUID.randomUUID(), providerQuote = UUID.randomUUID(), item = UUID.randomUUID();
    operations.reserve(new com.airconcepts.dashboard.servicerequests.ServiceRequestQuoteRepository.Operation(second, A, request,
        STAFF, "PENDING", tenant, contact, created.reference(), null));
    operations.confirmed(second, providerQuote);
    assertThat(operations.find(second).orElseThrow().externalId()).isEqualTo(providerQuote);
    assertThat(operations.awaitingLink()).isEmpty();
    jdbc.update("update public.service_request_quote_operations set updated_at=now()-interval '1 minute' where operation_id=?", second);
    assertThat(operations.awaitingLink()).extracting(o -> o.operationId()).contains(second);
    assertThat(operations.hasLiveQuote(A, request)).isFalse();
    jdbc.update("""
        insert into public.work_items(id,entity_id,xero_tenant_id,xero_quote_id,quote_number,xero_quote_status,stage,customer_name)
        values (?,?,?,?,?,'DRAFT','QUOTED','Synthetic customer')
        """, item, A, tenant, providerQuote, "QU-DEF096");
    tx.executeWithoutResult(s -> {
      var pending = operations.find(second).orElseThrow();
      assertThat(operations.linkableItem(pending)).contains(item);
      repo.setLink(ServiceRequestRecordType.QUOTE, A, item, request);
      operations.linked(second);
    });
    assertThat(operations.hasLiveQuote(A, request)).isTrue();
    jdbc.update("update public.work_items set xero_quote_status='DECLINED' where id=?", item);
    assertThat(operations.hasLiveQuote(A, request)).isFalse();
    for (var role : List.of("authenticated", "anon")) {
      assertThat(jdbc.queryForObject("select has_table_privilege(?,'public.service_request_quote_operations','SELECT')",
          Boolean.class, role)).isFalse();
    }
  }

  @Test void srInt07_newTablesAreClosedToBrowserRolesAndEventsAreAppendOnly() {
    for (var table : List.of("service_requests", "service_request_counters", "service_request_events", "service_request_operations",
        "service_request_quote_operations")) {
      assertThat(jdbc.queryForObject("select relrowsecurity from pg_class where oid=cast(? as regclass)", Boolean.class,
          "public." + table)).isTrue();
      assertThat(jdbc.queryForObject("select has_table_privilege('authenticated',?,'SELECT')", Boolean.class, "public." + table)).isFalse();
    }
    assertThat(jdbc.queryForObject("select has_table_privilege('service_role','public.service_request_events','UPDATE')", Boolean.class))
        .isFalse();
  }

  private static int version(UUID request) {
    return jdbc.queryForObject("select version from public.service_requests where id=?", Integer.class, request);
  }

  private static void delete(UUID request) {
    int version = version(request);
    tx.executeWithoutResult(s -> service.delete(DIRECTOR, request, version));
  }

  private static List<UUID> listed(ServiceRequestFilter filter) {
    return tx.execute(s -> service.list(DIRECTOR, A, filter, null, "", 1, ServiceRequestSort.WAITING,
        ServiceRequestSortDirection.DESC)).items().stream().map(ServiceRequestSummary::id).toList();
  }

  @Test void def010_aDeletedRequestLeavesEveryViewAndKeepsItsHistory() {
    UUID request = UUID.randomUUID();
    String reference = create(A, request, "10 Delete Road").summary().reference();
    int open = tx.execute(s -> service.list(DIRECTOR, A, ServiceRequestFilter.OPEN, null, "", 1,
        ServiceRequestSort.WAITING, ServiceRequestSortDirection.DESC)).counts().open();

    delete(request);
    delete(request);

    for (var filter : ServiceRequestFilter.values()) assertThat(listed(filter)).doesNotContain(request);
    assertThat(tx.execute(s -> service.list(DIRECTOR, A, ServiceRequestFilter.OPEN, null, "", 1,
        ServiceRequestSort.WAITING, ServiceRequestSortDirection.DESC)).counts().open()).isEqualTo(open - 1);
    assertThat(repo.find(request)).isEmpty();
    assertThat(repo.duplicates(A, "10 Delete Road", null, null)).isEmpty();
    var workload = new ServiceRequestWorkloadRepository(jdbc);
    assertThat(workload.items(List.of(A), 1000)).extracting(ServiceRequestWorkloadRepository.Item::id).doesNotContain(request);
    assertThat(jdbc.queryForObject("select reference from public.service_requests where id=? and deleted_by=?",
        String.class, request, STAFF)).isEqualTo(reference);
    assertThat(jdbc.queryForObject("select count(*) from public.service_request_events where request_id=? and event_type='DELETED'",
        Integer.class, request)).isEqualTo(1);
  }

  @Test void def010_linkedRecordsBlockDeletionAndAreLeftAlone() {
    UUID request = UUID.randomUUID();
    create(A, request, "11 Delete Road");
    UUID item = quote(A, "SENT", "QUOTED", null, null);
    link(request, ServiceRequestRecordType.QUOTE, item);

    assertThat(tx.execute(s -> service.deletion(DIRECTOR, request)).blockers()).containsExactly("1 Xero quote is linked.");
    assertThatThrownBy(() -> delete(request)).hasMessageContaining("cannot be deleted");
    assertThat(repo.find(request)).isPresent();
    assertThat(jdbc.queryForObject("select service_request_id from public.work_items where id=?", UUID.class, item))
        .isEqualTo(request);

    UUID jobbed = UUID.randomUUID();
    create(A, jobbed, "12 Delete Road");
    UUID job = job(A, "def010-job");
    jdbc.update("update public.vwork_jobs set invoice_number='INV-DEF010' where id=?", job);
    link(jobbed, ServiceRequestRecordType.JOB, job);
    assertThat(tx.execute(s -> service.deletion(DIRECTOR, jobbed)).blockers())
        .containsExactly("1 vWork job is linked.", "1 Xero invoice is linked.");
  }

  @Test void def010_aCancelledVisitDoesNotBlockAndStopsPointingAtTheRequest() {
    UUID request = UUID.randomUUID(), visit = UUID.randomUUID();
    create(A, request, "13 Delete Road");
    var schedules = new ScheduleRepository(jdbc);
    var scheduling = new ScheduleService(schedules, new EntityService(new EntityRepository(jdbc)), CLOCK,
        new ServiceRequestScheduleHooks(repo, new ServiceRequestRefresher(repo, CLOCK)));
    Instant start = NOW.plusSeconds(86400L * 700);
    tx.execute(s -> scheduling.save(DIRECTOR, visit, new ScheduleViews.ScheduleDraft(A, "QUOTING", null, "Synthetic customer",
        "021 000", "13 Delete Road", "No cooling", "", start, start.plusSeconds(3600), List.of(MANAGER), MANAGER,
        -1, null, null, request)));
    assertThat(tx.execute(s -> service.deletion(DIRECTOR, request)).deletable()).isFalse();
    tx.execute(s -> scheduling.cancel(DIRECTOR, visit, 0));

    delete(request);

    assertThat(schedules.find(visit)).get().satisfies(entry -> {
      assertThat(entry.serviceRequestId()).isNull();
      assertThat(entry.serviceRequestReference()).isNull();
    });
    assertThat(jdbc.queryForObject("select service_request_id from public.schedule_entries where id=?", UUID.class, visit))
        .isEqualTo(request);
  }
  @Test void def009_theRequestShowsAWorkPeriodCompletedOnceItsVworkJobIs() {
    UUID request = UUID.randomUUID(), period = UUID.randomUUID();
    create(A, request, "9 Completion Street");
    UUID job = job(A, "def9-" + request);
    link(request, ServiceRequestRecordType.JOB, job);
    tx.executeWithoutResult(s -> {
      jdbc.update("""
          insert into public.schedule_entries(id,entity_id,kind,job_id,customer_name,contact_details,site_address,description,notes,
            starts_at,ends_at,sync_status,created_by,request_hash,service_request_id)
          values (?,?,'OPERATIONAL',?,'Customer','021','Auckland','Repair','',now(),now()+interval '1 hour','PENDING',?,repeat('0',64),?)
          """, period, A, job, STAFF, request);
      jdbc.update("insert into public.schedule_assignments(entry_id,employee_id) values (?,?)", period, STAFF);
    });
    assertThat(service.get(DIRECTOR, request).appointments().getFirst().status()).isEqualTo("SCHEDULED");
    jdbc.update("update public.vwork_jobs set vwork_status='COMPLETED',invoicing_status='READY_TO_INVOICE' where id=?", job);
    assertThat(service.get(DIRECTOR, request).appointments().getFirst().status()).isEqualTo("COMPLETED");
  }
}
