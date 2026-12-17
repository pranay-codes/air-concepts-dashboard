-- DEF-085/DEF-086: why a work item's vWork job needs attention. Additive: one nullable column, no data rewrite.
-- Table-level grants and RLS on work_items are unchanged.
set lock_timeout = '5s';

alter table public.work_items add column vwork_job_issue text
  constraint work_items_vwork_job_issue check (vwork_job_issue in (
    'SITE_ADDRESS_INVALID','DETAILS_INCOMPLETE','TEMPLATE_UNAVAILABLE','ASSET_FAILED','STEP_ADDRESSES_NOT_SET'));
