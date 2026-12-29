-- Every refresh revokes the login it was made with and issues the next one. replaced_by names that next login, so a
-- device whose answer got lost (network cut, app killed) can still present the old token for a short while and be
-- handed the next login instead of being signed out (see src/session-rotation.js). Logins revoked by an admin or a
-- password reset have no replaced_by and stay dead.
alter table account_sessions
  add column if not exists replaced_by uuid references account_sessions(id) on delete set null;

-- The length of that period, set in the admin panel (Einstellungen > Server-Werte). Empty = built-in default.
alter table server_settings add column if not exists refresh_reuse_grace_seconds integer;
