-- Record of simultaneous VOD connections (movies and series together). It starts from the samples that are still
-- kept (30 days), so the record is not empty after the update.
alter table iptv_panel_peaks
  add column if not exists peak_vod integer not null default 0,
  add column if not exists peak_vod_at timestamptz;

update iptv_panel_peaks p
   set peak_vod = best.vod, peak_vod_at = best.at
  from (select movies + series as vod, sampled_at as at from iptv_panel_samples order by movies + series desc, sampled_at limit 1) best
 where best.vod > 0;