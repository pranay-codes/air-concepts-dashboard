-- DB-002 integration check: verifies the migrated schema, grants and RLS.
-- Read-only by design: one SELECT that writes nothing, so it runs under `db query --read-only` on any target.
-- Each column returns PASS, or raises an error naming the failed check, so the CLI exits non-zero.
-- Run on the throwaway database:  supabase db query --read-only -f supabase/tests/schema_integration.sql
-- Run on Test:                    supabase db query --remote --read-only -f supabase/tests/schema_integration.sql

select
  coalesce((case when to_regclass('public.entities') is null
    then 'FAIL: public.entities does not exist' end)::int::text,
    'PASS: public.entities exists') as table_exists,
  coalesce((case when not coalesce((select relrowsecurity from pg_class where oid = to_regclass('public.entities')), false)
    then 'FAIL: RLS is not enabled on public.entities' end)::int::text,
    'PASS: RLS enabled on public.entities') as rls_enabled,
  coalesce((case when not exists (
      select 1 from pg_policies
      where schemaname = 'public'
        and tablename = 'entities'
        and policyname = 'entities_select_authenticated'
        and cmd = 'SELECT'
        and roles @> array['authenticated']::name[])
    then 'FAIL: select policy for authenticated is missing' end)::int::text,
    'PASS: select policy for authenticated present') as select_policy,
  coalesce((case when has_table_privilege('anon', 'public.entities', 'SELECT')
    then 'FAIL: anon can select from public.entities' end)::int::text,
    'PASS: anon cannot select from public.entities') as anon_select,
  coalesce((case when has_table_privilege('authenticated', 'public.entities', 'SELECT')
    then 'FAIL: authenticated can bypass API active-user checks on entities' end)::int::text,
    'PASS: entity reads require backend active-user authorisation') as authenticated_select,
  coalesce((case when to_regclass('public.staff_users') is null
      or not coalesce((select relrowsecurity from pg_class where oid = to_regclass('public.staff_users')), false)
      or has_table_privilege('authenticated', 'public.staff_users', 'SELECT')
      or has_table_privilege('anon', 'public.staff_users', 'SELECT')
    then 'FAIL: staff table missing, RLS disabled or staff readable from browser' end)::int::text,
    'PASS: staff roles are server-owned with RLS') as staff_security,
  coalesce((case when to_regclass('public.staff_provisions') is null
      or not coalesce((select relrowsecurity from pg_class where oid = to_regclass('public.staff_provisions')), false)
      or has_table_privilege('authenticated', 'public.staff_provisions', 'SELECT')
      or has_table_privilege('anon', 'public.staff_provisions', 'SELECT')
    then 'FAIL: pending staff provisions are missing or browser-readable' end)::int::text,
    'PASS: pending staff provisions are server-owned with RLS') as staff_provision_security,
  coalesce((case when to_regprocedure('public.uc5_access_token_hook(jsonb)') is null
      or has_function_privilege('authenticated', 'public.uc5_access_token_hook(jsonb)', 'EXECUTE')
      or has_function_privilege('anon', 'public.uc5_access_token_hook(jsonb)', 'EXECUTE')
      or not has_function_privilege('supabase_auth_admin', 'public.uc5_access_token_hook(jsonb)', 'EXECUTE')
    then 'FAIL: Auth token hook is missing or has unsafe execution grants' end)::int::text,
    'PASS: token hook execution is restricted to Auth administration') as auth_hook_security,
  coalesce((case when exists (
      select 1 from unnest(array['public.xero_grants','public.xero_oauth_attempts','public.xero_entity_connections']) as tables(name)
      where to_regclass(name) is null
        or not coalesce((select relrowsecurity from pg_class where oid=to_regclass(name)),false)
        or has_table_privilege('authenticated',name,'SELECT')
        or has_table_privilege('anon',name,'SELECT'))
    then 'FAIL: Xero tables missing, RLS disabled or browser-readable' end)::int::text,
    'PASS: Xero grants, attempts and mappings are server-owned with RLS') as xero_security,
  coalesce((case when (select count(*) from information_schema.columns where table_schema='public'
      and table_name='xero_entity_connections' and column_name in
        ('read_error_code','read_upstream_status','read_retry_at','read_updated_at')) <> 4
    then 'FAIL: tenant accounting read-health columns are missing' end)::int::text,
    'PASS: tenant accounting read-health columns present') as xero_read_health,
  coalesce((case when to_regclass('public.invoice_assignments') is null
      or not coalesce((select relrowsecurity from pg_class where oid=to_regclass('public.invoice_assignments')),false)
      or has_table_privilege('authenticated','public.invoice_assignments','SELECT,INSERT,UPDATE,DELETE')
      or has_table_privilege('anon','public.invoice_assignments','SELECT,INSERT,UPDATE,DELETE')
    then 'FAIL: sales assignments missing or browser-accessible' end)::int::text,
    'PASS: sales assignments are server-owned with RLS') as assignment_security,
  coalesce((case when exists (
      select 1 from unnest(array['public.green_line_entity_settings','public.work_items','public.work_item_events','public.green_line_sync_runs']) as tables(name)
      where to_regclass(name) is null
        or not coalesce((select relrowsecurity from pg_class where oid=to_regclass(name)),false)
        or has_table_privilege('authenticated',to_regclass(name),'SELECT,INSERT,UPDATE,DELETE')
        or has_table_privilege('anon',to_regclass(name),'SELECT,INSERT,UPDATE,DELETE'))
    then 'FAIL: green-line tables missing, RLS disabled or browser-accessible' end)::int::text,
    'PASS: green-line tables are server-owned with RLS') as green_line_security,
  coalesce((case when has_table_privilege('service_role',to_regclass('public.work_item_events'),'UPDATE,DELETE,TRUNCATE')
      or has_table_privilege('service_role',to_regclass('public.vwork_connection_events'),'UPDATE,DELETE,TRUNCATE')
    then 'FAIL: service role can modify green-line audit events' end)::int::text,
    'PASS: green-line audit events are append-only') as green_line_audit_security,
  coalesce((case when not exists (
      select 1 from information_schema.columns where table_schema='public' and table_name='work_items'
        and column_name='xero_quote_reference' and data_type='text' and is_nullable='YES')
    then 'FAIL: full Xero quote reference column is missing' end)::int::text,
    'PASS: full Xero quote reference column present') as green_line_quote_reference,
  coalesce((case when not exists (
      select 1 from information_schema.columns where table_schema='public' and table_name='work_items'
        and column_name='xero_tenant_id' and data_type='uuid' and is_nullable='YES')
    then 'FAIL: work-item tenant provenance column is missing' end)::int::text,
    'PASS: work-item tenant provenance column present') as green_line_tenant_origin,
  coalesce((case when not exists (
      select 1 from information_schema.columns where table_schema='public' and table_name='xero_grants'
        and column_name='granted_scopes' and data_type='ARRAY' and is_nullable='YES')
    then 'FAIL: Xero granted-scope tracking column is missing' end)::int::text,
    'PASS: Xero granted-scope tracking column present') as xero_granted_scopes,
  coalesce((case when to_regclass('public.external_operations') is null
      or not coalesce((select relrowsecurity from pg_class where oid=to_regclass('public.external_operations')),false)
      or has_table_privilege('authenticated',to_regclass('public.external_operations'),'SELECT,INSERT,UPDATE,DELETE')
      or has_table_privilege('anon',to_regclass('public.external_operations'),'SELECT,INSERT,UPDATE,DELETE')
      or has_table_privilege('service_role',to_regclass('public.external_operations'),'DELETE')
    then 'FAIL: external operations missing or grants are unsafe' end)::int::text,
    'PASS: external operations are server-owned with RLS') as green_line_operation_security,
  coalesce((case when has_table_privilege('anon', 'public.entities', 'INSERT')
      or has_table_privilege('anon', 'public.entities', 'UPDATE')
      or has_table_privilege('anon', 'public.entities', 'DELETE')
      or has_table_privilege('authenticated', 'public.entities', 'INSERT')
      or has_table_privilege('authenticated', 'public.entities', 'UPDATE')
      or has_table_privilege('authenticated', 'public.entities', 'DELETE')
    then 'FAIL: anon or authenticated can write to public.entities' end)::int::text,
    'PASS: anon and authenticated have no write privileges') as no_writes,
  coalesce((case when exists (
      select 1 from unnest(array['vwork_jobs','vwork_job_events','vwork_job_notes','vwork_job_operations',
        'vwork_job_notifications','vwork_webhook_events','vwork_job_sync_state']) as t(name)
      where to_regclass('public.' || t.name) is null
        or not coalesce((select relrowsecurity from pg_class where oid=to_regclass('public.' || t.name)),false)
        or has_table_privilege('authenticated',to_regclass('public.' || t.name),'SELECT,INSERT,UPDATE,DELETE')
        or has_table_privilege('anon',to_regclass('public.' || t.name),'SELECT,INSERT,UPDATE,DELETE'))
    then 'FAIL: a vWork jobs table is missing, lacks RLS or is open to a browser role' end)::int::text,
    'PASS: vWork jobs tables are server-owned with RLS') as vwork_jobs_security,
  coalesce((case when exists (
      select 1 from unnest(array['service_requests','service_request_counters','service_request_events','service_request_operations','service_request_quote_operations']) as t(name)
      where to_regclass('public.' || t.name) is null
        or not coalesce((select relrowsecurity from pg_class where oid=to_regclass('public.' || t.name)),false)
        or has_table_privilege('authenticated',to_regclass('public.' || t.name),'SELECT,INSERT,UPDATE,DELETE')
        or has_table_privilege('anon',to_regclass('public.' || t.name),'SELECT,INSERT,UPDATE,DELETE'))
    then 'FAIL: a service request table is missing, lacks RLS or is open to a browser role' end)::int::text,
    'PASS: service request tables are server-owned with RLS') as service_request_security,
  coalesce((case when (select count(*) from information_schema.columns
      where table_schema='public' and ((table_name='work_items'
        and column_name in ('dashboard_archived_at','dashboard_removed_at') and data_type='timestamp with time zone')
        or (table_name='green_line_entity_settings' and column_name='quote_retention_days' and data_type='integer'))) <> 3
    then 'FAIL: quote retention columns required by My Work are missing' end)::int::text,
    'PASS: quote retention columns required by My Work exist') as quote_retention_columns,
  coalesce((case when has_table_privilege('service_role',to_regclass('public.service_request_events'),'UPDATE,DELETE,TRUNCATE')
    then 'FAIL: service role can modify service request audit events' end)::int::text,
    'PASS: service request audit events are append-only') as service_request_audit_security,
  coalesce((case when not exists (select 1 from pg_constraint
      where conrelid = to_regclass('public.module_permissions') and conname = 'module_permissions_level_check'
        and pg_get_constraintdef(oid) like '%NO_ACCESS%')
    then 'FAIL: module permissions cannot store an explicit NO_ACCESS' end)::int::text,
    'PASS: module permissions can store an explicit NO_ACCESS') as module_permission_defaults,
  coalesce((case when not exists (select 1 from information_schema.columns
      where table_schema='public' and table_name='entities' and column_name='calendar_colour' and data_type='text')
    then 'FAIL: entities.calendar_colour is missing' end)::int::text,
    'PASS: entities can store a calendar colour') as entity_calendar_colour;
