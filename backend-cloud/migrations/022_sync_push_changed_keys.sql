-- Which top-level sections of the snapshot an accepted push changed (comma separated, at most 8), so a device that keeps
-- overwriting another one shows what they fight about. Only names of sections, never values.
alter table sync_push_log add column if not exists changed_keys text;