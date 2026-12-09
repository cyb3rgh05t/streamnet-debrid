-- Which password resets were asked for, and what became of them (admin panel, E-Mails > Passwort-Resets). The reset
-- links themselves live in password_reset_tokens and are cleaned up by the maintenance; this log is kept until an admin
-- clears it in the panel. It holds no link and no token, only the address, the time and the outcome:
--   sent            the link was mailed
--   mail_failed     the link could not be mailed (the link was discarded)
--   unknown_account nobody has an account with that address (often a typo)
-- Rows of an account go away with the account (account deletion), rows of unknown addresses stay.
create table if not exists password_reset_log (
  id uuid primary key default gen_random_uuid(),
  account_id uuid references accounts(id) on delete cascade,
  email_normalized text not null,
  outcome text not null,
  token_id uuid,
  requested_at timestamptz not null default now(),
  expires_at timestamptz,
  completed_at timestamptz
);

create index if not exists password_reset_log_requested_idx on password_reset_log (requested_at desc);
create index if not exists password_reset_log_token_idx on password_reset_log (token_id) where token_id is not null;

-- What the token table still knows (about a day of history) becomes the start of the log.
insert into password_reset_log (account_id, email_normalized, outcome, token_id, requested_at, expires_at, completed_at)
select a.id, a.email_normalized, 'sent', t.id, t.created_at, t.expires_at, t.used_at
  from password_reset_tokens t
  join accounts a on a.id = t.account_id
 where not exists (select 1 from password_reset_log);
