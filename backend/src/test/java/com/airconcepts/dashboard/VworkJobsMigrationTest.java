package com.airconcepts.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * GL-VJ-01..09 on a disposable PostgreSQL (CI only). Legacy work items are created before the vWork Jobs migration runs, so
 * the data migration is tested, then the constraints that keep one invoice per job and one note, email and operation each.
 */
class VworkJobsMigrationTest {
  private static final String MIGRATION = "20261202010000_gl_vwork_jobs.sql";
  private static final UUID ENTITY = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
  private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
  private static final UUID TENANT = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
  private static final UUID FINANCE = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
  private static final UUID INVOICE_A = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
  private static final UUID INVOICE_B = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
  private static PostgreSQLContainer postgres;

  @BeforeAll static void start() throws Exception {
    DockerRequirement.check("true".equals(System.getenv("CI")), DockerClientFactory.instance().isDockerAvailable());
    postgres = new PostgreSQLContainer("postgres:17-alpine");
    postgres.start();
    try (var connection = connect(); var statement = connection.createStatement()) {
      statement.execute("create role anon; create role authenticated; create role service_role; create role supabase_auth_admin;"
          + "create schema auth; create table auth.users (id uuid primary key)");
      List<Path> files;
      try (var migrations = Files.list(Path.of("..", "supabase", "migrations"))) {
        files = migrations.filter(p -> p.toString().endsWith(".sql")).sorted().toList();
      }
      for (var file : files) if (file.getFileName().toString().compareTo(MIGRATION) < 0) statement.execute(Files.readString(file));
      legacy(statement);
      statement.execute(Files.readString(Path.of("..", "supabase", "migrations", MIGRATION)));
      for (var file : files) if (file.getFileName().toString().compareTo(MIGRATION) > 0) statement.execute(Files.readString(file));
    }
  }

  @AfterAll static void stop() { if (postgres != null) postgres.stop(); }
  private static Connection connect() throws SQLException {
    return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
  }

  /** Work items as they existed before this change, including every stage that is being retired. */
  private static void legacy(java.sql.Statement statement) throws SQLException {
    statement.execute("insert into public.entities(id,code,display_name) values ('" + ENTITY + "','vj-a','A'),('" + OTHER + "','vj-b','B')");
    statement.execute("insert into auth.users(id) values ('" + FINANCE + "')");
    statement.execute("insert into public.staff_users(id,email,display_name,role) values ('" + FINANCE + "','f@example.invalid','Finance','FINANCIAL_ADMIN')");
    item(statement, "Q-1", "JOB_COMPLETED", "10001", null, "COMPLETED", null);
    item(statement, "Q-2", "INVOICE_CREATED", "10002", INVOICE_A, "COMPLETED", null);
    item(statement, "Q-3", "INVOICED", "10003", INVOICE_B, "COMPLETED", null);
    item(statement, "Q-4", "INVOICED", "10004", null, "COMPLETED", null);
    item(statement, "Q-5", "SCHEDULED", "10005", null, "ASSIGNED", null);
    item(statement, "Q-6", "TO_SCHEDULE", null, null, null, null);
    item(statement, "Q-7", "TO_SCHEDULE", "10007", null, "UNASSIGNED", null);
    item(statement, "Q-8", "CLOSED", "10008", null, "COMPLETED", "NO_INVOICE_NEEDED");
    item(statement, "Q-9", "QUOTED", null, null, null, null);
  }

  private static void item(java.sql.Statement statement, String quote, String stage, String job, UUID invoice, String vwork, String close)
      throws SQLException {
    statement.execute("insert into public.work_items(entity_id,xero_tenant_id,xero_quote_id,quote_number,job_id,xero_quote_status,stage,owner_id,"
        + "vwork_job_id,vwork_status,xero_invoice_id,invoice_number,invoice_status,close_reason,closing_note,completed_at) values ('" + ENTITY + "','" + TENANT
        + "',gen_random_uuid(),'" + quote + "','J-" + quote + "','ACCEPTED','" + stage + "','" + FINANCE + "',"
        + (job == null ? "null" : "'" + job + "'") + "," + (vwork == null ? "null" : "'" + vwork + "'") + ","
        + (invoice == null ? "null" : "'" + invoice + "'") + "," + (invoice == null ? "null" : "'INV-" + quote + "'") + ","
        + (invoice == null ? "null" : "'AUTHORISED'") + "," + (close == null ? "null" : "'" + close + "'") + ","
        + (close == null ? "null" : "'No charge'") + "," + (vwork == null ? "null" : "now()") + ")");
  }

  /** The statement must fail. The savepoint keeps the open transaction usable afterwards, as Postgres aborts it otherwise. */
  private static void rejected(Connection connection, java.sql.Statement statement, String sql) throws SQLException {
    var savepoint = connection.setSavepoint();
    try { statement.execute(sql); }
    catch (SQLException expected) { connection.rollback(savepoint); return; }
    throw new AssertionError("Expected the database to reject: " + sql);
  }

  private static String text(String sql) throws SQLException {
    try (var connection = connect(); var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
      return result.next() ? result.getString(1) : null;
    }
  }

  @Test void glvj02_everyRetiredStageIsRemappedAndOnlyJobCreatedRemains() throws Exception {
    assertThat(text("select string_agg(stage||':'||quote_number,',' order by quote_number) from public.work_items"))
        .isEqualTo("JOB_CREATED:Q-1,JOB_CREATED:Q-2,JOB_CREATED:Q-3,JOB_CREATED:Q-4,JOB_CREATED:Q-5,TO_SCHEDULE:Q-6,JOB_CREATED:Q-7,CLOSED:Q-8,QUOTED:Q-9");
  }

  @Test void glvj01_vworkLinkedItemsBecomeVworkJobsAndQuotelessItemsDoNot() throws Exception {
    assertThat(text("select count(*) from public.vwork_jobs")).isEqualTo("7");
    assertThat(text("select count(*) from public.vwork_jobs where vwork_job_id in ('10006','')")).isEqualTo("0");
  }

  @Test void glvj03_invoicingStatusFollowsTheLegacyStageAndNothingIsInvoicedWithoutAnInvoice() throws Exception {
    assertThat(text("select string_agg(vwork_job_id||':'||invoicing_status,',' order by vwork_job_id) from public.vwork_jobs"))
        .isEqualTo("10001:READY_TO_INVOICE,10002:INVOICE_CREATED,10003:INVOICED,10004:NEEDS_REVIEW,10005:NOT_COMPLETED,10007:NOT_COMPLETED,10008:NO_INVOICE_NEEDED");
    assertThat(text("select review_reason from public.vwork_jobs where vwork_job_id='10004'")).isEqualTo("INVOICE_NOT_LINKED");
    assertThat(text("select xero_invoice_id::text from public.vwork_jobs where vwork_job_id='10002'")).isEqualTo(INVOICE_A.toString());
    assertThat(text("select invoice_origin from public.vwork_jobs where vwork_job_id='10002'")).isEqualTo("MIGRATED");
  }

  @Test void glvj04_migratedCompletedJobsAreHistoricSoTheyAssignButNeverEmail() throws Exception {
    assertThat(text("select count(*) from public.vwork_jobs where historic is not true")).isEqualTo("0");
    assertThat(text("select owner_id::text from public.vwork_jobs where vwork_job_id='10001'")).isEqualTo(FINANCE.toString());
    assertThat(text("select count(*) from public.vwork_job_notifications")).isEqualTo("0");
  }

  @Test void glvj01_aXeroInvoiceBelongsToOneJobPerEntityAndAVworkJobIsRecordedOnce() throws Exception {
    try (var connection = connect(); var statement = connection.createStatement()) {
      connection.setAutoCommit(false); // Nothing here is committed, so the cases stay independent.
      rejected(connection, statement, "insert into public.vwork_jobs(entity_id,vwork_job_id,vwork_status,fetched_at,xero_invoice_id,invoicing_status)"
          + " values ('" + ENTITY + "','20001','COMPLETED',now(),'" + INVOICE_A + "','INVOICE_CREATED')");
      statement.execute("insert into public.vwork_jobs(entity_id,vwork_job_id,vwork_status,fetched_at,xero_invoice_id,invoicing_status)"
          + " values ('" + OTHER + "','20002','COMPLETED',now(),'" + INVOICE_A + "','INVOICE_CREATED')");
      rejected(connection, statement, "insert into public.vwork_jobs(entity_id,vwork_job_id,vwork_status,fetched_at)"
          + " values ('" + OTHER + "','10001','COMPLETED',now())");
    }
  }

  @Test void glvj06_aJobIsOnlyInvoicedOrCreatedWithAnInvoiceAndNoInvoiceNeedsAReason() throws Exception {
    try (var connection = connect(); var statement = connection.createStatement()) {
      connection.setAutoCommit(false); // Nothing here is committed, so the cases stay independent.
      rejected(connection, statement, "insert into public.vwork_jobs(entity_id,vwork_job_id,vwork_status,fetched_at,invoicing_status)"
          + " values ('" + ENTITY + "','30001','COMPLETED',now(),'INVOICED')");
      rejected(connection, statement, "insert into public.vwork_jobs(entity_id,vwork_job_id,vwork_status,fetched_at,invoicing_status)"
          + " values ('" + ENTITY + "','30002','COMPLETED',now(),'NO_INVOICE_NEEDED')");
      rejected(connection, statement, "insert into public.vwork_jobs(entity_id,vwork_job_id,vwork_status,fetched_at)"
          + " values ('" + ENTITY + "','30003','NOT_A_STATUS',now())");
    }
  }

  @Test void glvj05_oneNoteOneEmailAndOneActiveOperationPerJob() throws Exception {
    try (var connection = connect(); var statement = connection.createStatement()) {
      connection.setAutoCommit(false);
      var job = text("select id::text from public.vwork_jobs where vwork_job_id='10002'");
      var invoice = INVOICE_A;
      statement.execute("insert into public.vwork_job_notes(entity_id,job_id,kind,xero_invoice_id,body) values ('" + ENTITY + "','" + job
          + "','DRAFT_CREATED','" + invoice + "','Draft Xero invoice created: INV-1 on 02 December 2026.')");
      rejected(connection, statement, "insert into public.vwork_job_notes(entity_id,job_id,kind,xero_invoice_id,body) values ('" + ENTITY
          + "','" + job + "','DRAFT_CREATED','" + invoice + "','again')");
      statement.execute("insert into public.vwork_job_notifications(entity_id,job_id,kind,recipient_id) values ('" + ENTITY + "','" + job + "','READY_TO_INVOICE','" + FINANCE + "')");
      rejected(connection, statement, "insert into public.vwork_job_notifications(entity_id,job_id,kind,recipient_id) values ('" + ENTITY
          + "','" + job + "','READY_TO_INVOICE','" + FINANCE + "')");
      var hash = "a".repeat(64);
      statement.execute("insert into public.vwork_job_operations(id,entity_id,job_id,kind,status,attempt,lookup_reference,request_fingerprint)"
          + " values (gen_random_uuid(),'" + ENTITY + "','" + job + "','XERO_CREATE_INVOICE','PENDING',1,'J-1','" + hash + "')");
      rejected(connection, statement, "insert into public.vwork_job_operations(id,entity_id,job_id,kind,status,attempt,lookup_reference,request_fingerprint)"
          + " values (gen_random_uuid(),'" + ENTITY + "','" + job + "','XERO_CREATE_INVOICE','UNKNOWN',2,'J-1','" + hash + "')");
    }
  }

  @Test void glvj09_webhookEventsAreDeduplicatedAndTheTablesAreClosedToBrowserRoles() throws Exception {
    try (var connection = connect(); var statement = connection.createStatement()) {
      connection.setAutoCommit(false);
      statement.execute("insert into public.vwork_webhook_events(dedupe_key,payload) values ('t:1','{}')");
      rejected(connection, statement, "insert into public.vwork_webhook_events(dedupe_key,payload) values ('t:1','{}')");
      for (var table : new String[]{"vwork_jobs", "vwork_job_events", "vwork_job_notes", "vwork_job_operations", "vwork_job_notifications", "vwork_webhook_events", "vwork_job_sync_state"}) {
        assertThat(text("select has_table_privilege('authenticated','public." + table + "','SELECT')||'/'||has_table_privilege('anon','public." + table
            + "','SELECT')||'/'||(select relrowsecurity from pg_class where oid='public." + table + "'::regclass)")).isEqualTo("false/false/true");
      }
      assertThat(text("select has_table_privilege('service_role','public.vwork_job_events','UPDATE')||'/'||has_table_privilege('service_role','public.vwork_job_events','DELETE')"))
          .isEqualTo("false/false");
    }
  }
}
