// Reads the connections of the IPTV panel (an Xtream-style panel with an "Admin API") and counts how many of them come
// from the StreamNet app. Only counts leave this module: no lines, no IP addresses, no user names are kept or stored.
// The panel address and the two secrets live in iptv_panel_settings; the secrets are encrypted with a key derived from
// JWT_SECRET and are never returned to the browser, never logged and never part of an error message.
import crypto from "node:crypto";

const pageSize = 1000;
const maxPages = 20;
const requestTimeoutMs = 15_000;
const keepSampleDays = 30;
export const sampleIntervalMs = 60_000;
const minRefreshGapMs = 5_000;

const secretKey = (jwtKey) =>
  crypto.createHash("sha256").update(Buffer.concat([Buffer.from("streamnet-iptv-panel:"), Buffer.from(jwtKey)])).digest();

export function encryptSecret(value, jwtKey) {
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv("aes-256-gcm", secretKey(jwtKey), iv);
  const body = Buffer.concat([cipher.update(String(value), "utf8"), cipher.final()]);
  return `v1:${Buffer.concat([iv, cipher.getAuthTag(), body]).toString("base64")}`;
}

/** The plain secret, or null when it is missing or was encrypted with another JWT_SECRET. */
export function decryptSecret(stored, jwtKey) {
  if (!stored || !String(stored).startsWith("v1:")) return null;
  try {
    const raw = Buffer.from(String(stored).slice(3), "base64");
    const decipher = crypto.createDecipheriv("aes-256-gcm", secretKey(jwtKey), raw.subarray(0, 12));
    decipher.setAuthTag(raw.subarray(12, 28));
    return Buffer.concat([decipher.update(raw.subarray(28)), decipher.final()]).toString("utf8");
  } catch {
    return null;
  }
}

/** "nimbus.example.com", "https://nimbus.example.com/" and friends become "https://nimbus.example.com"; null when unusable. */
export function normalizePanelUrl(input) {
  const text = String(input ?? "").trim();
  if (!text) return "";
  try {
    const url = new URL(/^[a-z][a-z0-9+.-]*:\/\//i.test(text) ? text : `https://${text}`);
    if (!["http:", "https:"].includes(url.protocol) || url.username || url.password || !url.hostname) return null;
    return url.origin;
  } catch {
    return null;
  }
}

/** Access codes and API keys are pasted by hand; refuse anything that could change the request path. */
const validSecret = (value) => /^[A-Za-z0-9_-]{4,200}$/.test(value);

export class PanelError extends Error {}

export function classifyUserAgent(userAgent) {
  const text = String(userAgent ?? "");
  const app = /^StreamNet\/(\S+)/i.exec(text);
  if (app) return { kind: "app", version: app[1] };
  // The web player cannot set a User-Agent of its own and shows up with the bare VLC identification.
  if (/^VLC\/\S+ LibVLC\/\S+$/i.test(text.trim())) return { kind: "web", version: null };
  return { kind: "other", version: null };
}

const connectionKind = (type) => (String(type) === "2" ? "movies" : String(type) === "5" ? "series" : "live");

export function summarizeConnections(rows) {
  const total = { live: 0, movies: 0, series: 0 };
  const app = { live: 0, movies: 0, series: 0 };
  let web = 0;
  let other = 0;
  const appLines = new Set();
  const appVersions = new Map();
  const streams = new Map();
  const movies = new Map();
  const series = new Map();
  const clients = new Map();
  for (const row of rows) {
    const kind = connectionKind(row.type);
    const client = classifyUserAgent(row.user_agent);
    total[kind] += 1;
    if (client.kind === "app") {
      app[kind] += 1;
      appLines.add(String(row.user_id ?? ""));
      appVersions.set(client.version, (appVersions.get(client.version) ?? 0) + 1);
    } else if (client.kind === "web") web += 1;
    else other += 1;
    const family = client.kind === "other" ? String(row.user_agent ?? "").split(/[\s/]/)[0].slice(0, 40) || "unbekannt" : null;
    if (family) clients.set(family, (clients.get(family) ?? 0) + 1);
    const name = String(row.stream_display_name ?? "").trim().slice(0, 120);
    if (name) {
      // Live channels, movies and series are listed apart; an episode counts for its show ("Show - S01E02 - Title").
      const target = kind === "live" ? streams : kind === "movies" ? movies : series;
      const episode = kind === "series" ? /^(.+?) - (S\d{1,3}E\d{1,3})(?: - .*)?$/i.exec(name) : null;
      const label = episode ? episode[1] : name;
      const entry = target.get(label) ?? { name: label, connections: 0, app: 0, ...(kind === "series" ? { episodes: new Set() } : {}) };
      entry.connections += 1;
      if (client.kind === "app") entry.app += 1;
      if (episode) entry.episodes.add(episode[2].toUpperCase());
      target.set(label, entry);
    }
  }
  const ranked = (map, limit) =>
    [...map.values()]
      .sort((a, b) => b.connections - a.connections || b.app - a.app || a.name.localeCompare(b.name))
      .slice(0, limit)
      .map((entry) => (entry.episodes ? { ...entry, episodes: [...entry.episodes].sort().slice(0, 4) } : entry));
  const sum = (part) => part.live + part.movies + part.series;
  return {
    total: { ...total, all: sum(total) },
    app: { ...app, all: sum(app), lines: appLines.size },
    web,
    other,
    appVersions: [...appVersions].map(([version, connections]) => ({ version, connections })).sort((a, b) => b.connections - a.connections),
    otherClients: [...clients].map(([name, connections]) => ({ name, connections })).sort((a, b) => b.connections - a.connections).slice(0, 8),
    topStreams: ranked(streams, 10),
    watchingMovies: ranked(movies, 25),
    watchingSeries: ranked(series, 25),
  };
}

async function callPanel({ url, accessCode, apiKey }, action, params = {}, fetchImpl = fetch) {
  const query = new URLSearchParams({ api_key: apiKey, action, ...params });
  let response;
  try {
    response = await fetchImpl(`${url}/${accessCode}/?${query}`, {
      headers: { accept: "application/json", "user-agent": "StreamNet-Backend" },
      redirect: "error",
      signal: AbortSignal.timeout(requestTimeoutMs),
    });
  } catch (error) {
    // Never pass the original error on: its message can contain the request address with the access code and key.
    if (error?.name === "TimeoutError" || error?.name === "AbortError") throw new PanelError("Das Panel antwortet nicht (Zeitüberschreitung).");
    if (String(error?.cause?.message ?? error?.message ?? "").toLowerCase().includes("redirect")) {
      throw new PanelError("Das Panel leitet weiter. Bitte die endgültige Adresse (meist mit https://) eintragen.");
    }
    throw new PanelError("Das Panel ist nicht erreichbar.");
  }
  if (response.status === 429) throw new PanelError("Das Panel begrenzt die Abfragen (Rate-Limit). Es wird später erneut versucht.");
  if (response.status === 401 || response.status === 403) throw new PanelError("Das Panel lehnt den Zugang ab (Zugangscode, API-Schlüssel oder IP-Freigabe prüfen).");
  if (response.status === 404) throw new PanelError("Zugangscode oder Adresse nicht gefunden (404).");
  let body;
  try {
    body = await response.json();
  } catch {
    throw new PanelError("Das Panel hat keine gültige Antwort geliefert.");
  }
  const status = String(body?.status ?? "");
  if (!response.ok || status !== "STATUS_SUCCESS") {
    const label = /^STATUS_[A-Z_]+$/.test(status) ? ` (${status})` : "";
    throw new PanelError(`Das Panel hat die Abfrage abgelehnt${label}.`);
  }
  return body;
}

/** Checks address, access code and API key; the answer contains nothing from the panel's reply. */
export async function testPanel(credentials, fetchImpl = fetch) {
  await callPanel(credentials, "user_info", {}, fetchImpl);
}

export async function readConnections(credentials, fetchImpl = fetch) {
  const rows = [];
  let truncated = false;
  for (let page = 0; page < maxPages; page += 1) {
    const body = await callPanel(credentials, "live_connections", { start: String(page * pageSize), limit: String(pageSize) }, fetchImpl);
    const data = Array.isArray(body.data) ? body.data : [];
    rows.push(...data);
    const totalRows = Number(body.recordsTotal);
    if (!data.length || data.length < pageSize || (Number.isFinite(totalRows) && rows.length >= totalRows)) return { rows, truncated };
  }
  truncated = true;
  return { rows, truncated };
}

export async function readSettings(pool, jwtKey) {
  const row = (await pool.query("select url, enabled, access_code_enc, api_key_enc, updated_at from iptv_panel_settings where id = 1")).rows[0];
  const accessCode = decryptSecret(row?.access_code_enc, jwtKey);
  const apiKey = decryptSecret(row?.api_key_enc, jwtKey);
  return {
    url: row?.url ?? "",
    enabled: Boolean(row?.enabled),
    accessCode,
    apiKey,
    hasAccessCode: Boolean(row?.access_code_enc),
    hasApiKey: Boolean(row?.api_key_enc),
    // A secret that is stored but cannot be decrypted (JWT_SECRET changed) has to be entered again.
    unreadable: Boolean((row?.access_code_enc && !accessCode) || (row?.api_key_enc && !apiKey)),
    updatedAt: row?.updated_at ? new Date(row.updated_at).toISOString() : null,
  };
}

/** What the browser may see: whether the secrets exist, and the last four characters of the key. */
export const publicSettings = (settings) => ({
  url: settings.url,
  enabled: settings.enabled,
  hasAccessCode: settings.hasAccessCode,
  hasApiKey: settings.hasApiKey,
  apiKeyHint: settings.apiKey ? settings.apiKey.slice(-4) : null,
  unreadable: settings.unreadable,
  updatedAt: settings.updatedAt,
});

/**
 * Saves the address and the switch; a secret is only replaced when a new value is given. Returns { error } for bad input.
 */
export async function saveSettings(pool, jwtKey, input) {
  const url = normalizePanelUrl(input.url);
  if (url === null) return { error: "Die Panel-Adresse ist ungültig." };
  const accessCode = String(input.accessCode ?? "").trim();
  const apiKey = String(input.apiKey ?? "").trim();
  if (accessCode && !validSecret(accessCode)) return { error: "Der Zugangscode enthält ungültige Zeichen." };
  if (apiKey && !validSecret(apiKey)) return { error: "Der API-Schlüssel enthält ungültige Zeichen." };
  const before = await readSettings(pool, jwtKey);
  const wantsEnabled = Boolean(input.enabled);
  const complete = Boolean(url) && (accessCode || before.hasAccessCode) && (apiKey || before.hasApiKey);
  if (wantsEnabled && !complete) return { error: "Zum Aktivieren werden Adresse, Zugangscode und API-Schlüssel gebraucht." };
  await pool.query(
    `insert into iptv_panel_settings (id, url, enabled, access_code_enc, api_key_enc, updated_at)
     values (1, $1, $2, $3, $4, now())
     on conflict (id) do update set url = excluded.url, enabled = excluded.enabled,
       access_code_enc = coalesce($3, iptv_panel_settings.access_code_enc),
       api_key_enc = coalesce($4, iptv_panel_settings.api_key_enc), updated_at = now()`,
    [url, wantsEnabled, accessCode ? encryptSecret(accessCode, jwtKey) : null, apiKey ? encryptSecret(apiKey, jwtKey) : null],
  );
  return {
    changed: {
      urlChanged: url !== before.url,
      enabled: wantsEnabled,
      accessCodeChanged: Boolean(accessCode),
      apiKeyChanged: Boolean(apiKey),
    },
  };
}

/** Removes the access only: the measurements and records stay, so a replaced key does not lose them. */
export async function clearSettings(pool) {
  await pool.query("delete from iptv_panel_settings where id = 1");
}

/** Credentials for a test: values typed into the form win over the stored ones. */
export function resolveCredentials(stored, typed) {
  const url = typed.url === undefined ? stored.url : normalizePanelUrl(typed.url);
  const accessCode = String(typed.accessCode ?? "").trim() || stored.accessCode;
  const apiKey = String(typed.apiKey ?? "").trim() || stored.apiKey;
  if (!url || !accessCode || !apiKey) return null;
  if (!validSecret(accessCode) || !validSecret(apiKey)) return null;
  return { url, accessCode, apiKey };
}

export function createIptvPanelService({ pool, jwtKey, log = null, fetchImpl = fetch, now = () => Date.now() }) {
  let latest = null;
  let lastError = null;
  let inflight = null;
  let lastAttempt = 0;
  let timer = null;

  async function sample() {
    const settings = await readSettings(pool, jwtKey);
    if (!settings.url || !settings.accessCode || !settings.apiKey) {
      latest = null;
      lastError = settings.unreadable ? "Die gespeicherten Zugangsdaten sind nicht mehr lesbar. Bitte neu eingeben." : null;
      return { configured: false };
    }
    try {
      const { rows, truncated } = await readConnections(settings, fetchImpl);
      const summary = summarizeConnections(rows);
      latest = { ...summary, truncated, sampledAt: new Date(now()).toISOString() };
      lastError = null;
      await pool.query(
        `insert into iptv_panel_samples (sampled_at, live, movies, series, app_live, app_movies, app_series, app_lines, other)
         values (now(), $1, $2, $3, $4, $5, $6, $7, $8) on conflict (sampled_at) do nothing`,
        [summary.total.live, summary.total.movies, summary.total.series, summary.app.live, summary.app.movies, summary.app.series, summary.app.lines, summary.web + summary.other],
      );
      await pool.query("delete from iptv_panel_samples where sampled_at < now() - make_interval(days => $1)", [keepSampleDays]);
      await pool.query(
        `insert into iptv_panel_peaks (id, peak_total, peak_total_at, peak_app, peak_app_at) values (1, $1, now(), $2, now())
         on conflict (id) do update set
           peak_total = greatest(iptv_panel_peaks.peak_total, excluded.peak_total),
           peak_total_at = case when excluded.peak_total > iptv_panel_peaks.peak_total then now() else iptv_panel_peaks.peak_total_at end,
           peak_app = greatest(iptv_panel_peaks.peak_app, excluded.peak_app),
           peak_app_at = case when excluded.peak_app > iptv_panel_peaks.peak_app then now() else iptv_panel_peaks.peak_app_at end`,
        [summary.total.all, summary.app.all],
      );
    } catch (error) {
      lastError = error instanceof PanelError ? error.message : "Die Abfrage des Panels ist fehlgeschlagen.";
      if (!(error instanceof PanelError)) log?.warn?.({ err: error.name }, "iptv panel sample failed");
    }
    return { configured: true };
  }

  /** One sample now; calls that come in while one runs, or right after one, share its result. */
  async function refresh({ force = false } = {}) {
    if (inflight) return inflight;
    if (!force && now() - lastAttempt < minRefreshGapMs) return { configured: true };
    lastAttempt = now();
    inflight = sample().finally(() => {
      inflight = null;
    });
    return inflight;
  }

  async function history() {
    const rows = (
      await pool.query(
        `select date_trunc('hour', sampled_at) as hour,
                max(live + movies + series) as total, max(app_live + app_movies + app_series) as app
           from iptv_panel_samples where sampled_at > now() - interval '24 hours' group by 1 order by 1`,
      )
    ).rows;
    const peak = (
      await pool.query(
        `select max(live + movies + series) as total, max(app_live + app_movies + app_series) as app
           from iptv_panel_samples where sampled_at > now() - interval '24 hours'`,
      )
    ).rows[0];
    const record = (await pool.query("select peak_total, peak_total_at, peak_app, peak_app_at, started_at from iptv_panel_peaks where id = 1")).rows[0];
    return {
      record: record
        ? {
            total: Number(record.peak_total),
            totalAt: record.peak_total_at ? new Date(record.peak_total_at).toISOString() : null,
            app: Number(record.peak_app),
            appAt: record.peak_app_at ? new Date(record.peak_app_at).toISOString() : null,
            since: new Date(record.started_at).toISOString(),
          }
        : null,
      hours: rows.map((row) => ({ hour: new Date(row.hour).toISOString(), total: Number(row.total), app: Number(row.app) })),
      peakTotal: peak?.total === null || peak?.total === undefined ? null : Number(peak.total),
      peakApp: peak?.app === null || peak?.app === undefined ? null : Number(peak.app),
    };
  }

  function start() {
    if (timer) return;
    const tick = async () => {
      try {
        const settings = await readSettings(pool, jwtKey);
        if (settings.enabled) await refresh({ force: true });
      } catch (error) {
        log?.warn?.({ err: error?.name }, "iptv panel sampler failed");
      }
    };
    timer = setInterval(tick, sampleIntervalMs);
    timer.unref?.();
  }

  function stop() {
    if (timer) clearInterval(timer);
    timer = null;
  }

  return {
    refresh,
    history,
    start,
    stop,
    current: () => ({ live: latest, error: lastError }),
    reset: () => {
      latest = null;
      lastError = null;
    },
  };
}
