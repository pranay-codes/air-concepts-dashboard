package com.airconcepts.dashboard.workitems;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.airconcepts.dashboard.DockerRequirement;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.*;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** CI-only disposable PostgreSQL coverage; never run against a hosted database. */
class OverviewServicePostgresTest {
  private static PostgreSQLContainer postgres;
  private static JdbcTemplate jdbc;
  private static TransactionTemplate transaction;
  private static OverviewService service;
  private static final Instant NOW = Instant.parse("2026-11-25T00:00:00Z");

  @BeforeAll static void start() throws Exception {
    DockerRequirement.check("true".equals(System.getenv("CI")), DockerClientFactory.instance().isDockerAvailable());
    postgres = new PostgreSQLContainer("postgres:17-alpine");
    postgres.start();
    var datasource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    jdbc = new JdbcTemplate(datasource);
    transaction = new TransactionTemplate(new DataSourceTransactionManager(datasource));
    var clock = Clock.fixed(NOW, ZoneOffset.UTC);
    service = new OverviewService(jdbc, new WorkItemReadService(jdbc, clock), clock);
    jdbc.execute("create role anon; create role authenticated; create role service_role bypassrls; create role supabase_auth_admin; "
        + "create schema auth; create table auth.users(id uuid primary key)");
    try (var migrations = Files.list(Path.of("..", "supabase", "migrations"))) {
      for (var file : migrations.filter(p -> p.toString().endsWith(".sql")).sorted().toList()) jdbc.execute(Files.readString(file));
    }
  }

  @AfterAll static void stop() { if (postgres != null) postgres.stop(); }

  /** Every case starts from an empty database state and is rolled back. */
  private static void rolledBack(Consumer<CurrentUser> test) {
    transaction.executeWithoutResult(tx -> {
      var director = staff("DIRECTOR", "Synthetic director");
      test.accept(new CurrentUser(director.toString(), Role.DIRECTOR));
      tx.setRollbackOnly();
    });
  }

  @Test void gl24_glDir01_totalsMatchStoredStagesAndOwners() {
    rolledBack(director -> {
      var organisation = organisation(true);
      var owner = staff("FINANCIAL_ADMIN", "Synthetic finance");
      item(organisation, "QUOTED", null, owner, null);
      item(organisation, "QUOTED", null, null, null);
      item(organisation, "TO_SCHEDULE", null, owner, null);
      // A created job is finished Service Jobs work, so it is not open quote work.
      item(organisation, "JOB_CREATED", null, owner, null);
      jdbc.execute("set local role service_role");
      var result = service.get(director, null, null, null);
      assertThat(result.stages()).filteredOn(s -> s.stage() == WorkItemStage.QUOTED).singleElement().satisfies(s -> {
        assertThat(s.count()).isEqualTo(2);
        assertThat(s.totals()).containsExactly(new OverviewService.OverviewMoney("NZD", "200.0000"));
      });
      assertThat(result.stages().stream().mapToInt(OverviewService.OverviewStageTotal::count).sum()).isEqualTo(3);
      assertThat(result.openItems()).hasSize(3);
      assertThat(result.openItems()).filteredOn(i -> i.summary().owner() == null).hasSize(1);
    });
  }

  @Test void glvj03_completedUninvoicedJobsComeFromTheVworkJobsTable() {
    rolledBack(director -> {
      var organisation = organisation(true);
      var finance = staff("FINANCIAL_ADMIN", "Synthetic finance");
      job(organisation, "10001", "READY_TO_INVOICE", finance, null, "Synthetic technician", "2026-11-10T00:00:00Z");
      job(organisation, "10002", "INVOICE_CREATED", finance, UUID.randomUUID(), "Synthetic technician", "2026-11-11T00:00:00Z");
      job(organisation, "10003", "INVOICED", null, UUID.randomUUID(), "Another technician", "2026-11-12T00:00:00Z");
      jdbc.execute("set local role service_role");
      var result = service.get(director, organisation.id(), LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-25"));
      assertThat(result.uninvoiced()).singleElement().satisfies(job -> {
        assertThat(job.vworkJobId()).isEqualTo("10001");
        assertThat(job.owner().displayName()).isEqualTo("Synthetic finance");
      });
      assertThat(result.unsent()).extracting(OverviewService.OverviewJob::vworkJobId).containsExactly("10002");
      assertThat(result.completedTotal()).isEqualTo(3);
      assertThat(result.completedByTechnician()).extracting(OverviewService.OverviewPersonCount::name)
          .containsExactly("Synthetic technician", "Another technician");
      var earlier = service.get(director, organisation.id(), LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-31"));
      assertThat(earlier.completedTotal()).isZero();
    });
  }

  @Test void glvj02_countsClosedQuotesInThePeriod() {
    rolledBack(director -> {
      var organisation = organisation(true);
      var finance = staff("FINANCIAL_ADMIN", "Synthetic finance");
      var lost = item(organisation, "CLOSED", "LOST", finance, null);
      event(organisation, lost, "XERO_SYNC", "QUOTED", "CLOSED", finance, "2026-11-13T00:00:00Z");
      jdbc.execute("set local role service_role");
      var result = service.get(director, organisation.id(), LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-25"));
      assertThat(result.closed()).containsExactly(new OverviewService.OverviewClosedTotal("LOST", 1));
    });
  }

  @Test void glDir06_excludesDisabledAndArchivedOrganisationsAndFiltersByEntity() {
    rolledBack(director -> {
      var visible = organisation(true);
      var other = organisation(true);
      var disabled = organisation(false);
      var archived = organisation(true);
      item(visible, "QUOTED", null, null, null);
      item(other, "QUOTED", null, null, null);
      item(disabled, "QUOTED", null, null, null);
      item(archived, "QUOTED", null, null, null);
      jdbc.update("update public.entities set archived_at=now() where id=?", archived.id());
      jdbc.execute("set local role service_role");
      assertThat(service.get(director, null, null, null).openItems()).extracting(i -> i.summary().entityId())
          .containsExactlyInAnyOrder(visible.id(), other.id());
      assertThat(service.get(director, visible.id(), null, null).openItems()).extracting(i -> i.summary().entityId())
          .containsExactly(visible.id());
    });
  }

  @Test void glDir06_changedTenantFailsClosed() {
    rolledBack(director -> {
      var organisation = organisation(true);
      item(organisation, "QUOTED", null, null, null);
      jdbc.update("update public.xero_entity_connections set tenant_id=? where entity_id=?", UUID.randomUUID(), organisation.id());
      jdbc.execute("set local role service_role");
      assertThatThrownBy(() -> service.get(director, null, null, null)).isInstanceOf(ApiFailure.class)
          .extracting(failure -> ((ApiFailure) failure).code()).isEqualTo("XERO_TENANT_CHANGED");
    });
  }

  private record Organisation(UUID id, UUID tenant) {}

  private static Organisation organisation(boolean enabled) {
    var id = UUID.randomUUID();
    var grant = UUID.randomUUID();
    var tenant = UUID.randomUUID();
    jdbc.update("insert into public.entities(id,code,display_name) values (?,?,?)", id, "test-" + id, "Synthetic entity");
    jdbc.update("insert into public.xero_grants(id,access_ciphertext,refresh_ciphertext,expires_at,status) values (?,?,?,now(),'ACTIVE')",
        grant, "synthetic-access-ciphertext-padded-to-schema-minimum", "synthetic-refresh-ciphertext-padded-to-schema-minimum");
    jdbc.update("insert into public.xero_entity_connections(entity_id,grant_id,tenant_id,connection_id,tenant_name,verified_at) values (?,?,?,?,?,now())",
        id, grant, tenant, UUID.randomUUID(), "Synthetic");
    jdbc.update("insert into public.green_line_entity_settings(entity_id,enabled) values (?,?)", id, enabled);
    return new Organisation(id, tenant);
  }

  private static UUID staff(String role, String name) {
    var id = UUID.randomUUID();
    jdbc.update("insert into auth.users(id) values (?)", id);
    jdbc.update("insert into public.staff_users(id,email,display_name,role) values (?,?,?,?)", id, id + "@example.invalid", name, role);
    return id;
  }

  private static UUID item(Organisation organisation, String stage, String closeReason, UUID owner, UUID invoice) {
    var id = UUID.randomUUID();
    jdbc.update("""
        insert into public.work_items(id,entity_id,xero_tenant_id,xero_quote_id,quote_number,xero_quote_status,quote_total,
          quote_currency,quote_date,stage,close_reason,closing_note,owner_id,xero_invoice_id,invoice_total)
        values (?,?,?,?,'Q-1','ACCEPTED',100,'NZD','2026-11-01',?,?,?,?,?,?)
        """, id, organisation.id(), organisation.tenant(), UUID.randomUUID(), stage, closeReason, closeReason == null ? null : "Synthetic note",
        owner, invoice, invoice == null ? null : new java.math.BigDecimal("115"));
    return id;
  }

  private static void job(Organisation organisation, String id, String invoicing, UUID owner, UUID invoice, String worker, String completed) {
    jdbc.update("""
        insert into public.vwork_jobs(entity_id,vwork_job_id,reference,customer_name,vwork_status,worker_name,completed_at,xero_invoice_id,
          invoicing_status,owner_id,fetched_at)
        values (?,?,?,?,'COMPLETED',?,?,?,?,?,now())
        """, organisation.id(), id, "REF-" + id, "Synthetic customer", worker, Timestamp.from(Instant.parse(completed)), invoice, invoicing, owner);
  }

  private static void event(Organisation organisation, UUID item, String source, String from, String to, UUID owner, String at) {
    jdbc.update("""
        insert into public.work_item_events(entity_id,work_item_id,source,event_type,from_stage,to_stage,from_owner_id,at,before,after)
        values (?,?,?,'STAGE_CHANGED',?,?,?,?,
          jsonb_build_object('jobStatus',case when ?='VWORK_SYNC' then 'STARTED' end),
          jsonb_build_object('jobStatus',case when ?='VWORK_SYNC' then 'COMPLETED' end))
        """, organisation.id(), item, source, from, to, owner, Timestamp.from(Instant.parse(at)), source, source);
  }
}
