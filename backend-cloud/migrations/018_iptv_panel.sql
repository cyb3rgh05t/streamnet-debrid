-- Connections of the IPTV panel, sampled by the backend (see src/iptv-panel.js). Only counts are kept: no lines, no IP
-- addresses, no user names. The settings hold the panel address and the two secrets (access code and API key), both
-- encrypted with a key derived from JWT_SECRET.
create table if not exists iptv_panel_settings (
  id smallint primary key default 1 check (id = 1),
  url text not null default '',
  enabled boolean not null default false,
  access_code_enc text,
  api_key_enc text,
  updated_at timestamptz not null default now()
);

create table if not exists iptv_panel_samples (
  sampled_at timestamptz primary key default now(),
  live integer not null,
  movies integer not null,
  series integer not null,
  app_live integer not null,
  app_movies integer not null,
  app_series integer not null,
  app_lines integer not null,
  other integer not null
);
