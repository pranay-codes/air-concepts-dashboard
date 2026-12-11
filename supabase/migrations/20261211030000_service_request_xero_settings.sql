-- SR-FR-28: the Xero organisation short code used to deep link to a contact. Entered by a Director, never a secret.
-- Forward-only and additive. The pattern keeps the value from changing the host or path of the link.
set lock_timeout = '5s';

alter table public.xero_entity_connections add column xero_short_code text
  check (xero_short_code is null or xero_short_code ~ '^!?[A-Za-z0-9_-]{1,32}$');
