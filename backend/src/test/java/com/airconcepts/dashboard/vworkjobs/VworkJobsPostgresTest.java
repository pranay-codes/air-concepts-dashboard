package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.airconcepts.dashboard.DockerRequirement;
import com.airconcepts.dashboard.invoices.InvoiceJobLinks;
import com.airconcepts.dashboard.invoices.InvoiceStatus;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.vwork.MockVworkClient;
import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkCredential;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import com.airconcepts.dashboard.workitems.operations.InvoiceGateway;
import com.airconcepts.dashboard.workitems.sync.VworkJobSink;
import com.airconcepts.dashboard.xero.DraftInvoice;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import com.airconcepts.dashboard.xero.XeroInvoiceClient;
import com.airconcepts.dashboard.xero.XeroSyncCursors;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * CI-only disposable PostgreSQL coverage for the vWork Jobs SQL and workflow, running as the least-privilege service role.
 * Never run against a hosted database.
 */
class VworkJobsPostgresTest {
  private static PostgreSQLContainer postgres;
  private static JdbcTemplate jdbc;
  private static TransactionTemplate transaction;

  /** An in-memory Xero whose invoices a test can mark as sent. */
  private static final class FakeXero implements InvoiceGateway {
    final Map<UUID, XeroInvoiceClient.WorkflowInvoice> invoices = new LinkedHashMap<>();
    @Override public boolean available() { return true; }
    @Override public Search find(TenantAccess access, String jobId, String quoteNumber) {
      var matches = new ArrayList<XeroInvoiceClient.WorkflowInvoice>();
      for (var invoice : invoices.values())
        if (invoice.reference() != null && ((jobId != null && invoice.reference().contains(jobId)) || (quoteNumber != null && invoice.reference().contains(quoteNumber))))
          matches.add(invoice);
      return new Search(matches, true);
    }
    @Override public XeroInvoiceClient.WorkflowInvoice read(TenantAccess access, UUID id) { return invoices.get(id); }
    @Override public XeroInvoiceClient.WorkflowInvoice create(TenantAccess access, DraftInvoice draft, UUID operation) {
      return add(draft.reference(), InvoiceStatus.DRAFT, false);
    }
    XeroInvoiceClient.WorkflowInvoice add(String reference, InvoiceStatus status, boolean sent) {
      var id = UUID.randomUUID();
      var invoice = new XeroInvoiceClient.WorkflowInvoice(id, "INV-" + (invoices.size() + 1), status, BigDecimal.TEN, BigDecimal.TEN, null, sent,
          reference, null, LocalDate.of(2026, 12, 2));
      invoices.put(id, invoice);
      return invoice;
    }
    void send(UUID id) {
      var old = invoices.get(id);
      invoices.put(id, new XeroInvoiceClient.WorkflowInvoice(id, old.number(), InvoiceStatus.AUTHORISED, old.total(), old.amountDue(), null, true,
          old.reference(), old.contactId(), old.date()));
    }
  }

  @BeforeAll static void start() throws Exception {
    DockerRequirement.check("true".equals(System.getenv("CI")), DockerClientFactory.instance().isDockerAvailable());
    postgres = new PostgreSQLContainer("postgres:17-alpine");
    postgres.start();
    var datasource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    jdbc = new JdbcTemplate(datasource);
    transaction = new TransactionTemplate(new DataSourceTransactionManager(datasource));
    jdbc.execute("create role anon; create role authenticated; create role service_role bypassrls; create role supabase_auth_admin; "
        + "create schema auth; create table auth.users(id uuid primary key)");
    try (var migrations = Files.list(Path.of("..", "supabase", "migrations"))) {
      for (var file : migrations.filter(p -> p.toString().endsWith(".sql")).sorted().toList()) jdbc.execute(Files.readString(file));
    }
  }

  @AfterAll static void stop() { if (postgres != null) postgres.stop(); }

  /** Each case runs inside one transaction as the service role and is rolled back. */
  private static void rolledBack(Consumer<World> test) {
    transaction.executeWithoutResult(tx -> {
      var world = new World();
      jdbc.execute("set local role service_role");
      test.accept(world);
      tx.setRollbackOnly();
    });
  }

  private static final class World {
    final Clock clock = Clock.fixed(Instant.parse("2026-12-02T01:00:00Z"), ZoneOffset.UTC);
    final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID(), grant = UUID.randomUUID();
    final UUID admin = staff("FINANCIAL_ADMIN", "Synthetic finance"), director = staff("DIRECTOR", "Synthetic director"),
        otherAdmin = staff("FINANCIAL_ADMIN", "Another admin");
    final VworkJobRepository repository = new VworkJobRepository(jdbc);
    final VworkJobRecorder recorder = new VworkJobRecorder(repository, 7);
    final MockVworkClient vwork = new MockVworkClient();
    final VworkCredential credential = new VworkCredential("synthetic");
    final FakeXero xero = new FakeXero();
    final TenantAccess access;
    final VworkJobNoteService notes;
    final CompletedJobWorkflow workflow;
    final VworkConnectionService vworkConnections = mock(VworkConnectionService.class);
    final List<String> sent = new ArrayList<>();
    final JobNotificationService emails;

    World() {
      jdbc.update("insert into public.entities(id,code,display_name) values (?,?,?)", entity, "t-" + entity, "Synthetic entity");
      jdbc.update("insert into public.xero_grants(id,access_ciphertext,refresh_ciphertext,expires_at,status) values (?,?,?,now(),'ACTIVE')",
          grant, "synthetic-access-ciphertext-padded-to-schema-minimum", "synthetic-refresh-ciphertext-padded-to-schema-minimum");
      jdbc.update("insert into public.xero_entity_connections(entity_id,grant_id,tenant_id,connection_id,tenant_name,verified_at) values (?,?,?,?,?,now())",
          entity, grant, tenant, UUID.randomUUID(), "Synthetic");
      jdbc.update("insert into public.green_line_entity_settings(entity_id,enabled,default_owner_id) values (?,true,?)", entity, admin);
      access = new TenantAccess(entity, tenant, grant, "t", Set.of("accounting.invoices.read", "accounting.invoices"));
      when(vworkConnections.syncAccess()).thenReturn(new VworkConnectionService.Access("1", credential, vwork, true));
      var xeroConnections = mock(XeroConnectionService.class);
      when(xeroConnections.systemAccess(entity)).thenReturn(access);
      notes = new VworkJobNoteService(new VworkJobNoteRepository(jdbc), vworkConnections, Clock.systemUTC());
      workflow = new CompletedJobWorkflow(repository, xero, xeroConnections, notes, transaction, clock);
      emails = new JobNotificationService(jdbc, (to, subject, text) -> sent.add(to + "|" + subject + "|" + text), ExternalLinks.withoutVwork(),
          Clock.systemUTC(), "https://dashboard.example.invalid");
    }

    /** A job created directly in vWork, in one of this entity's groups, then read into the dashboard. */
    VworkClient.Job vworkJob(boolean completed) {
      var created = vwork.manualJob(Set.of("9001"), List.of());
      if (!completed) return created;
      vwork.complete(created.id(), clock.instant().minusSeconds(600));
      return vwork.job(credential, created.id());
    }
    /** A job created in vWork has no third-party ID, so Xero is searched for this phrase instead. */
    static String ref(VworkClient.Job job) { return "vWork job " + job.id(); }
    VworkJobRecorder.Recorded record(VworkClient.Job job, Instant readAt) { return recorder.record(entity, job, readAt, VworkJobSink.Source.WEBHOOK); }
    UUID idOf(String vworkJobId) { return jdbc.queryForObject("select id from public.vwork_jobs where vwork_job_id=?", UUID.class, vworkJobId); }
    String invoicing(String vworkJobId) { return jdbc.queryForObject("select invoicing_status from public.vwork_jobs where vwork_job_id=?", String.class, vworkJobId); }
  }

  @Test void glvj13_quoteLinkUsesTheJobsEntityAndCannotBeReused() {
    rolledBack(world -> {
      var job = world.vworkJob(true);
      world.record(job, world.clock.instant());
      UUID item = UUID.randomUUID();
      jdbc.update("""
          insert into public.work_items(id,entity_id,xero_tenant_id,xero_quote_id,quote_number,xero_quote_status,customer_name,stage)
          values (?,?,?,gen_random_uuid(),'QU-13','ACCEPTED','Customer','TO_SCHEDULE')
          """, item, world.entity, world.tenant);
      assertThat(world.repository.attachQuote(UUID.randomUUID(), job.id(), item)).isZero();
      assertThat(world.repository.attachQuote(world.entity, job.id(), item)).isEqualTo(1);
      assertThat(world.repository.quoteFor(world.entity, job.id())).hasValueSatisfying(q -> assertThat(q.workItemId()).isEqualTo(item));
      assertThat(world.repository.attachQuote(world.entity, job.id(), item)).isZero();
    });
  }

  @Test void jobSheetQueueIsIdempotentAndRetryIsScopedToTheLinkedInvoiceAndEntity() {
    rolledBack(world -> {
      var job = world.vworkJob(true);
      world.record(job, world.clock.instant());
      UUID jobRow = world.idOf(job.id()), invoice = UUID.randomUUID();
      jdbc.update("update public.vwork_jobs set xero_invoice_id=?,invoice_tenant_id=? where id=?", invoice, world.tenant, jobRow);
      var queue = new JobSheetRepository(jdbc);
      queue.enqueue(world.entity, jobRow, world.tenant, invoice);
      queue.enqueue(world.entity, jobRow, world.tenant, invoice);
      var lease = Instant.now().plusSeconds(300);
      var first = queue.claim(lease).orElseThrow();
      assertThat(first.invoice()).isEqualTo(invoice);
      assertThat(first.vworkJobId()).isEqualTo(job.id());
      assertThat(queue.claim(lease)).isEmpty();
      assertThat(queue.startUpload(first, 8, "a".repeat(64))).isTrue();
      queue.failed(first, true, "XERO_UNAVAILABLE", 0, null);
      assertThat(queue.retry(UUID.randomUUID(), job.id())).isFalse();
      assertThat(queue.retry(world.entity, job.id())).isTrue();
      assertThat(queue.startUpload(first, 8, "b".repeat(64))).isFalse();
      var retry = queue.claim(lease).orElseThrow();
      assertThat(retry.invoice()).isEqualTo(first.invoice());
      assertThat(retry.uploadSha256()).isEqualTo("a".repeat(64));
      queue.attached(retry, UUID.randomUUID());
      assertThat(queue.view(world.entity, job.id()).status()).isEqualTo(JobSheetRepository.Status.ATTACHED);
      assertThat(queue.retry(world.entity, job.id())).isFalse();
      assertThat(queue.request(world.entity, job.id(), UUID.randomUUID(), JobSheetRepository.Action.RECREATE)).isFalse();
      assertThat(queue.request(world.entity, job.id(), invoice, JobSheetRepository.Action.RECREATE)).isTrue();
      assertThat(queue.request(world.entity, job.id(), invoice, JobSheetRepository.Action.RECREATE)).isFalse();
      var recreation = queue.claim(lease).orElseThrow();
      assertThat(recreation.attachmentId()).isNotNull();
      assertThat(recreation.uploadSha256()).isNull();
      assertThat(queue.startUpload(recreation, 8, "c".repeat(64))).isTrue();
      queue.failed(recreation, false, "XERO_RATE_LIMITED", 429, null);
      assertThat(queue.retry(world.entity, job.id())).isTrue();
      assertThat(queue.claim(lease).orElseThrow().uploadSha256()).isNull();
    });
  }

  @Test void glVjManualCreateRequiresALinkedInvoiceAndIsScopedToEntity() {
    rolledBack(world -> {
      var job = world.vworkJob(true);
      world.record(job, world.clock.instant());
      UUID jobRow = world.idOf(job.id()), invoice = UUID.randomUUID();
      var queue = new JobSheetRepository(jdbc);
      assertThat(queue.request(world.entity, job.id(), invoice, JobSheetRepository.Action.CREATE)).isFalse();
      jdbc.update("update public.vwork_jobs set xero_invoice_id=?,invoice_tenant_id=? where id=?",
          invoice, world.tenant, jobRow);
      assertThat(queue.request(UUID.randomUUID(), job.id(), invoice, JobSheetRepository.Action.CREATE)).isFalse();
      assertThat(queue.request(world.entity, job.id(), UUID.randomUUID(), JobSheetRepository.Action.CREATE)).isFalse();
      assertThat(queue.request(world.entity, job.id(), invoice, JobSheetRepository.Action.CREATE)).isTrue();
      assertThat(queue.request(world.entity, job.id(), invoice, JobSheetRepository.Action.CREATE)).isFalse();
      assertThat(queue.view(world.entity, job.id()).status()).isEqualTo(JobSheetRepository.Status.PENDING);
    });
  }

  @Test void glvj12_automaticDraftInvoicesDefaultOnAndASystemAttemptIsRecordedWithoutAUser() {
    rolledBack(world -> {
      var settings = new com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository(jdbc);
      assertThat(settings.autoDraftInvoiceEnabled(world.entity)).isTrue();
      assertThat(settings.autoDraftInvoiceEnabled(UUID.randomUUID())).isFalse();
      var job = world.vworkJob(true);
      world.record(job, world.clock.instant());
      UUID jobRow = world.idOf(job.id()), operation = UUID.randomUUID();
      var operations = new VworkJobOperationRepository(jdbc);
      operations.reserve(operation, world.entity, jobRow, 1, World.ref(job), "a".repeat(64), null);
      world.repository.event(world.entity, jobRow, null, "SYSTEM", "INVOICE_REQUESTED", null, null, operation.toString());
      assertThat(operations.unknown(operation, "XERO_CREATE_UNCONFIRMED", null)).isEqualTo(1);
      assertThat(operations.latest(jobRow)).hasValueSatisfying(op -> assertThat(op.status()).isEqualTo("UNKNOWN"));
      jdbc.update("update public.green_line_entity_settings set auto_draft_invoice_enabled=false where entity_id=?", world.entity);
      assertThat(settings.autoDraftInvoiceEnabled(world.entity)).isFalse();
    });
  }

  private static UUID staff(String role, String name) {
    var id = UUID.randomUUID();
    jdbc.update("insert into auth.users(id) values (?)", id);
    jdbc.update("insert into public.staff_users(id,email,display_name,role) values (?,?,?,?)", id, id + "@example.invalid", name, role);
    return id;
  }

  @Test void glvj04_aCompletedJobWithNoInvoiceIsAssignedOnceAndEmailedOnceAcrossRepeatedEvents() {
    rolledBack(world -> {
      var job = world.vworkJob(true);
      assertThat(world.record(job, world.clock.instant()).evaluate()).isTrue();
      world.workflow.evaluate(world.entity, job.id());
      world.workflow.evaluate(world.entity, job.id());
      assertThat(world.invoicing(job.id())).isEqualTo("READY_TO_INVOICE");
      assertThat(jdbc.queryForObject("select owner_id from public.vwork_jobs where vwork_job_id=?", UUID.class, job.id())).isEqualTo(world.admin);
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_notifications where job_id=?", Integer.class, world.idOf(job.id()))).isEqualTo(1);
      assertThat(world.emails.dispatchDue(10)).isEqualTo(1);
      assertThat(world.emails.dispatchDue(10)).isZero();
      assertThat(world.sent).singleElement().satisfies(mail -> {
        assertThat(mail).contains("Ready to Invoice").contains("Xero invoice: none yet").contains("https://dashboard.example.invalid");
        assertThat(mail).startsWith(world.admin + "@example.invalid|");
      });
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_events where job_id=? and event_type='OWNER_ASSIGNED'", Integer.class, world.idOf(job.id()))).isEqualTo(1);
    });
  }

  @Test void glvj04_anEmailForAJobThatIsInvoicedBeforeItIsSentIsSkipped() {
    rolledBack(world -> {
      var job = world.vworkJob(true);
      world.record(job, world.clock.instant());
      world.workflow.evaluate(world.entity, job.id());
      world.xero.add(World.ref(job), InvoiceStatus.AUTHORISED, true);
      world.workflow.evaluate(world.entity, job.id());
      assertThat(world.invoicing(job.id())).isEqualTo("INVOICED");
      assertThat(world.emails.dispatchDue(10)).isZero();
      assertThat(world.sent).isEmpty();
      assertThat(jdbc.queryForObject("select status from public.vwork_job_notifications where job_id=?", String.class, world.idOf(job.id()))).isEqualTo("SKIPPED");
    });
  }

  @Test void glvj04_historicJobsAreAssignedWithoutAnyEmail() {
    rolledBack(world -> {
      vworkHistoric(world);
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_notifications", Integer.class)).isZero();
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_jobs where historic and invoicing_status='READY_TO_INVOICE' and owner_id=?", Integer.class, world.admin)).isEqualTo(1);
    });
  }

  private static void vworkHistoric(World world) {
    var created = world.vwork.manualJob(Set.of("9001"), List.of());
    world.vwork.complete(created.id(), world.clock.instant().minusSeconds(40L * 86400));
    var job = world.vwork.job(world.credential, created.id());
    world.recorder.record(world.entity, job, world.clock.instant(), VworkJobSink.Source.BACKFILL);
    world.workflow.evaluate(world.entity, job.id());
  }

  @Test void glXb03_theInvoiceCopyCursorsAndDueEntitiesWorkAsTheServiceRole() {
    rolledBack(world -> {
      var now = world.clock.instant();
      var cursors = new XeroSyncCursors(jdbc);
      var copy = new StoredInvoiceRepository(jdbc);
      var job = world.vworkJob(true);
      world.record(job, now);
      world.workflow.evaluate(world.entity, job.id());
      assertThat(world.repository.invoiceRefreshDue(now)).contains(world.entity);

      cursors.attempted(world.entity, XeroSyncCursors.Kind.INVOICES, now);
      assertThat(world.repository.invoiceRefreshDue(now.plusSeconds(29 * 60))).doesNotContain(world.entity);
      assertThat(world.repository.invoiceRefreshDue(now.plusSeconds(31 * 60))).contains(world.entity);

      cursors.synced(world.entity, XeroSyncCursors.Kind.INVOICES, world.tenant, now, null);
      assertThat(cursors.find(world.entity, XeroSyncCursors.Kind.INVOICES))
          .contains(new XeroSyncCursors.Cursor(world.tenant, now, null));
      cursors.synced(world.entity, XeroSyncCursors.Kind.QUOTES, world.tenant, now, now);
      cursors.synced(world.entity, XeroSyncCursors.Kind.QUOTES, world.tenant, now.plusSeconds(60), null);
      assertThat(cursors.find(world.entity, XeroSyncCursors.Kind.QUOTES))
          .contains(new XeroSyncCursors.Cursor(world.tenant, now.plusSeconds(60), now));

      var invoice = world.xero.add(World.ref(job), InvoiceStatus.AUTHORISED, true);
      copy.upsert(world.entity, world.tenant, List.of(invoice));
      copy.upsert(world.entity, world.tenant, List.of(invoice));
      assertThat(copy.find(world.entity, world.tenant, invoice.id())).isPresent();
      assertThat(copy.search(world.entity, world.tenant, List.of(World.ref(job)))).hasSize(1);
      assertThat(copy.find(world.entity, UUID.randomUUID(), invoice.id())).isEmpty();
      assertThat(copy.search(UUID.randomUUID(), world.tenant, List.of(World.ref(job)))).isEmpty();
      assertThat(copy.linkedToRead(world.entity, world.tenant)).isEmpty();
      copy.remove(world.entity, world.tenant, invoice.id());
      assertThat(copy.find(world.entity, world.tenant, invoice.id())).isEmpty();
    });
  }

  @Test void glvj09_anOlderReadNeverOverwritesANewerOneInTheDatabase() {
    rolledBack(world -> {
      var job = world.vworkJob(false);
      world.record(job, world.clock.instant());
      world.vwork.complete(job.id(), world.clock.instant().minusSeconds(60));
      world.record(world.vwork.job(world.credential, job.id()), world.clock.instant().plusSeconds(30));
      assertThat(jdbc.queryForObject("select vwork_status from public.vwork_jobs where vwork_job_id=?", String.class, job.id())).isEqualTo("COMPLETED");
      var stale = world.record(job, world.clock.instant().plusSeconds(10));
      assertThat(stale.disposition()).isEqualTo(VworkJobRecorder.Disposition.STALE);
      assertThat(jdbc.queryForObject("select vwork_status from public.vwork_jobs where vwork_job_id=?", String.class, job.id())).isEqualTo("COMPLETED");
    });
  }

  @Test void glvj01_aJobAndAnInvoiceAreLinkedOnceAndTheSameInvoiceCannotServeTwoJobs() {
    rolledBack(world -> {
      var first = world.vworkJob(true); var second = world.vworkJob(true);
      world.record(first, world.clock.instant()); world.record(second, world.clock.instant());
      var invoice = world.xero.add(World.ref(first) + " " + World.ref(second), InvoiceStatus.DRAFT, false);
      world.workflow.evaluate(world.entity, first.id());
      assertThat(world.invoicing(first.id())).isEqualTo("INVOICE_CREATED");
      world.workflow.evaluate(world.entity, second.id());
      assertThat(world.invoicing(second.id())).isEqualTo("NEEDS_REVIEW");
      assertThat(jdbc.queryForObject("select review_reason from public.vwork_jobs where vwork_job_id=?", String.class, second.id())).isEqualTo("INVOICE_LINKED_ELSEWHERE");
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_jobs where xero_invoice_id=?", Integer.class, invoice.id())).isEqualTo(1);
      assertThat(new InvoiceJobLinks(jdbc).forInvoices(world.entity, List.of(invoice.id())).get(invoice.id()).vworkJobId()).isEqualTo(first.id());
    });
  }

  @Test void glvj07_aSentInvoiceInvoicesTheJobAndQueuesOneNoteThatIsPostedOnceAndPreservesNotes() {
    rolledBack(world -> {
      var job = world.vworkJob(true);
      world.record(job, world.clock.instant());
      var invoice = world.xero.add(World.ref(job), InvoiceStatus.AUTHORISED, true);
      world.workflow.evaluate(world.entity, job.id());
      assertThat(world.invoicing(job.id())).isEqualTo("INVOICED");
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_notes where status='POSTED' and kind='INVOICED' and xero_invoice_id=?", Integer.class, invoice.id())).isEqualTo(1);
      world.workflow.evaluate(world.entity, job.id());
      assertThat(world.vwork.job(world.credential, job.id()).notes()).containsExactly("invoice - INV-1");
      assertThat(jdbc.queryForObject("select owner_id from public.vwork_jobs where vwork_job_id=?", UUID.class, job.id())).isNull();
    });
  }

  @Test void glvj07_aVoidedInvoiceFlagsTheJobForReviewWithoutChangingTheVworkStatus() {
    rolledBack(world -> {
      var job = world.vworkJob(true);
      world.record(job, world.clock.instant());
      var invoice = world.xero.add(World.ref(job), InvoiceStatus.AUTHORISED, true);
      world.workflow.evaluate(world.entity, job.id());
      world.xero.invoices.put(invoice.id(), new XeroInvoiceClient.WorkflowInvoice(invoice.id(), invoice.number(), InvoiceStatus.VOIDED, invoice.total(),
          BigDecimal.ZERO, null, true, invoice.reference(), null, invoice.date()));
      world.workflow.evaluate(world.entity, job.id());
      assertThat(world.invoicing(job.id())).isEqualTo("NEEDS_REVIEW");
      assertThat(jdbc.queryForObject("select vwork_status from public.vwork_jobs where vwork_job_id=?", String.class, job.id())).isEqualTo("COMPLETED");
      assertThat(jdbc.queryForObject("select xero_invoice_id from public.vwork_jobs where vwork_job_id=?", UUID.class, job.id())).isEqualTo(invoice.id());
    });
  }

  @Test void glStatus09_awaitingInvoiceListsUnsentInvoicesFirstForThisEntityOnly() {
    rolledBack(world -> {
      var ready = world.vworkJob(true); var drafted = world.vworkJob(true); var invoiced = world.vworkJob(true);
      for (var job : List.of(ready, drafted, invoiced)) world.record(job, world.clock.instant());
      world.xero.add(World.ref(drafted), InvoiceStatus.DRAFT, false);
      world.xero.add(World.ref(invoiced), InvoiceStatus.AUTHORISED, true);
      for (var job : List.of(ready, drafted, invoiced)) world.workflow.evaluate(world.entity, job.id());
      assertThat(world.repository.awaitingInvoice(world.entity, 10)).containsExactly(drafted.id(), ready.id());
      assertThat(world.repository.awaitingInvoice(world.entity, 1)).containsExactly(drafted.id());
      assertThat(world.repository.awaitingInvoice(UUID.randomUUID(), 10)).isEmpty();
    });
  }

  @Test void glvj06_markInvoicedMarksEveryCompletedJobRunsEachIndependentlyAndIsIdempotent() {
    rolledBack(world -> {
      var sentJob = world.vworkJob(true); var draftJob = world.vworkJob(true); var bareJob = world.vworkJob(true);
      for (var job : List.of(sentJob, draftJob, bareJob)) world.record(job, world.clock.instant());
      var sent = world.xero.add(World.ref(sentJob), InvoiceStatus.AUTHORISED, false);
      world.xero.add(World.ref(draftJob), InvoiceStatus.DRAFT, false);
      world.xero.send(sent.id());
      var xeroConnections = mock(XeroConnectionService.class);
      var user = new CurrentUser(world.admin.toString(), Role.FINANCIAL_ADMIN);
      when(xeroConnections.authorisedAccess(user, world.entity)).thenReturn(world.access);
      var service = new MarkInvoicedService(world.workflow, world.notes, world.repository, xeroConnections, transaction, world.clock);
      var summary = service.markInvoiced(user, world.entity, List.of(sentJob.id(), draftJob.id(), bareJob.id(), "99999"));
      assertThat(summary.updated()).isEqualTo(3);
      assertThat(summary.needsReview()).isZero();
      assertThat(summary.failed()).isEqualTo(1);
      assertThat(summary.results()).extracting(VworkJobViews.MarkResult::reason).containsExactly(null, "MARKED_MANUALLY", "MARKED_MANUALLY", "JOB_NOT_FOUND");
      for (var job : List.of(sentJob, draftJob, bareJob)) assertThat(world.invoicing(job.id())).isEqualTo("INVOICED");
      assertThat(jdbc.queryForObject("select manually_invoiced from public.vwork_jobs where vwork_job_id=?", Boolean.class, sentJob.id())).isFalse();
      assertThat(jdbc.queryForObject("select manually_invoiced from public.vwork_jobs where vwork_job_id=?", Boolean.class, bareJob.id())).isTrue();
      assertThat(jdbc.queryForObject("select xero_invoice_id is null from public.vwork_jobs where vwork_job_id=?", Boolean.class, bareJob.id())).isTrue();
      // A draft keeps its link and is named in the note; a job with no invoice gets the generic note.
      assertThat(world.vwork.job(world.credential, draftJob.id()).notes()).singleElement().asString().contains("invoice - INV");
      assertThat(world.vwork.job(world.credential, bareJob.id()).notes()).singleElement().asString().contains(VworkJobNoteService.manualBody());
      // A later automatic check leaves a manual mark alone.
      world.workflow.evaluate(world.entity, draftJob.id());
      world.workflow.evaluate(world.entity, bareJob.id());
      assertThat(world.invoicing(draftJob.id())).isEqualTo("INVOICED");
      assertThat(world.invoicing(bareJob.id())).isEqualTo("INVOICED");
      var again = service.markInvoiced(user, world.entity, List.of(sentJob.id(), bareJob.id()));
      assertThat(again.alreadyInvoiced()).isEqualTo(2);
      assertThat(world.vwork.job(world.credential, sentJob.id()).notes()).hasSize(1);
      assertThat(world.vwork.job(world.credential, bareJob.id()).notes()).hasSize(1);
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_notes n join public.vwork_jobs j on j.id=n.job_id "
          + "where j.vwork_job_id=? and n.kind='MARKED_INVOICED' and n.xero_invoice_id is null", Integer.class, bareJob.id())).isEqualTo(1);
      // The nonexistent job has no job row to attach an event to; its JOB_NOT_FOUND result is asserted above.
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_events where event_type='MARK_INVOICED' and actor_id=?", Integer.class, world.admin)).isEqualTo(5);
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_events where result='MARKED_INVOICED_MANUALLY' and actor_id=?", Integer.class, world.admin)).isEqualTo(2);
    });
  }

  @Test void glvj03_listFiltersByTabSearchesLiterallyPagesStablyAndMasksAmountsForStandardUsers() {
    rolledBack(world -> {
      var queries = new VworkJobQueries(jdbc, ExternalLinks.withoutVwork(), world.clock, new JobSheetRepository(jdbc));
      var ready = world.vworkJob(true); var plain = world.vworkJob(false); var invoiced = world.vworkJob(true);
      for (var job : List.of(ready, plain, invoiced)) world.record(job, world.clock.instant());
      world.workflow.evaluate(world.entity, ready.id());
      world.xero.add(World.ref(invoiced), InvoiceStatus.AUTHORISED, true);
      world.workflow.evaluate(world.entity, invoiced.id());
      var director = new CurrentUser(world.director.toString(), Role.DIRECTOR);
      var all = queries.list(director, world.entity, new VworkJobQueries.Query(null, null, null, null, "", null, null, 1, 25));
      assertThat(all.itemCount()).isEqualTo(3);
      var restricted = queries.list(director, world.entity,
          new VworkJobQueries.Query(null, null, null, null, "", null, null, 1, 25), false, false);
      assertThat(restricted.items()).hasSize(3).allSatisfy(item -> {
        assertThat(item.quote()).isNull();
        assertThat(item.invoice()).isNull();
        assertThat(item.invoicingStatus()).isEqualTo("RESTRICTED");
      });
      var notInvoiced = queries.list(director, world.entity, new VworkJobQueries.Query(VworkJobQueries.Tab.COMPLETED_NOT_INVOICED, null, null, null, "", null, null, 1, 25));
      assertThat(notInvoiced.items()).extracting(VworkJobViews.Job::id).containsExactly(ready.id());
      var done = queries.list(director, world.entity, new VworkJobQueries.Query(VworkJobQueries.Tab.INVOICED, null, null, null, "", null, null, 1, 25));
      assertThat(done.items()).singleElement().satisfies(item -> {
        assertThat(item.invoice().total()).isEqualTo("10.0000");
        assertThat(item.vworkStatus()).isEqualTo("COMPLETED");
        assertThat(item.invoicingStatus()).isEqualTo("INVOICED");
      });
      var standard = new CurrentUser(world.director.toString(), Role.STANDARD_USER);
      assertThat(queries.list(standard, world.entity, new VworkJobQueries.Query(VworkJobQueries.Tab.INVOICED, null, null, null, "", null, null, 1, 25))
          .items().getFirst().invoice().total()).isNull();
      assertThat(queries.list(director, world.entity, new VworkJobQueries.Query(null, null, null, null, "%", null, null, 1, 25)).items()).isEmpty();
      assertThat(queries.list(director, world.entity, new VworkJobQueries.Query(null, null, "ASSIGNED", null, "", null, null, 1, 25)).items()).isEmpty();
      var firstPage = queries.list(director, world.entity, new VworkJobQueries.Query(null, null, null, null, "", VworkJobQueries.Sort.REFERENCE, VworkJobQueries.Direction.ASC, 1, 2));
      var secondPage = queries.list(director, world.entity, new VworkJobQueries.Query(null, null, null, null, "", VworkJobQueries.Sort.REFERENCE, VworkJobQueries.Direction.ASC, 2, 2));
      assertThat(firstPage.items()).hasSize(2);
      assertThat(secondPage.items()).hasSize(1);
      assertThat(firstPage.pageCount()).isEqualTo(2);
      assertThat(queries.detail(director, world.entity, ready.id()).events()).isNotEmpty();
      assertThatThrownBy(() -> queries.detail(director, UUID.randomUUID(), ready.id())).isInstanceOf(com.airconcepts.dashboard.web.ApiFailure.class);
    });
  }

  @Test void glvj08_myWorkListsTheAssigneesActionsAndADirectorAlsoSeesUnassignedAndReviewJobs() {
    rolledBack(world -> {
      var queries = new VworkJobQueries(jdbc, ExternalLinks.withoutVwork(), world.clock, new JobSheetRepository(jdbc));
      var mine = world.vworkJob(true); var review = world.vworkJob(true);
      world.record(mine, world.clock.instant()); world.record(review, world.clock.instant());
      world.workflow.evaluate(world.entity, mine.id());
      world.xero.add(World.ref(review), InvoiceStatus.DRAFT, false);
      world.xero.add(World.ref(review), InvoiceStatus.DRAFT, false);
      world.workflow.evaluate(world.entity, review.id());
      var adminUser = new CurrentUser(world.admin.toString(), Role.FINANCIAL_ADMIN);
      var mineAndReview = queries.myWork(adminUser, world.admin, world.entity);
      assertThat(mineAndReview).extracting(VworkJobViews.Job::id).contains(mine.id());
      assertThat(mineAndReview).filteredOn(job -> job.id().equals(mine.id())).singleElement()
          .satisfies(job -> assertThat(job.nextAction()).isEqualTo("READY_TO_INVOICE"));
      var other = world.otherAdmin;
      assertThat(queries.myWork(new CurrentUser(other.toString(), Role.FINANCIAL_ADMIN), other, world.entity)).extracting(VworkJobViews.Job::id).doesNotContain(mine.id());
      var directorUser = new CurrentUser(world.director.toString(), Role.DIRECTOR);
      assertThat(queries.myWork(directorUser, world.director, world.entity)).extracting(VworkJobViews.Job::id).contains(review.id()).doesNotContain(mine.id());
      assertThat(queries.myWork(new CurrentUser(world.director.toString(), Role.STANDARD_USER), world.director, world.entity)).isEmpty();
    });
  }

  @Test void glvj06_aNoteIsLeasedToOneCallerAtATimeAndPostedOnce() {
    rolledBack(world -> {
      var job = world.vworkJob(true);
      world.record(job, world.clock.instant());
      var notesRepository = new VworkJobNoteRepository(jdbc);
      var invoice = UUID.randomUUID();
      var id = notesRepository.enqueue(world.entity, world.idOf(job.id()), VworkJobNoteService.Kind.DRAFT_CREATED, invoice, VworkJobNoteService.body("INV-1"), world.admin);
      assertThat(notesRepository.enqueue(world.entity, world.idOf(job.id()), VworkJobNoteService.Kind.DRAFT_CREATED, invoice, "again", world.admin)).isEqualTo(id);
      assertThat(notesRepository.claim(id, false, 10, Instant.now().plusSeconds(120))).isPresent();
      assertThat(notesRepository.claim(id, false, 10, Instant.now().plusSeconds(120))).isEmpty();
      assertThat(notesRepository.resetForRetry(world.entity, id)).isTrue();
      assertThat(notesRepository.claim(id, true, 10, Instant.now().plusSeconds(120))).isPresent();
      notesRepository.markFailed(id, true, "VWORK_UNAVAILABLE", Instant.now().minusSeconds(5));
      assertThat(notesRepository.due(10, 10)).contains(id);
      assertThat(world.notes.deliver(id).outcome()).isEqualTo(VworkJobNoteService.Outcome.POSTED);
      assertThat(world.notes.deliver(id).outcome()).isEqualTo(VworkJobNoteService.Outcome.ALREADY_POSTED);
      assertThat(world.vwork.job(world.credential, job.id()).notes()).containsExactly("invoice - INV-1");
    });
  }

  @Test void glvj09_aWebhookIsStoredOnceClaimedOnceAndPurgedWhenOld() {
    rolledBack(world -> {
      var inbox = new VworkWebhookInbox(jdbc);
      var body = "{\"transaction_id\":\"t-1\",\"event_type\":\"job_completed\",\"resource\":\"Job\",\"resource_id\":55}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
      var event = VworkWebhookEvent.parse(body).orElseThrow();
      assertThat(inbox.store("t:t-1", event, body, true)).isTrue();
      assertThat(inbox.store("t:t-1", event, body, true)).isFalse();
      assertThat(inbox.store("h:xml", null, "<x/>".getBytes(java.nio.charset.StandardCharsets.UTF_8), false)).isTrue();
      var claimed = inbox.claim(10, Instant.now().plusSeconds(300));
      assertThat(claimed).singleElement().satisfies(due -> {
        assertThat(due.jobId()).isEqualTo("55");
        assertThat(due.attempts()).isEqualTo(1);
      });
      assertThat(inbox.claim(10, Instant.now().plusSeconds(300))).isEmpty();
      inbox.processed(List.of(claimed.getFirst().id()));
      jdbc.update("update public.vwork_webhook_events set processed_at=now()-interval '40 days'");
      assertThat(inbox.purge(Instant.now().minusSeconds(30L * 86400))).isEqualTo(2);
    });
  }

  @Test void glvj04_changingTheFinancialAdminAssignsUnownedOutstandingJobsWithAnAuditEvent() {
    rolledBack(world -> {
      jdbc.update("update public.green_line_entity_settings set default_owner_id=null where entity_id=?", world.entity);
      var job = world.vworkJob(true);
      world.record(job, world.clock.instant());
      world.workflow.evaluate(world.entity, job.id());
      assertThat(jdbc.queryForObject("select review_reason from public.vwork_jobs where vwork_job_id=?", String.class, job.id())).isEqualTo("NO_FINANCIAL_ADMIN");
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_notifications", Integer.class)).isZero();
      new GreenLineSettingsRepository(jdbc).fillUnowned(world.entity, world.director, world.admin, null);
      assertThat(jdbc.queryForObject("select owner_id from public.vwork_jobs where vwork_job_id=?", UUID.class, job.id())).isEqualTo(world.admin);
      assertThat(jdbc.queryForObject("select review_reason from public.vwork_jobs where vwork_job_id=?", String.class, job.id())).isNull();
      assertThat(jdbc.queryForObject("select count(*) from public.vwork_job_events where job_id=? and event_type='OWNER_ASSIGNED' and actor_id=?", Integer.class,
          world.idOf(job.id()), world.director)).isEqualTo(1);
    });
  }

  @Test void glvj04_theBackfillWindowIsRecordedOnceAndEndsAfterOneCompleteRead() {
    rolledBack(world -> {
      var first = world.repository.backfillFrom(world.entity, world.clock.instant(), 90);
      assertThat(first).contains(world.clock.instant().minusSeconds(90L * 86400));
      assertThat(world.repository.backfillFrom(world.entity, world.clock.instant().plusSeconds(3600), 90)).isEqualTo(first);
      world.repository.backfillComplete(world.entity, world.clock.instant());
      assertThat(world.repository.backfillFrom(world.entity, world.clock.instant(), 90)).isEmpty();
    });
  }

  @Test void glvj01_aQuoteLinkedItemShowsItsQuoteAndKeepsTheXeroQuoteStatusSeparate() {
    rolledBack(world -> {
      var job = world.vworkJob(false);
      jdbc.update("""
          insert into public.work_items(entity_id,xero_tenant_id,xero_quote_id,quote_number,job_id,xero_quote_status,customer_name,stage,vwork_job_id)
          values (?,?,gen_random_uuid(),'Q-9','J-9','INVOICED','Quote customer','JOB_CREATED',?)
          """, world.entity, world.tenant, job.id());
      world.record(job, world.clock.instant());
      var queries = new VworkJobQueries(jdbc, ExternalLinks.withoutVwork(), world.clock, new JobSheetRepository(jdbc));
      var row = queries.list(new CurrentUser(world.director.toString(), Role.DIRECTOR), world.entity,
          new VworkJobQueries.Query(null, null, null, null, "Q-9", null, null, 1, 25)).items().getFirst();
      assertThat(row.quote().quoteNumber()).isEqualTo("Q-9");
      assertThat(row.quote().xeroQuoteStatus()).isEqualTo("INVOICED");
      assertThat(row.quote().workflowStage()).isEqualTo("JOB_CREATED");
      assertThat(row.customerName()).isEqualTo("Quote customer");
      assertThat(row.invoicingStatus()).isEqualTo("NOT_COMPLETED");
    });
  }
}
