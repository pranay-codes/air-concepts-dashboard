package com.airconcepts.dashboard;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import static org.assertj.core.api.Assertions.*;

import com.airconcepts.dashboard.entities.*;
import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.scheduling.*;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.servicerequests.*;
import com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import com.airconcepts.dashboard.vwork.*;
import com.airconcepts.dashboard.vworkjobs.ExternalLinks;
import com.airconcepts.dashboard.vworkjobs.VworkJobRepository;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import com.airconcepts.dashboard.xero.XeroInvoiceClient;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** FR-01, FR-02, BUG-02: the migration, constraints and SQL on disposable PostgreSQL. No provider or hosted database access. */
class OperationalJobPersistenceTest {
  static PostgreSQLContainer postgres;
  static JdbcTemplate jdbc;
  static TransactionTemplate tx;
  static ScheduleService schedule;
  static ServiceRequestService requests;
  static ServiceRequestRepository requestRepo;
  static ScheduledJobRepository jobs;
  static VisitInvoiceRepository invoices;
  static final UUID A = UUID.randomUUID(), B = UUID.randomUUID(), STAFF = UUID.randomUUID(), CONTACT = UUID.randomUUID();
  static final Instant NOW = Instant.parse("2026-12-30T00:00:00Z");
  static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  static final CurrentUser DIRECTOR = new CurrentUser(STAFF.toString(), Role.DIRECTOR);
  static int day;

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
    jdbc.update("insert into auth.users(id) values (?)", STAFF);
    jdbc.update("insert into public.staff_users(id,email,display_name,role) values (?,?,'Employee','DIRECTOR')", STAFF, STAFF + "@example.invalid");
    for (var entity : List.of(A, B)) {
      UUID grant = UUID.randomUUID();
      jdbc.update("insert into public.entities(id,code,display_name) values (?,?,?)", entity, entity.toString(), "Entity " + entity);
      jdbc.update("insert into public.xero_grants(id,access_ciphertext,refresh_ciphertext,expires_at,status) values (?,?,?,now()+interval '1 hour','ACTIVE')",
          grant, "synthetic-".repeat(5), "synthetic-".repeat(5));
      jdbc.update("insert into public.xero_entity_connections(entity_id,grant_id,tenant_id,connection_id,tenant_name,verified_at) values (?,?,?,?,?,now())",
          entity, grant, UUID.randomUUID(), UUID.randomUUID(), "Synthetic");
    }
    jdbc.update("""
        insert into public.schedule_xero_contacts(entity_id,tenant_id,contact_id,name,contact_details,street_address,postal_address,fetched_at)
        select entity_id,tenant_id,?,'Synthetic customer','','','',now() from public.xero_entity_connections where entity_id=?
        """, CONTACT, A);
    var entities = new EntityService(new EntityRepository(jdbc));
    requestRepo = new ServiceRequestRepository(jdbc);
    var refresher = new ServiceRequestRefresher(requestRepo, CLOCK);
    requests = new ServiceRequestService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), requestRepo, refresher, entities, ExternalLinks.withoutVwork(), CLOCK);
    schedule = new ScheduleService(new ScheduleRepository(jdbc), entities, CLOCK, new ServiceRequestScheduleHooks(requestRepo, refresher));
    jobs = new ScheduledJobRepository(jdbc);
    invoices = new VisitInvoiceRepository(jdbc);
  }
  @AfterAll static void stop() { if (postgres != null) postgres.stop(); }

  static UUID request() {
    UUID id = UUID.randomUUID();
    tx.execute(s -> requests.save(DIRECTOR, id, new ServiceRequestDraft(A, "Synthetic customer", "Alex", "12 Queen Street, Auckland", "No cooling",
        "", null, "", null, null, null, -1)));
    jdbc.update("""
        update public.service_requests set contact_phone='021 000 000',xero_contact_id=?,
          contact_tenant_id=(select tenant_id from public.xero_entity_connections where entity_id=?) where id=?
        """, CONTACT, A, id);
    return id;
  }
  static ScheduleDraft draft(UUID request, String type, UUID booking) {
    Instant start = NOW.plus(Duration.ofDays(++day));
    return new ScheduleDraft(A, "OPERATIONAL", null, null, null, null, null, "", start, start.plusSeconds(3600), List.of(STAFF), null, -1,
        null, null, request, type, booking);
  }
  static UUID book(UUID request, String type, UUID booking) {
    UUID id = UUID.randomUUID();
    assertThat(tx.execute(s -> schedule.save(DIRECTOR, id, draft(request, type, booking))).saved()).isTrue();
    return id;
  }
  static Optional<ScheduledJobRepository.Claim> claim(UUID booking, Instant at) {
    return tx.execute(s -> jobs.claim(booking, at, Duration.ofMinutes(2), Duration.ofMinutes(10)));
  }
  static UUID vworkJob(UUID entity, String external) {
    UUID id = UUID.randomUUID();
    jdbc.update("insert into public.vwork_jobs(id,entity_id,vwork_job_id,customer_name,description,vwork_status,fetched_at) values (?,?,?,'Customer','Service','ASSIGNED',now())",
        id, entity, external);
    return id;
  }

  @Test void fr01_twoDaysShareOneJobAndOnlyOneAttemptRunsAtATime() {
    UUID request = request(), first = book(request, "MAINTENANCE", null), second = book(request, "MAINTENANCE", first);
    assertThat(jdbc.queryForObject("select count(*) from public.schedule_job_operations where request_id=?", Integer.class, request)).isEqualTo(1);
    assertThat(requests.get(DIRECTOR, request).summary().status()).isEqualTo(ServiceRequestStatus.JOB_TO_CREATE);
    assertThat(requestRepo.hasUnfinishedJob(request)).isTrue();

    assertThat(new ScheduleRepository(jdbc).jobOf(first)).isEmpty();
    var claimed = claim(first, NOW).orElseThrow();
    assertThat(claimed.issue()).isEqualTo("No cooling");
    assertThat(claimed.phone()).isEqualTo("021 000 000");
    assertThat(claimed.template()).isNull();
    assertThat(claim(first, NOW)).isEmpty();
    tx.executeWithoutResult(s -> jobs.failed(first, "VWORK_OUTCOME_UNKNOWN", true));
    assertThat(claim(first, NOW.plusSeconds(30))).isEmpty();
    var retry = claim(first, NOW.plusSeconds(121)).orElseThrow();
    assertThat(retry.reference()).isEqualTo(claimed.reference());

    String external = "fr01-" + first;
    UUID job = vworkJob(A, external);
    tx.executeWithoutResult(s -> jobs.sending(retry));
    assertThat(tx.<Boolean>execute(s -> jobs.succeeded(retry, external))).isTrue();
    assertThat(claim(first, NOW.plusSeconds(9999))).isEmpty();
    for (UUID id : List.of(first, second)) assertThat(schedule.get(DIRECTOR, id).jobId()).isEqualTo(job);
    jdbc.update("insert into public.vwork_employee_mappings(entity_id,employee_id,worker_id,updated_by) values (?,?,'22',?),(?,?,'33',?)",
        B, STAFF, STAFF, A, STAFF, STAFF);
    var target = new ScheduleRepository(jdbc).pushTarget(job).orElseThrow();
    assertThat(target.entryId()).isEqualTo(first);
    assertThat(target.employeeCount()).isOne();
    assertThat(target.workerId()).isEqualTo("33");
    jdbc.update("update public.vwork_jobs set work_site='Work site' where id=?", job);
    assertThat(schedule.get(DIRECTOR, second).siteAddress()).isEqualTo("Work site");
    assertThat(new VworkJobRepository(jdbc).bookedWork(A, job)).hasValueSatisfying(work -> {
      assertThat(work.contactId()).isEqualTo(CONTACT);
      assertThat(work.issue()).isEqualTo("No cooling");
      assertThat(work.siteAddress()).isEqualTo("12 Queen Street, Auckland");
    });
    assertThat(new VworkJobRepository(jdbc).bookedWork(B, job)).isEmpty();
    assertThat(requests.get(DIRECTOR, request).jobs()).hasSize(1);

    // FR-01 AC-5: the add-day form sends the job and booking, without the request.
    Instant start = NOW.plus(Duration.ofDays(++day));
    UUID third = UUID.randomUUID();
    var period = new ScheduleDraft(A, "OPERATIONAL", job, null, null, null, null, "", start, start.plusSeconds(3600),
        List.of(STAFF), null, -1, null, null, null, "MAINTENANCE", first);
    assertThat(tx.execute(s -> schedule.save(DIRECTOR, third, period)).saved()).isTrue();
    var saved = schedule.get(DIRECTOR, third);
    assertThat(saved.serviceRequestId()).isEqualTo(request);
    assertThat(saved.bookingId()).isEqualTo(first);
    assertThat(saved.jobId()).isEqualTo(job);

    // FR-02 AC-8: follow-up quoting stays on the same request, independent of the maintenance booking.
    var visit = UUID.randomUUID();
    Instant next = NOW.plus(Duration.ofDays(++day));
    var followUp = new ScheduleDraft(A, "QUOTING", null, "Synthetic customer", "Alex", "12 Queen Street, Auckland",
        "Price replacement", "", next, next.plusSeconds(3600), List.of(STAFF), STAFF, -1, null, null, request);
    assertThat(tx.execute(s -> schedule.save(DIRECTOR, visit, followUp)).saved()).isTrue();
    tx.execute(s -> schedule.complete(DIRECTOR, visit, 0, "QUOTE_NEEDED", "Replacement required", false));
    assertThat(jdbc.queryForObject("select count(*) from public.schedule_draft_quote_operations where request_id=? and entry_id=? and status='QUEUED'",
        Integer.class, request, visit)).isEqualTo(1);
    assertThat(schedule.get(DIRECTOR, visit).jobId()).isNull();
  }

  static String reference(UUID booking) {
    return jdbc.queryForObject("select reference from public.schedule_job_operations where id=?", String.class, booking);
  }
  @Test void fr01_bookingsAreNamedAfterTheirRequestAndNumberedOnlyWhenTheNameIsTaken() {
    UUID request = request();
    String number = requests.get(DIRECTOR, request).summary().reference();
    UUID first = book(request, "BREAKDOWN", null), second = book(request, "BREAKDOWN", null);
    assertThat(reference(first)).isEqualTo(number);
    assertThat(reference(second)).isEqualTo(number + "-2");
    // Another entity's request can have the same number, and a job already in vWork can use the next name.
    UUID mirrored = vworkJob(B, "fr01-name-" + first);
    jdbc.update("update public.vwork_jobs set reference=? where id=?", number + "-3", mirrored);
    assertThat(reference(book(request, "MAINTENANCE", null))).isEqualTo(number + "-4");
    assertThatThrownBy(() -> jdbc.update("update public.schedule_job_operations set reference=? where id=?", number, second))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("update public.schedule_job_operations set reference='SR-1' where id=?", second))
        .isInstanceOf(DataIntegrityViolationException.class);
    jdbc.update("update public.schedule_job_operations set reference=? where id=?", number + "-d8819618", second);

    var claimed = claim(first, NOW).orElseThrow();
    assertThat(claimed.sentBefore()).isFalse();
    var mirror = new com.airconcepts.dashboard.workitems.sync.VworkMirrorRepository(jdbc);
    assertThat(mirror.bookedJob(A, "unknown", number)).isFalse();
    tx.executeWithoutResult(s -> jobs.sending(claimed));
    assertThat(mirror.bookedJob(A, "unknown", number)).isTrue();
    assertThat(mirror.bookedJob(B, "unknown", number)).isFalse();
    tx.executeWithoutResult(s -> jobs.failed(first, "VWORK_OUTCOME_UNKNOWN", true));
    var retry = claim(first, NOW.plusSeconds(121)).orElseThrow();
    assertThat(retry.sentBefore()).isTrue();
    String external = "fr01-named-" + first;
    vworkJob(A, external);
    assertThat(tx.<Boolean>execute(s -> jobs.succeeded(retry, external))).isTrue();
    assertThat(mirror.bookedJob(A, external, "renamed in vWork")).isTrue();
  }

  @Test void fr01_anotherEntitysVworkJobIsNeverLinked() {
    UUID request = request(), first = book(request, "BREAKDOWN", null);
    var claimed = claim(first, NOW).orElseThrow();
    String external = "fr01-other-" + first;
    vworkJob(B, external);
    tx.executeWithoutResult(s -> jobs.sending(claimed));
    assertThat(tx.<Boolean>execute(s -> jobs.succeeded(claimed, external))).isFalse();
  }

  @Test void fr01_theDatabaseStillRefusesJobWorkWithoutAJobOrABooking() {
    UUID request = request(), first = book(request, "BREAKDOWN", null);
    assertThatThrownBy(() -> jdbc.update("update public.schedule_entries set job_operation_id=null where id=?", first))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("update public.schedule_entries set job_type='SUPPLY_INSTALLATION' where id=?", first))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(requestRepo.awaitingJob(A, first)).isTrue();
    int version = requests.get(DIRECTOR, request).summary().version();
    assertThatThrownBy(() -> tx.execute(s -> requests.unlink(DIRECTOR, request,
        new ServiceRequestLinkAction(version, ServiceRequestRecordType.APPOINTMENT, first)))).hasMessageContaining("Cancel the booking");
  }

  @Test void fr01_aCancelledBookingCreatesNoJobAndLeavesTheRequestOpenForNewWork() {
    UUID request = request(), first = book(request, "BREAKDOWN", null);
    tx.execute(s -> schedule.cancel(DIRECTOR, first, 0));
    assertThat(claim(first, NOW)).isEmpty();
    assertThat(requests.get(DIRECTOR, request).summary().status()).isEqualTo(ServiceRequestStatus.NEW);
  }

  @Test void fr01_theDirectorsTemplateIsUsedOnlyWhileItBelongsToTheEntity() {
    jdbc.update("insert into public.vwork_entity_templates(entity_id,template_ref,is_default,created_by) values (?,'4242',true,?)", A, STAFF);
    var service = new VworkJobTypeTemplatesService(jdbc, new VworkTemplatesRepository(jdbc), new GreenLineSettingsRepository(jdbc));
    var choice = new VworkJobTypeTemplatesService.Choice("4242", null);
    var stored = tx.execute(s -> service.save(DIRECTOR, A, choice));
    assertThat(stored).isEqualTo(choice);
    assertThat(service.get(DIRECTOR, A)).isEqualTo(choice);
    UUID breakdown = book(request(), "BREAKDOWN", null), maintenance = book(request(), "MAINTENANCE", null);
    assertThat(claim(breakdown, NOW).orElseThrow().template()).isEqualTo("4242");
    assertThat(claim(maintenance, NOW).orElseThrow().template()).isNull();
    tx.execute(s -> service.save(DIRECTOR, B, new VworkJobTypeTemplatesService.Choice(null,"788"), java.util.Set.of("788")));
    assertThat(service.get(DIRECTOR, B).maintenance()).isEqualTo("788");
    assertThat(service.get(DIRECTOR, A)).isEqualTo(choice);
  }

  @Test void bug02_aChargeableVisitQueuesOneInvoiceThatDrivesItsRequest() {
    UUID request = request(), visit = UUID.randomUUID();
    Instant start = NOW.minusSeconds(7200);
    tx.execute(s -> schedule.save(DIRECTOR, visit, new ScheduleDraft(A, "QUOTING", null, "Synthetic customer", "Alex", "12 Queen Street, Auckland",
        "No cooling", "", start, start.plusSeconds(3600), List.of(STAFF), STAFF, -1, null, null, request)));
    for (int i = 0; i < 2; i++) tx.execute(s -> schedule.complete(DIRECTOR, visit, 0, "RESOLVED_ON_SITE", "Reset the unit", true));
    assertThat(jdbc.queryForObject("select count(*) from public.schedule_visit_invoice_operations where entry_id=?", Integer.class, visit)).isEqualTo(1);

    assertThat(requestRepo.visitInvoiceLocksRequest(A, visit)).isTrue();
    int version = requests.get(DIRECTOR, request).summary().version();
    assertThatThrownBy(() -> tx.execute(s -> requests.unlink(DIRECTOR, request,
        new ServiceRequestLinkAction(version, ServiceRequestRecordType.APPOINTMENT, visit)))).hasMessageContaining("invoice");
    var op = tx.execute(s -> invoices.claim()).orElseThrow();
    assertThat(requestRepo.visitInvoiceLocksRequest(A, visit)).isTrue();
    assertThat(op.entryId()).isEqualTo(visit);
    assertThat(op.contactId()).isEqualTo(CONTACT);
    assertThat(op.issue()).isEqualTo("No cooling");
    var none = tx.execute(s -> invoices.claim());
    assertThat(none).isEmpty();
    UUID tenant = op.contactTenantId();
    var invoice = new XeroInvoiceClient.WorkflowInvoice(UUID.randomUUID(), "INV-9", InvoiceStatus.DRAFT, BigDecimal.ZERO, BigDecimal.ZERO, null, false, op.reference());
    assertThat(tx.<Boolean>execute(s -> invoices.created(op, tenant, invoice))).isTrue();
    tx.executeWithoutResult(s -> new ServiceRequestRefresher(requestRepo, CLOCK).refresh(List.of(request)));
    var detail = requests.get(DIRECTOR, request);
    assertThat(detail.summary().status()).isEqualTo(ServiceRequestStatus.INVOICE_DRAFT);
    assertThat(detail.appointments()).singleElement().satisfies(a -> assertThat(a.invoice().invoiceNumber()).isEqualTo("INV-9"));
    assertThat(requestRepo.awaitingPayment(A)).isTrue();
    assertThat(requestRepo.visitInvoiceLocksRequest(A, visit)).isTrue();
    assertThat(requestRepo.visitInvoiceLocksRequest(B, visit)).isFalse();
  }

  @Test void bug02_onlyConfirmedNonCreationReleasesTheVisitLink() {
    UUID request = request(), visit = UUID.randomUUID();
    Instant start = NOW.plus(Duration.ofDays(++day));
    tx.execute(s -> schedule.save(DIRECTOR, visit, new ScheduleDraft(A, "QUOTING", null, "Synthetic customer", "Alex", "12 Queen Street, Auckland",
        "No cooling", "", start, start.plusSeconds(3600), List.of(STAFF), STAFF, -1, null, null, request)));
    tx.execute(s -> schedule.complete(DIRECTOR, visit, 0, "RESOLVED_ON_SITE", "Reset the unit", true));
    var op = tx.execute(s -> invoices.claim()).orElseThrow();
    assertThat(op.entryId()).isEqualTo(visit);
    invoices.failed(op, "INVOICE_LOOKUP_UNAVAILABLE", false);
    assertThat(requestRepo.visitInvoiceLocksRequest(A, visit)).isTrue();
    jdbc.update("update public.schedule_visit_invoice_operations set error_code='XERO_INVOICE_REJECTED' where entry_id=?", visit);
    assertThat(requestRepo.visitInvoiceLocksRequest(A, visit)).isFalse();
    int version = requests.get(DIRECTOR, request).summary().version();
    tx.execute(s -> requests.unlink(DIRECTOR, request, new ServiceRequestLinkAction(version, ServiceRequestRecordType.APPOINTMENT, visit)));
    UUID other = request();
    int otherVersion = requests.get(DIRECTOR, other).summary().version();
    tx.execute(s -> requests.link(DIRECTOR, other, new ServiceRequestLinkAction(otherVersion, ServiceRequestRecordType.APPOINTMENT, visit)));
    assertThat(schedule.get(DIRECTOR, visit).serviceRequestId()).isEqualTo(other);
    assertThat(tx.<Optional<VisitInvoiceRepository.Operation>>execute(s -> invoices.claim())).isEmpty();
  }

  @Test void migration_theNewTablesAreClosedToBrowserRoles() {
    for (String table : List.of("schedule_job_operations", "schedule_visit_invoice_operations", "vwork_job_type_templates")) {
      assertThat(jdbc.queryForObject("select relrowsecurity from pg_class where oid=?::regclass", Boolean.class, "public." + table)).isTrue();
      for (String role : List.of("anon", "authenticated"))
        assertThat(jdbc.queryForObject("select has_table_privilege(?,?,'select,insert,update,delete')", Boolean.class, role, "public." + table)).isFalse();
    }
  }
}
