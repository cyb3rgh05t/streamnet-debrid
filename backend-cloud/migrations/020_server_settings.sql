-- Settings that used to exist only as .env variables and can now be changed in the admin panel (Einstellungen):
-- the TMDB key, the Resend key and the sender of the mails. The keys are encrypted (src/secret-box.js). A value stored
-- here wins over the .env variable; without a value the .env variable is used as before.
create table if not exists server_settings (
  id smallint primary key default 1 check (id = 1),
  tmdb_api_key_enc text,
  resend_api_key_enc text,
  email_from text,
  updated_at timestamptz not null default now()
);
