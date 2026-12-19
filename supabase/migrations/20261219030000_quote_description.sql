-- QUI-07: the description of a quote's lines, mirrored from Xero for the request screen.
-- Forward-only and additive. Null means the quote has not been read since this column was added;
-- the daily full quote read fills it. No DROP, TRUNCATE or DELETE.
set lock_timeout = '5s';

alter table public.work_items add column quote_description text;
