-- GL-VJ-12: whether an organisation creates draft invoices automatically when a quote-linked vWork job becomes
-- Ready to Invoice. Set by a Director in the dashboard; on by default (human, 8 December 2026). Forward-only, additive.
set lock_timeout = '5s';

alter table public.green_line_entity_settings
  add column auto_draft_invoice_enabled boolean not null default true;
