-- More settings that used to exist only as .env variables, now changeable in the admin panel (Einstellungen): the
-- origins allowed to call the API from a browser (CORS), the lifetime of access tokens, login sessions and password
-- links, and the log level. A value stored here wins over the .env variable; without a value the .env variable (or the
-- built-in default) is used as before.
alter table server_settings add column if not exists cors_allowed_origins text;
alter table server_settings add column if not exists access_token_ttl_seconds integer;
alter table server_settings add column if not exists refresh_token_ttl_days integer;
alter table server_settings add column if not exists password_reset_ttl_minutes integer;
alter table server_settings add column if not exists log_level text;
