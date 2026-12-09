-- Sign-up with email confirmation. A sign-up does not create an account: it stores the address, the password hash and
-- the hash of a link token here. Only a click on the link in the mail turns this row into a real account (and removes
-- it). So there are no half-finished accounts, accounts that exist already are never touched, and an address nobody
-- confirms simply expires. One row per address: signing up again replaces the earlier attempt.
create table if not exists pending_signups (
  id uuid primary key default gen_random_uuid(),
  email text not null,
  email_normalized text not null unique,
  password_hash text not null,
  token_hash text not null unique,
  expires_at timestamptz not null,
  last_sent_at timestamptz not null default now(),
  created_at timestamptz not null default now()
);

create index if not exists pending_signups_expires_idx on pending_signups (expires_at);
