// "Recently watched" of one account for the admin panel, read from the cloud snapshot the same way the app's
// home rows are built: finished titles are plain id marks (movies: TMDB id, episodes: "show_tmdb:id:season:episode")
// plus a change-time map per profile ("key,epochMs|key,epochMs"). Titles and posters are resolved separately.

const EPISODE_KEY = /^show_tmdb:(\d+):(\d+):(\d+)$/;

export function parseChangeMap(raw) {
  const map = new Map();
  if (typeof raw !== "string" || !raw) return map;
  for (const entry of raw.split("|")) {
    const index = entry.lastIndexOf(",");
    if (index <= 0 || index >= entry.length - 1) continue;
    const value = Number(entry.slice(index + 1));
    if (Number.isFinite(value)) map.set(entry.slice(0, index), value);
  }
  return map;
}

function record(value) {
  return value && typeof value === "object" && !Array.isArray(value) ? value : {};
}

// Newest first like the app: the stored list is oldest-to-newest, entries without a change time keep that order.
function newestFirst(keys, changedAt) {
  return [...keys].reverse().sort((a, b) => (changedAt.get(b) ?? 0) - (changedAt.get(a) ?? 0));
}

export function recentlyWatched(payload, { profileId = "", limit = 20 } = {}) {
  const watchedMovies = record(payload?.localWatchedMoviesByProfile);
  const watchedEpisodes = record(payload?.localWatchedEpisodesByProfile);
  const movieChanges = record(payload?.localWatchedMovieChangesByProfile);
  const episodeChanges = record(payload?.localWatchedEpisodeChangesByProfile);
  const profiles = [...new Set([...Object.keys(watchedMovies), ...Object.keys(watchedEpisodes)])]
    .filter((id) => !profileId || id === profileId);

  const movies = [];
  const series = [];
  for (const id of profiles) {
    const movieKeys = (Array.isArray(watchedMovies[id]) ? watchedMovies[id] : [])
      .map(String)
      .filter((value) => /^[1-9]\d*$/.test(value));
    const changes = parseChangeMap(movieChanges[id]);
    for (const key of newestFirst(movieKeys, changes).slice(0, limit)) {
      movies.push({ profile_id: id, tmdb_id: Number(key), changed_at: changes.get(key) ?? null });
    }

    const episodeKeys = (Array.isArray(watchedEpisodes[id]) ? watchedEpisodes[id] : [])
      .map(String)
      .filter((value) => EPISODE_KEY.test(value) && !/^show_tmdb:0+:/.test(value));
    const episodeTimes = parseChangeMap(episodeChanges[id]);
    const perShow = new Map();
    for (const key of episodeKeys) {
      const [, show] = EPISODE_KEY.exec(key);
      perShow.set(show, (perShow.get(show) ?? 0) + 1);
    }
    const seen = new Set();
    for (const key of newestFirst(episodeKeys, episodeTimes)) {
      const [, show, season, episode] = EPISODE_KEY.exec(key);
      if (seen.has(show)) continue;
      seen.add(show);
      if (seen.size > limit) break;
      series.push({
        profile_id: id,
        tmdb_id: Number(show),
        season: Number(season),
        episode: Number(episode),
        episodes: perShow.get(show),
        changed_at: episodeTimes.get(key) ?? null,
      });
    }
  }

  const byTime = (a, b) => (b.changed_at ?? 0) - (a.changed_at ?? 0);
  return {
    movies: movies.sort(byTime).slice(0, limit),
    series: series.sort(byTime).slice(0, limit),
  };
}
