-- All-time records of the IPTV panel connections (src/iptv-panel.js). The samples are only kept for 30 days, the
-- records stay, also when the access to the panel is removed or its key is replaced.
create table if not exists iptv_panel_peaks (
  id smallint primary key default 1 check (id = 1),
  peak_total integer not null default 0,
  peak_total_at timestamptz,
  peak_app integer not null default 0,
  peak_app_at timestamptz,
  started_at timestamptz not null default now()
);
