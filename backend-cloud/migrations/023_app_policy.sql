-- Minimum Android app version, set in the admin panel (Einstellungen). While a minimum is set, the sign-in and the
-- token refresh of an older StreamNet app are refused with the message stored here. Empty = nothing is blocked.
create table if not exists app_policy (
  id smallint primary key default 1 check (id = 1),
  min_android_version text,
  block_message text,
  updated_at timestamptz not null default now()
);
