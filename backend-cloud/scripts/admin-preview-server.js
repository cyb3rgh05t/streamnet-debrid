import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { applyAdminSnapshotMutation, summarizeAdminPayload } from "../src/admin-snapshots.js";
import { profileSettingGroups, normalizeAppSettings } from "../src/profile-settings-catalog.js";
import { catalogIdFor, mdblistListInfo, loadSeed, loadStandards, validateFranchise, validateOverrides } from "../src/catalog-config.js";

// Demo state of the central catalog configuration (not persisted).
const franchiseSaved = new Map();
let overridesSaved = {
  rows: { trending_movies: "https://mdblist.com/lists/demo/trending-now" },
  slugs: {},
  extras: {},
  covers: { collection_franchise_james_bond: "https://image.tmdb.org/t/p/w500/demo-bond.jpg" },
  sources: {
    collection_franchise_terminator: { curated: ["tv:433"] },
    collection_franchise_hunger_games: { curated: ["movie:101299", "movie:101300"] },
  },
  hidden: ["just_added"],
  newRows: [{ id: "top-horror", title: "Top Horror", url: "https://mdblist.com/lists/demo/top-horror", mediaType: "movie", after: "trending_movies" }],
};
let demoAutomaticEnabled = true;
let demoAutomaticSteps = { sessions: { on: true, days: 7 }, pairing: { on: true }, devices: { on: false, days: 30 }, superseded: { on: true, days: 3 }, events: { on: false, days: 7 } };
const demoAutomaticKinds = [
  { key: "sessions", label: "Tote Logins", description: "Logins, die widerrufen oder abgelaufen sind. Jede Erneuerung eines Logins hinterlässt eine solche Zeile. Gültige Logins bleiben immer.", param: "sessionDays", paramLabel: "Tage tot" },
  { key: "pairing", label: "Abgelaufene Einmal-Codes", description: "TV-Kopplungscodes (10 Minuten gültig), Discord-Logins und Passwort-Reset-Tokens, die seit mehr als einem Tag abgelaufen sind. Das ist nicht die Anmeldung eines Fernsehers: die steht bei den Logins und bleibt unberührt.", param: null, paramLabel: null },
  { key: "devices", label: "Lange stille Geräte", description: "Geräte, die sich lange nicht gemeldet haben, samt Live-Status und App-Start-Ereignissen. Sie erscheinen beim nächsten Start der App neu.", param: "deviceDays", paramLabel: "Tage still" },
  { key: "superseded", label: "Ersetzte Geräte", description: "Geräte, die sich seit der Frist nicht gemeldet haben, obwohl ein neueres Gerät derselben Art (Account, Plattform, Gerätetyp) aktiv ist. Typisch nach einer Neuinstallation. Sie erscheinen beim nächsten Start der App neu.", param: "supersededDays", paramLabel: "Tage still" },
  { key: "events", label: "Alte App-Start-Ereignisse", description: "Ereignisse, die älter als die Frist sind. Je Gerät bleibt das neueste.", param: "eventDays", paramLabel: "Tage alt" },
];
const demoAutomatic = (extra = {}) => ({
  enabled: demoAutomaticEnabled,
  intervalMs: 6 * 3_600_000,
  nextRunAt: demoAutomaticEnabled ? new Date(Date.now() + 3 * 3_600_000).toISOString() : null,
  lastRun: { at: new Date(Date.now() - 3 * 3_600_000).toISOString(), removed: { logins: 912, tvPairings: 4, supersededDevices: 2 }, error: null },
  steps: demoAutomaticSteps,
  kinds: demoAutomaticKinds,
  ...extra,
});
let demoAppDefaults = { settings: { autoPlayNext: false, subtitleSize: "Large" }, updatedAt: "2026-11-26T12:00:00.000Z" };
let demoGaps = [
  { id: "demo-gap-1", email: "nie.geraet@example.test", createdAt: "2026-11-06T07:12:00Z", lastDeviceSeenAt: null, snapshotUpdatedAt: "2026-11-15T12:55:00Z" },
  { id: "demo-gap-2", email: "auch.keins@example.test", createdAt: "2026-11-06T07:32:00Z", lastDeviceSeenAt: null, snapshotUpdatedAt: "2026-11-15T12:55:00Z" },
  { id: "demo-gap-3", email: "nur.web@example.test", createdAt: "2026-10-31T10:00:00Z", lastDeviceSeenAt: "2026-11-10T09:00:00Z", snapshotUpdatedAt: "2026-11-12T19:13:00Z" },
];
let overridesUpdatedAt = new Date().toISOString();

const publicDirectory = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "../public",
);
const accounts = [
  {
    id: "c359e606-48d3-4f16-924c-243178cbcc01",
    email: "alex.muster@example.test",
    created_at: "2026-08-03T11:24:00.000Z",
    updated_at: "2026-10-28T15:52:00.000Z",
    revision: 12,
    snapshot_updated_at: "2026-10-28T15:52:00.000Z",
    profile_count: 2,
    online_device_count: 1,
  },
  {
    id: "c359e606-48d3-4f16-924c-243178cbcc02",
    email: "samira.demo@example.test",
    created_at: "2026-07-14T08:10:00.000Z",
    updated_at: "2026-10-27T20:16:00.000Z",
    revision: 7,
    snapshot_updated_at: "2026-10-27T20:16:00.000Z",
    profile_count: 3,
    online_device_count: 2,
  },
  {
    id: "c359e606-48d3-4f16-924c-243178cbcc03",
    email: "taylor.preview@example.test",
    created_at: "2026-05-22T17:42:00.000Z",
    updated_at: "2026-10-22T09:05:00.000Z",
    revision: 3,
    snapshot_updated_at: "2026-10-22T09:05:00.000Z",
    profile_count: 1,
    online_device_count: 0,
  },
];
const mimeTypes = {
  ".css": "text/css; charset=utf-8",
  ".html": "text/html; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".svg": "image/svg+xml",
};

// Edits made through the demo UI stay in memory until the server restarts.
const demoHistory = Array.from({ length: 58 }, (_, index) => {
  const tv = index % 3 !== 0;
  return {
    id: `demo-history-${index}`,
    profile_id: index % 4 === 0 ? "profile-kids" : "profile-living-room",
    media_type: tv ? "tv" : "movie",
    tmdb_id: 1000 + index,
    season: tv ? 1 + (index % 3) : null,
    episode: tv ? 1 + (index % 8) : null,
    title: tv ? `Demo-Serie ${index % 7}` : `Demo-Film ${index % 9}`,
    episode_title: tv ? `Folge ${1 + (index % 8)}` : null,
    progress: Math.min(1, (index % 10) / 9),
    position_seconds: (index % 10) * 280,
    duration_seconds: 2520,
    poster_path: null,
    stream_title: null,
    updated_at: new Date(Date.now() - index * 5_400_000).toISOString(),
  };
});
const demoSettingEdits = new Map();
function withDemoEdits(account) {
  return { ...buildDemoPayload(account), ...demoSettingEdits.get(account.id) };
}

function buildDemoPayload(account) {
  const addon = (id, name, type, version, extra = {}) => ({
    id,
    name,
    type,
    version,
    url: `https://addons.example.test/${id}/manifest.json`,
    isEnabled: true,
    isInstalled: true,
    runtimeKind: "STREMIO",
    installSource: "DIRECT_URL",
    description: `${name} (Demo-Add-on)`,
    transportUrl: "[REDACTED]",
    manifest: {
      id,
      name,
      version,
      resources: ["catalog", "meta", "stream"],
      types: ["movie", "series"],
      catalogs: [
        { id: `${id}.popular`, type: "movie", name: "Beliebt" },
        { id: `${id}.new`, type: "series", name: "Neu" },
      ],
      logo: `https://addons.example.test/${id}/icon.png`,
    },
    ...extra,
  });
  const addons = [
    addon("opensubtitles", "OpenSubtitles v3", "SUBTITLE", "1.0.0"),
    addon(
      "com.demo.streamer.p.alpha",
      "StreamNet NZB (alpha)",
      "CUSTOM",
      "1.8.4",
    ),
    addon(
      "com.demo.streamer.p.beta",
      "StreamNet NZB (beta)",
      "CUSTOM",
      "1.8.4",
      { isEnabled: false },
    ),
    addon("cinemeta", "Cinemeta", "OFFICIAL", "3.0.13"),
    addon("com.demo.torrent", "Demo Torrent Hub", "CUSTOM", "0.9.2"),
  ];
  const profiles = [
    {
      id: "profile-living-room",
      name: "Wohnzimmer",
      isKidsProfile: false,
      avatarColor: "#e5a209",
      language: "de-DE",
    },
    {
      id: "profile-kids",
      name: "Kinder",
      isKidsProfile: true,
      avatarColor: "#68d89b",
      language: "de-DE",
    },
  ];
  const playlist = (id, name, count) => ({
    id,
    name,
    m3uUrl: id === "streamnet_tv" ? "https://xui.streamnet.live/get.php?username=demo&password=demo&type=m3u_plus" : "https://provider.example.test/get.php?username=demo&password=demo",
    epgUrl: "https://provider.example.test/xmltv.php?username=demo&password=demo",
    enabled: true,
    channelCount: count,
    lastRefreshedAt: "2026-10-28T12:30:00.000Z",
    xtream: {
      username: "[REDACTED]",
      password: "[REDACTED]",
      host: "[REDACTED]",
    },
  });
  const catalog = (id, name, sourceType) => ({
    id,
    name,
    sourceType,
    isVisible: true,
    order: 0,
    config: { mediaType: "movie", sort: "popularity.desc", pageSize: 20 },
  });
  const catalogs = [
    catalog("popular-movies", "Beliebte Filme", "PREINSTALLED"),
    catalog("trending-series", "Serien im Trend", "PREINSTALLED"),
    catalog("trakt-watchlist", "Trakt-Watchlist", "TRAKT"),
    catalog("addon-new", "Neu im Add-on", "ADDON"),
  ];
  const watchlist = (titles) =>
    titles.map((title, index) => ({
      tmdbId: 1000 + index * 37,
      mediaType: index % 2 ? "tv" : "movie",
      title,
      addedAt: `2026-10-${String(10 + index).padStart(2, "0")}T18:00:00.000Z`,
    }));
  return {
    schemaVersion: 4,
    updatedAt: account.snapshot_updated_at,
    addonsUpdatedAt: "2026-10-20T09:00:00.000Z",
    profiles,
    addons,
    addonsByProfile: {
      "profile-living-room": addons,
      "profile-kids": addons.slice(0, 2),
    },
    iptvByProfile: {
      "profile-living-room": {
        playlists: [
          playlist("streamnet_tv", "StreamNet TV", 1840),
          playlist("demo-sports", "Demo Sport", 212),
        ],
      },
      "profile-kids": {
        playlists: [{ ...playlist("streamnet_tv", "StreamNet TV", 1840), streamNetHostOverride: "https://alt.streamnet.test" }],
      },
    },
    catalogs,
    catalogsByProfile: {
      "profile-living-room": catalogs,
      "profile-kids": catalogs.slice(0, 2),
    },
    catalogsUpdatedAtByProfile: {
      "profile-living-room": "2026-10-21T10:00:00.000Z",
      "profile-kids": "2026-10-18T16:40:00.000Z",
    },
    watchlistByProfile: {
      "profile-living-room": watchlist([
        "Dune: Part Two",
        "Severance",
        "The Bear",
        "Arrival",
      ]),
      "profile-kids": watchlist(["Klaus"]),
    },
    localContinueWatchingByProfile: {
      "profile-living-room": [
        { id: 1, title: "Demo-Serie 1", season: 2, episode: 4, episodeTitle: "Der Wendepunkt", progress: 63, mediaType: "tv", posterPath: "https://image.tmdb.org/t/p/w780/demo-serie.jpg", updatedAtMs: Date.now() - 3_600_000, resumePositionSeconds: 1590, durationSeconds: 2520 },
        { id: 2, title: "Demo-Film 3", progress: 21, mediaType: "movie", posterPath: "/demo-film.jpg", updatedAtMs: Date.now() - 86_400_000, resumePositionSeconds: 1800, durationSeconds: 7800 },
        { id: 3, title: "Demo-Serie 5", season: 1, episode: 1, progress: 0, isUpNext: true, mediaType: "tv", posterPath: null, updatedAtMs: Date.now() - 172_800_000, durationSeconds: 2700 },
        ...Array.from({ length: 12 }, (_, i) => ({ id: 100 + i, title: `Demo-Film ${10 + i}`, progress: 10 + i * 5, mediaType: "movie", posterPath: null, updatedAtMs: Date.now() - (3 + i) * 86_400_000, resumePositionSeconds: 600, durationSeconds: 6000 })),
      ],
      "profile-kids": [
        { id: 4, title: "Demo-Trickfilm", progress: 80, mediaType: "movie", posterPath: null, updatedAtMs: Date.now() - 7_200_000, resumePositionSeconds: 4300, durationSeconds: 5400 },
      ],
      // Left over from a deleted profile: the panel has to flag it and offer the cleanup.
      "profile-deleted": [
        { id: 5, title: "Demo-Rest", progress: 0, mediaType: "tv", season: 22, episode: 1116, posterPath: null, updatedAtMs: Date.now() - 300_000, durationSeconds: 1500 },
      ],
    },
    profileSettingsById: {
      "profile-living-room": { autoPlayNext: false, subtitleSize: "Large", accentColor: "Blue", smoothScrolling: true, trailerDelaySeconds: 3 },
      "profile-kids": { cardLayoutMode: "Poster" },
    },
    settingsByProfile: {
      "profile-living-room": {
        subtitleLanguage: "de",
        autoPlayNext: true,
        tvNavigationSound: true,
        hideBudget: false,
      },
      "profile-kids": {
        subtitleLanguage: "de",
        autoPlayNext: false,
        tvNavigationSound: false,
        hideBudget: true,
      },
    },
    fieldUpdatedAt: {
      "settings:profile-living-room:subtitleLanguage":
        "2026-10-12T20:00:00.000Z",
      "settings:profile-kids:autoPlayNext": "2026-10-14T07:30:00.000Z",
    },
  };
}

function json(reply, status, value) {
  reply.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
  });
  reply.end(JSON.stringify(value));
}

async function readBody(request) {
  let body = "";
  for await (const chunk of request) body += chunk;
  return body ? JSON.parse(body) : {};
}

const server = createServer(async (request, reply) => {
  const url = new URL(request.url || "/", "http://127.0.0.1:4173");
  if (request.method === "POST" && url.pathname === "/admin-api/login") {
    const body = await readBody(request);
    if (body.username !== "preview" || body.password !== "preview1234") {
      return json(reply, 401, { error: "Demo-Zugang: preview / preview1234" });
    }
    return json(reply, 200, {
      access_token: "local-admin-preview-token",
      token_type: "bearer",
      expires_in: 1800,
      admin: { id: "preview-admin", username: "preview" },
    });
  }

  if (url.pathname.startsWith("/admin-api/")) {
    if (request.headers.authorization !== "Bearer local-admin-preview-token") {
      return json(reply, 401, { error: "Demo-Anmeldung erforderlich" });
    }
    if (url.pathname === "/admin-api/device-activity") {
      const requested = url.searchParams.get("days");
      const days = requested === "all" ? 120 : [7, 14, 30].includes(Number(requested)) ? Number(requested) : 7;
      const today = new Date();
      const counts = [24, 31, 28, 46, 39, 57, 42];
      return json(reply, 200, {
        timezone: "UTC",
        demo: true,
        mix: [
          { platform: "android", device_type: "tv", devices: 74 },
          { platform: "android", device_type: "phone", devices: 41 },
          { platform: "web", device_type: "web", devices: 16 },
          { platform: "android", device_type: "tablet", devices: 9 },
          { platform: "", device_type: "", devices: 3 },
        ],
        days: Array.from({ length: days }, (_, index) => {
          const date = new Date(
            Date.UTC(
              today.getUTCFullYear(),
              today.getUTCMonth(),
              today.getUTCDate() - days + 1 + index,
            ),
          );
          return {
            date: date.toISOString().slice(0, 10),
            devices: counts[index % counts.length],
          };
        }),
      });
    }
    if (url.pathname === "/admin-api/version-status") {
      const ago = (hours) => new Date(Date.now() - hours * 3_600_000).toISOString();
      const old = (platform, deviceType, version, hours, behind) => ({ platform, deviceType, version, distribution: platform === "web" ? "web" : "sideload", lastSeen: ago(hours), behind });
      return json(reply, 200, {
        available: true,
        demo: true,
        windowDays: 30,
        latest: { android: "2.6.042", web: "1.0.099" },
        lookupErrors: {},
        totals: { devices: 143, current: 96, outdated: 41, ahead: 1, unknown: 5, accounts: 88, accountsOutdated: 29, staleDevices: 212, supersededDevices: 9, accountsWebOnly: 11, accountsWithoutDevice: 40, accountsTotal: 128 },
        platforms: {},
        spread: {
          android: [
            { version: "2.6.042", devices: 61, status: "current" },
            { version: "2.6.041", devices: 22, status: "outdated" },
            { version: "2.6.038", devices: 9, status: "outdated" },
            { version: "2.6.031", devices: 6, status: "outdated" },
            { version: "2.5.097", devices: 2, status: "outdated" },
            { version: null, devices: 3, status: "unknown" },
          ],
        },
        web: {
          activeToday: 14,
          active7Days: 38,
          active30Days: 71,
          accounts30Days: 52,
          versions: [
            { version: "1.0.099", profiles: 35, status: "current" },
            { version: "1.0.097", profiles: 4, status: "outdated" },
            { version: "1.0.091", profiles: 1, status: "outdated" },
          ],
        },
        accounts: [
          { accountId: "c359e606-48d3-4f16-924c-243178cbcc04", email: "viele.geraete@example.test", lastSeen: ago(0.2), outdated: 13, devices: [old("android", "tv", "2.6.041", 0.2, 1), old("android", "tv", "2.6.041", 3, 1), old("android", "phone", "2.6.030", 4, 12), old("android", "tv", "2.6.029", 6, 13), old("android", "tv", "2.6.029", 9, 13), old("android", "tv", "2.6.031", 12, 11), old("android", "tablet", "2.6.020", 20, 22), old("web", "web", "1.0.097", 30, null), old("web", "web", "1.0.087", 31, null), old("web", "phone", "1.0.086", 33, null), old("web", "web", "1.0.075", 40, null), old("web", "web", "1.0.075", 41, null), old("web", "web", "1.0.073", 50, null)] },
          { accountId: "c359e606-48d3-4f16-924c-243178cbcc01", email: "viel.push@example.test", lastSeen: ago(1), outdated: 3, devices: [old("android", "tv", "2.6.031", 1, 11), old("android", "phone", "2.6.038", 6, 4), old("web", "web", "1.0.097", 30, 2)] },
          { accountId: "c359e606-48d3-4f16-924c-243178cbcc02", email: "mehrere.geraete@example.test", lastSeen: ago(5), outdated: 2, devices: [old("android", "tablet", "2.6.041", 5, 1), old("android", "tv", "2.6.041", 40, 1)] },
          { accountId: "c359e606-48d3-4f16-924c-243178cbcc03", email: "alte.app@example.test", lastSeen: ago(200), outdated: 1, devices: [old("android", "tv", "2.5.097", 200, null)] },
        ],
        accountsTruncated: false,
        withoutDevice: [
          { accountId: "demo-gap-1", email: "nie.geraet@example.test", lastSync: ago(48) },
          { accountId: "demo-gap-2", email: "auch.keins@example.test", lastSync: ago(900) },
          { accountId: "demo-gap-3", email: "nie.sync@example.test", lastSync: null },
        ],
      });
    }
    if (url.pathname === "/admin-api/info") {
      return json(reply, 200, { version: "2.6.043" });
    }
    if (url.pathname.startsWith("/admin-api/settings/server")) {
      if (url.pathname.endsWith("/test")) return json(reply, 200, { ok: true, message: "TMDB akzeptiert den Schlüssel." });
      return json(reply, 200, {
        tmdb: { source: "env", hint: null },
        resend: { source: "panel", hint: "x7Qa" },
        emailFrom: { source: "default", value: "StreamNet Cloud <noreply@example.com>" },
        cors: { source: "env", value: "https://web.streamnet.live,http://localhost:3000,http://localhost:3001" },
        accessTokenTtlSeconds: { source: "panel", value: 1800 },
        refreshTokenTtlDays: { source: "default", value: 30 },
        passwordResetTtlMinutes: { source: "default", value: 30 },
        refreshReuseGraceSeconds: { source: "default", value: 120 },
        logLevel: { source: "env", value: "info" },
        limits: {
          accessTokenTtlSeconds: { min: 60, max: 86400, unit: "Sekunden" },
          refreshTokenTtlDays: { min: 1, max: 365, unit: "Tage" },
          passwordResetTtlMinutes: { min: 5, max: 1440, unit: "Minuten" },
          refreshReuseGraceSeconds: { min: 0, max: 600, unit: "Sekunden" },
        },
        logLevels: ["error", "warn", "info", "debug", "trace"],
        unreadable: false,
      });
    }
    if (url.pathname.startsWith("/admin-api/mail/password-resets")) {
      const ago = (hours) => new Date(Date.now() - hours * 3_600_000).toISOString();
      return json(reply, 200, {
        missing: false,
        counts: { total: 41, last24h: 3, last7d: 9, completed: 5, open: 1, expired: 1, unknown: 2, mailFailed: 0 },
        rows: [
          { id: "1", email: "anna@example.org", status: "open", requestedAt: ago(0.2), completedAt: null },
          { id: "2", email: "tippfehler@gmial.com", status: "unknown", requestedAt: ago(2), completedAt: null },
          { id: "3", email: "ben@example.org", status: "completed", requestedAt: ago(5), completedAt: ago(4.9) },
          { id: "4", email: "chris@example.org", status: "expired", requestedAt: ago(30), completedAt: null },
        ],
      });
    }
    if (url.pathname === "/admin-api/mail/sent") {
      const ago = (hours) => new Date(Date.now() - hours * 3_600_000).toISOString();
      const all = [
        { id: "1", recipient: "anna@example.org", subject: "StreamNet Cloud: Confirm your email / E-Mail bestätigen", at: ago(0.3), outcome: "email.delivered", bucket: "ok", detail: null },
        { id: "2", recipient: "ben@example.org", subject: "StreamNet Cloud: Reset your password / Passwort zurücksetzen", at: ago(1), outcome: "email.sent", bucket: "pending", detail: null },
        { id: "3", recipient: "info@de-vrieze.de", subject: "StreamNet: Bitte die App aktualisieren", at: ago(2), outcome: "email.bounced", bucket: "problem", detail: "Transient/ContentRejected: The recipient's email provider sent a bounce message because the message contains content that the provider doesn't allow." },
        { id: "4", recipient: "sepp@mystreamnet.club", subject: "StreamNet: Bitte die App aktualisieren", at: ago(2), outcome: "email.suppressed", bucket: "problem", detail: "The recipient's email address is on the suppression list because it has a recent history of producing hard bounces." },
        { id: "5", recipient: "chris@example.org", subject: "StreamNet Cloud: Confirm your email / E-Mail bestätigen", at: ago(26), outcome: "email.delivered", bucket: "ok", detail: null },
      ];
      const filter = url.searchParams.get("filter") || "";
      const q = (url.searchParams.get("q") || "").toLowerCase();
      const hits = all.filter((mail) => mail.recipient.includes(q));
      const shown = hits.filter((mail) => !filter || mail.bucket === filter);
      const count = (bucket) => hits.filter((mail) => mail.bucket === bucket).length;
      return json(reply, 200, { missing: false, total: shown.length, counts: { all: hits.length, ok: count("ok"), problem: count("problem"), pending: count("pending") }, limit: 25, offset: 0, mails: shown });
    }
    if (url.pathname.startsWith("/admin-api/mail/webhook")) {
      const ago = (hours) => new Date(Date.now() - hours * 3_600_000).toISOString();
      const events = ["email.sent", "email.delivered", "email.delivery_delayed", "email.bounced", "email.complained", "email.failed", "email.suppressed"];
      const view = {
        endpoint: "https://cloud.example.com/webhooks/resend",
        endpointUsable: true,
        resendConfigured: true,
        configured: true,
        webhookId: "4dd369bc-aa82-4ff3-97de-514ae3000ee0",
        events,
        createdAt: ago(48),
        counts: { "email.sent": 42, "email.delivered": 39, "email.delivery_delayed": 1, "email.bounced": 2, "email.complained": 0 },
        problems: [
          { type: "email.bounced", recipient: "tippfehler@gmial.com", subject: "StreamNet Cloud: Confirm your email / E-Mail bestätigen", detail: "Transient/ContentRejected: The recipient's email provider sent a bounce message because the message you sent contains content that the provider doesn't allow. You might be able to send a message to the same recipient if you change the content of the message.", at: ago(3) },
          { type: "email.suppressed", recipient: "sepp@mystreamnet.club", subject: "x", detail: "The recipient's email address is on the suppression list because it has a recent history of producing hard bounces.", at: ago(3) },
          { type: "email.delivery_delayed", recipient: "voll@example.org", subject: "StreamNet Cloud: Reset your password", detail: "Mailbox full", at: ago(20) },
        ],
        lastEventAt: ago(0.2),
        missing: false,
      };
      if (url.pathname.endsWith("/check")) return json(reply, 200, { ok: true, message: "Der Webhook ist bei Resend eingeschaltet und zeigt auf diesen Server." });
      return json(reply, 200, view);
    }
    if (url.pathname === "/admin-api/mail/outdated/draft") {
      if (request.method === "PUT") return json(reply, 200, { saved: true });
      return json(reply, 200, { subject: "StreamNet: Bitte die App aktualisieren", text: "Standardtext", version: null, saved: false });
    }
    if (url.pathname.startsWith("/admin-api/mail/outdated")) {
      if (url.pathname.endsWith("/defaults")) {
        return json(reply, 200, {
          subject: "StreamNet: Bitte die App aktualisieren",
          text: "Hallo,\n\ndeine StreamNet-App ist veraltet und kann sich nicht mehr selbst aktualisieren. Bitte installiere die neue Version einmal von Hand:\n\n1. Die Downloader-App öffnen\n2. Diesen Code eingeben: [CODE HIER EINTRAGEN]\n3. Die neue Version laden und installieren\n\nDanach aktualisiert sich die App wieder von selbst. Deine Daten bleiben erhalten.",
          maxRecipients: 500,
          configured: true,
        });
      }
      if (url.pathname.endsWith("/preview")) return json(reply, 200, { accounts: 3, devices: 5, versions: { "2.6.029": 2, "2.6.030": 1 }, recipients: [{ email: "alegi4@example.de", devices: 2, versions: ["2.6.029"] }, { email: "jaada@example.com", devices: 1, versions: ["2.6.029"] }, { email: "sepp@example.club", devices: 2, versions: ["2.6.030"] }] });
      const body = await readBody(request);
      if (/\[CODE/i.test(String(body.text ?? ""))) return json(reply, 400, { error: "Im Text steht noch der Platzhalter für den Downloader-Code. Bitte den Code eintragen." });
      if (url.pathname.endsWith("/test")) return json(reply, 200, { sent: 1 });
      return json(reply, 200, { total: 9, sent: 9, failed: 0 });
    }
    if (url.pathname.startsWith("/admin-api/settings/app-policy")) {
      const affected = { devices: 3, accounts: 2 };
      if (url.pathname.endsWith("/preview")) return json(reply, 200, affected);
      if (request.method === "PUT") {
        const body = await readBody(request);
        return json(reply, 200, { minVersion: body.minVersion || null, message: body.message || null, affected, identifiesFrom: "2.6.052" });
      }
      return json(reply, 200, { minVersion: "2.6.060", message: "Bitte aktualisiere die App.", affected, identifiesFrom: "2.6.052" });
    }
    if (url.pathname.startsWith("/admin-api/iptv-panel")) {
      const hours = Array.from({ length: 24 }, (_, index) => {
        const total = Math.round(240 + 190 * Math.sin((index - 6) / 3.8) + (index * 7) % 23);
        return { hour: new Date(Date.now() - (23 - index) * 3_600_000).toISOString(), total, app: Math.round(total * 0.045) };
      });
      const settings = { url: "https://panel.example.com", enabled: true, hasAccessCode: true, hasApiKey: true, apiKeyHint: "1234", unreadable: false, updatedAt: new Date().toISOString() };
      if (url.pathname.endsWith("/test")) return json(reply, 200, { ok: true });
      return json(reply, 200, {
        settings,
        error: null,
        devicesOnline: { total: 14, app: 12 },
        history: {
          hours,
          peakTotal: Math.max(...hours.map((hour) => hour.total)),
          peakApp: 21,
          peakVod: 112,
          record: { total: 531, totalAt: new Date(Date.now() - 3 * 86_400_000).toISOString(), vod: 148, vodAt: new Date(Date.now() - 3 * 86_400_000).toISOString(), app: 27, appAt: new Date(Date.now() - 2 * 86_400_000).toISOString(), since: new Date(Date.now() - 9 * 86_400_000).toISOString() },
        },
        live: {
          sampledAt: new Date().toISOString(),
          truncated: false,
          total: { live: 326, movies: 74, series: 22, all: 422 },
          app: { live: 9, movies: 3, series: 3, all: 15, lines: 11 },
          web: 31,
          other: 376,
          appVersions: [{ version: "2.6.046", connections: 12 }, { version: "2.6.040", connections: 3 }],
          otherClients: [{ name: "TiviMate", connections: 140 }, { name: "XCIPTV", connections: 96 }, { name: "Mozilla", connections: 40 }],
          topStreams: [{ name: "Sky Sport Bundesliga HD", connections: 38, app: 2 }, { name: "RTL HD", connections: 25, app: 1 }, { name: "ZDF", connections: 17, app: 0 }],
          watchingMovies: [{ name: "Dune: Part Two", connections: 7, app: 3 }, { name: "Mamma Mia!", connections: 4, app: 0 }, { name: "Avengers: Infinity War", connections: 3, app: 1 }],
          watchingSeries: [{ name: "Dexter", connections: 5, app: 1, episodes: ["S01E01", "S01E02"] }, { name: "Grimm", connections: 2, app: 0, episodes: ["S03E09"] }],
        },
      });
    }
    if (url.pathname === "/admin-api/maintenance" && request.method === "GET") {
      const ago = (hours) => new Date(Date.now() - hours * 3_600_000).toISOString();
      const step = (key, label, description, param, paramLabel, defaultOn, danger, confirmation) => ({ key, label, description, param, paramLabel, defaultOn, danger, confirmation });
      return json(reply, 200, {
        demo: true,
        database: {
          sizeBytes: 22_020_096,
          tables: [
            { name: "account_sync_snapshots", sizeBytes: 4_874_240, rows: 136 },
            { name: "account_sessions", sizeBytes: 2_768_896, rows: 7074 },
            { name: "sync_push_log", sizeBytes: 2_719_744, rows: 15148 },
            { name: "watch_history", sizeBytes: 1_400_832, rows: 684 },
            { name: "admin_audit_logs", sizeBytes: 712_704, rows: 1289 },
            { name: "device_activity_daily", sizeBytes: 475_136, rows: 1534 },
            { name: "app_usage_events", sizeBytes: 122_880, rows: 178 },
          ],
        },
        automatic: demoAutomatic(),
        steps: [
          step("sessions", "Tote Logins", "Logins, die widerrufen oder abgelaufen sind. Jede Erneuerung eines Logins hinterlässt eine solche Zeile.", "sessionDays", "Tage tot", true, false, null),
          step("pairing", "Abgelaufene Einmal-Codes", "TV-Kopplungscodes (10 Minuten gültig), Discord-Logins und Passwort-Reset-Tokens, die seit mehr als einem Tag abgelaufen sind. Das ist nicht die Anmeldung eines Fernsehers: die steht bei den Logins und bleibt unberührt.", null, null, true, false, null),
          step("devices", "Lange stille Geräte", "Geräte, die sich lange nicht gemeldet haben, samt Live-Status und App-Start-Ereignissen. Sie erscheinen beim nächsten Start der App neu.", "deviceDays", "Tage still", true, false, null),
          step("superseded", "Ersetzte Geräte", "Geräte, die sich seit der Frist nicht gemeldet haben, obwohl ein neueres Gerät derselben Art (Account, Plattform, Gerätetyp) aktiv ist. Typisch nach einer Neuinstallation oder gelöschten App-Daten, weil die App dann eine neue Geräte-Id anlegt. Sie erscheinen beim nächsten Start der App neu.", "supersededDays", "Tage still", true, false, null),
          step("events", "Alte App-Start-Ereignisse", "Ereignisse, die älter als die Frist sind. Je Gerät bleibt das neueste.", "eventDays", "Tage alt", true, false, null),
          step("orphans", "Verwaiste Profildaten", "Daten von Profilen, die in der App gelöscht wurden (Löschmarkierung vorhanden) und seit der Frist unberührt sind. Daten ohne Löschmarkierung bleiben immer. Jeder betroffene Account bekommt eine neue Revision und einen Audit-Eintrag.", "orphanDays", "Tage gelöscht", false, false, null),
          step("accounts", "Inaktive Accounts löschen", "Accounts ohne Gerätemeldung, Login, Sync und Wiedergabe in der Frist werden samt allen Daten endgültig gelöscht. Das lässt sich nicht rückgängig machen.", "accountDays", "Tage inaktiv", false, true, "ACCOUNTS LÖSCHEN"),
        ],
        defaults: { sessionDays: 7, deviceDays: 30, supersededDays: 3, eventDays: 7, orphanDays: 30, accountDays: 90 },
        measurements: [
          { key: "snapshots", label: "Snapshot-Größen", description: "Wie groß die Cloud-Snapshots der Accounts sind (Median, p90, p99, Maximum) und wie oft sie schon geschrieben wurden." },
          { key: "sections", label: "Größte Abschnitte im Snapshot", description: "Welche Bereiche eines Snapshots (Profile, Add-ons, Playlists …) zusammen am meisten Platz brauchen." },
          { key: "compression", label: "Kompression (gzip)", description: "Was gzip einem Push sparen würde. Rechnet jeden Snapshot einmal durch, am rechenintensivsten bei vielen Accounts." },
          { key: "tables", label: "Zeilen-Tabellen", description: "Zeilen, Accounts und Größe von Wiedergabeverlauf, Gesehen-Markierungen, Geräteliste und App-Start-Ereignissen, dazu die Gesehen-Markierungen nach Typ." },
          { key: "pushes", label: "Sync-Pushes", description: "Pushes der letzten 7 Tage (angenommen, ohne Änderung, Konflikte) und die Accounts mit den meisten Pushes der letzten 24 Stunden." },
        ],
        runs: [
          { id: "demo-run-1", operation: "maintenance_run", admin_email: "preview", created_at: ago(26), details: { results: { sessions: { rows: 33 }, devices: { presence: 12 }, orphans: { accounts: 19 } } } },
          { id: "demo-run-2", operation: "maintenance_vacuum", admin_email: "preview", created_at: ago(26.2), details: { table: "account_sessions", sizeBefore: 9_437_184, sizeAfter: 2_768_896 } },
          { id: "demo-run-3", operation: "maintenance_backup", admin_email: "preview", created_at: ago(50), details: { sizeBytes: 3_145_728 } },
        ],
        backup: { available: true, version: "pg_dump (PostgreSQL) 16.16" },
      });
    }
    if (url.pathname === "/admin-api/maintenance/automatic" && request.method === "POST") {
      const body = await readBody(request);
      if (typeof body.enabled === "boolean") demoAutomaticEnabled = body.enabled;
      for (const [key, change] of Object.entries(body.steps ?? {})) demoAutomaticSteps = { ...demoAutomaticSteps, [key]: { ...demoAutomaticSteps[key], ...change } };
      return json(reply, 200, { automatic: demoAutomatic() });
    }
    if (url.pathname === "/admin-api/maintenance/run" && request.method === "POST") {
      const body = await readBody(request);
      const demoResults = {
        sessions: { facts: [["Zeilen", 33]], notes: [] },
        pairing: { facts: [["TV-Kopplungscodes (Einmal-Codes)", 0], ["Discord-Logins", 0], ["Passwort-Reset-Tokens", 0]], notes: [] },
        devices: { facts: [["App-Start-Ereignisse dieser Geräte", 0], ["Geräteeinträge (Live-Status)", 0], ["Ereignisse von Geräten ohne Live-Status, zuletzt vor mehr als der Frist gesehen", 0]], notes: [] },
        superseded: { facts: [["App-Start-Ereignisse dieser Geräte", 4], ["Geräteeinträge (Live-Status)", 6]], notes: [] },
        events: { facts: [["Zeilen", 0]], notes: [] },
        orphans: { facts: [], notes: ["Keine verwaisten Profildaten, die alt genug sind.", "2 Profile bleiben unberührt: nicht 30 Tage gelöscht oder ohne Löschmarkierung."] },
        accounts: { facts: [], notes: ["Keine Accounts, die seit 90 Tagen ohne Gerät, Login, Sync und Wiedergabe sind."] },
      };
      const titles = {
        sessions: "Logins (widerrufen oder abgelaufen, seit mehr als 7 Tagen)",
        pairing: "Abgelaufene Einmal-Codes (seit mehr als 1 Tag)",
        superseded: "Ersetzte Geräte (seit 3 Tagen still, neueres Gerät derselben Art aktiv)",
        devices: "Geräte, die seit 30 Tagen nicht gemeldet haben",
        events: "Alte App-Start-Ereignisse (älter als 7 Tage, je Gerät bleibt das neueste)",
        orphans: "Daten gelöschter Profile (seit 30 Tagen gelöscht)",
        accounts: "Inaktive Accounts (seit 90 Tagen)",
      };
      const results = (body.steps ?? []).filter((key) => demoResults[key]).map((key) => ({
        key,
        title: titles[key],
        ok: true,
        facts: demoResults[key].facts.map(([label, value]) => ({ key: label, label, value, text: String(value) })),
        notes: demoResults[key].notes,
        hint: null,
        counts: {},
      }));
      return json(reply, 200, { apply: body.apply === true, demo: true, results, failed: false, steps: body.steps, params: body.params });
    }
    if (url.pathname === "/admin-api/maintenance/measure" && request.method === "POST") {
      const body = await readBody(request);
      const demo = {
        snapshots: { facts: [["Accounts", "136"], ["Accounts mit Snapshot", "136"], ["Snapshot-Größe, Median", "34,8 KB"], ["Snapshot-Größe, p90", "71,2 KB"], ["Snapshot-Größe, p99", "212,4 KB"], ["Snapshot-Größe, Maximum", "412,0 KB (Limit je Push: 2048 KB)"], ["Snapshots über 1 MB", "0"], ["Revisionen je Account, Median", "41"], ["Revisionen je Account, Maximum", "2.310"]] },
        sections: { tables: [{ title: "Summe über alle Accounts", columns: ["Abschnitt", "Größe", "Accounts"], rows: [["profiles", "3.912,4 KB", "136"], ["addons", "402,1 KB", "98"], ["playlists", "188,0 KB", "41"]] }] },
        compression: { facts: [["Größe nach gzip, Median", "6,1 KB"], ["Größe nach gzip, p90", "12,9 KB"], ["Größe nach gzip, Maximum", "58,3 KB"], ["Anteil der Originalgröße, Median", "18 %"], ["Anteil der Originalgröße, bester", "9 %"], ["Anteil der Originalgröße, schlechtester", "41 %"], ["Gesamt", "4.746,3 KB → 902,8 KB (19 %)"]] },
        tables: { tables: [{ title: "Zeilen-Tabellen", columns: ["Tabelle", "Zeilen", "Accounts", "Größe"], rows: [["watch_history", "684", "35", "1.368,0 KB"], ["watch_state", "2.114", "52", "512,0 KB"], ["device_presence", "39", "30", "96,0 KB"], ["app_usage_events", "178", "21", "120,0 KB"]] }, { title: "watch_state nach Typ", columns: ["Typ", "Zeilen"], rows: [["episode_watched", "1.402"], ["movie_watched", "712"]] }] },
        pushes: { facts: [["Seit", "2026-11-25 07:00 UTC"], ["Pushes", "9.842 von 41 Accounts"], ["Angenommen", "8.700"], ["Ohne Änderung (keine neue Revision, ab Migration 016)", "1.020"], ["Konflikte (409)", "122 = 1,2 %"], ["Ø Push-Größe", "232,4 KB"], ["Hochgeladen gesamt", "2.236.800,0 KB"]], tables: [{ title: "Accounts mit den meisten Pushes, letzte 24 Stunden", columns: ["Account", "Stufe", "Pushes", "Spitze/Std.", "409", "leer", "Geräte", "Upload", "Erster → letzter Push (UTC)"], rows: [["demo.max@example.com", { text: "sehr hoch", level: "flood" }, "877", "172", "0", "0", "1", "190.778,0 KB", "22:48 → 06:53"], ["demo.lena@example.com", { text: "hoch", level: "high" }, "301", "40", "0", "12", "2", "70.100,0 KB", "00:10 → 06:30"], ["demo.tom@example.com", { text: "normal", level: "ok" }, "28", "15", "0", "11", "2", "5.986,5 KB", "19:20 → 21:53"]] }] },
      };
      return json(reply, 200, {
        generatedAt: new Date().toISOString(),
        demo: true,
        results: (body.sections ?? []).filter((key) => demo[key]).map((key) => ({
          key,
          title: { snapshots: "Snapshot-Größen", sections: "Größte Abschnitte im Snapshot", compression: "Kompression (gzip)", tables: "Zeilen-Tabellen", pushes: "Sync-Pushes" }[key],
          facts: (demo[key].facts ?? []).map(([label, text]) => ({ label, text })),
          tables: demo[key].tables ?? [],
          notes: [],
        })),
      });
    }
    if (url.pathname === "/admin-api/maintenance/vacuum" && request.method === "POST") {
      const body = await readBody(request);
      return json(reply, 200, { accepted: true, table: body.table ?? null, mode: body.mode ?? "full", sizeBefore: 22_020_096, sizeAfter: 19_922_944 });
    }
    if (url.pathname === "/admin-api/maintenance/backup" && request.method === "POST") {
      return json(reply, 501, { error: "Demo: Im Demo-Modus gibt es kein Backup." });
    }
    if (url.pathname === "/admin-api/sync-health") {
      const account = (accountId, email, pushes, peakPerHour, unchanged, conflicts, bytes, devices, withoutDevice, appVersions, sections = []) => ({
        accountId, email, pushes, peakPerHour, unchanged, conflicts, bytes, devices, withoutDevice, appVersions,
        liveTvPushLoop: appVersions.some((entry) => entry.platform === "android" && entry.version < "2.6.040"),
        changedSections: sections,
        level: peakPerHour >= 120 ? "flood" : peakPerHour >= 40 ? "high" : "ok",
      });
      const device = (platform, deviceType, version) => ({ platform, deviceType, version });
      return json(reply, 200, {
        available: true,
        demo: true,
        windowHours: 24,
        thresholds: { high: 40, flood: 120 },
        totals: { pushes: 2410, accepted: 2230, unchanged: 170, conflicts: 10, bytes: 540_000_000, accounts: 31, topShare: 0.78 },
        accounts: [
          account("c359e606-48d3-4f16-924c-243178cbcc01", "viel.push@example.test", 1450, 410, 12, 0, 330_000_000, 0, 1450, [device("web", "web", "1.0.097"), device("android", "tv", "2.6.041"), device("android", "phone", "2.6.041"), device("web", "phone", "1.0.097")]),
          account("c359e606-48d3-4f16-924c-243178cbcc02", "mehrere.geraete@example.test", 210, 55, 90, 6, 46_000_000, 3, 0, [device("android", "tablet", "2.6.041"), device("android", "tv", "2.6.041"),           device("android", "phone", "2.6.038")], [{ name: "localContinueWatchingByProfile", pushes: 28 }, { name: "fieldUpdatedAt", pushes: 17 }, { name: "activeProfileId", pushes: 6 }, { name: "localWatchedEpisodeChangesByProfile", pushes: 5 }]),
          account("c359e606-48d3-4f16-924c-243178cbcc03", "alte.app@example.test", 180, 22, 0, 0, 40_000_000, 1, 0, [device("android", "tv", "2.6.031")]),
          account("demo-account-4", "ruhig@example.test", 24, 6, 6, 0, 5_000_000, 2, 0, [device("android", "phone", "2.6.041")]),
        ],
      });
    }
    if (url.pathname === "/admin-api/overview") {
      return json(reply, 200, {
        accounts: 128,
        snapshots: 116,
        active_sessions: 42,
        online_devices: 18,
        events_24h: 1247,
        watch_history_items: 5821,
        watch_state_items: 193,
        database_bytes: 83_886_080,
        profiles: 274,
        new_accounts_24h: 4,
        new_accounts_7d: 19,
        syncs_24h: 67,
        system: {
          checked_at: new Date().toISOString(),
          uptime_seconds: 347820,
          database_connected: true,
          database_query_ms: 12,
          memory_rss_bytes: 157_286_400,
          heap_used_bytes: 48_234_496,
          heap_total_bytes: 67_108_864,
          host_memory_total_bytes: 8_589_934_592,
          host_memory_free_bytes: 4_294_967_296,
          cpu_average_percent: 2.4,
          node_version: "v24.15.0 (Demo)",
          platform: "linux / x64 (Demo)",
          schema_version: "012_device_presence.sql (Demo)",
        },
        versions: { backend: "1.0.042" },
        recent_accounts: accounts,
        recent_audits: [
          {
            id: "demo-audit-1",
            operation: "global_add_playlist",
            account_email: accounts[0].email,
            reason: "Demo: Senderliste aktualisiert",
            created_at: "2026-10-29T09:18:00.000Z",
          },
          {
            id: "demo-audit-2",
            operation: "upsert_addon",
            account_email: accounts[1].email,
            reason: "Demo: Add-on hinzugefügt",
            created_at: "2026-10-29T08:42:00.000Z",
          },
        ],
      });
    }
    if (
      url.pathname === "/admin-api/updates" ||
      url.pathname === "/admin-api/versions"
    ) {
      return json(reply, 200, {
        checked_at: new Date().toISOString(),
        source: "Demo-Versionsdaten (keine Live-Abfrage)",
        components: [
          { component: "backend", version: "1.0.042", source: "Demo-Backend" },
          {
            component: "web",
            version: "1.0.072",
            build: "1793268000000",
            source: "Demo-Webplayer (simuliert)",
          },
          {
            component: "android",
            version: "2.5.082",
            published_at: "2026-10-29T12:45:00Z",
            source: "Demo-APK-Release (simuliert)",
          },
        ],
      });
    }
    if (url.pathname.startsWith("/admin-api/catalog-config")) {
      const seed = await loadSeed();
      const standards = await loadStandards();
      const view = (entry, builtin) => {
        const saved = franchiseSaved.get(entry.id);
        const payload = saved?.payload ?? {};
        return {
          id: entry.id,
          title: builtin ? entry.title : payload.title,
          catalogId: builtin ? entry.catalogId : catalogIdFor(entry.id),
          builtin,
          custom: Boolean(saved),
          coverUrl: builtin ? "" : payload.coverUrl ?? "",
          tabs: payload.tabs ?? entry.tabs,
          tmdbCollections: payload.tmdbCollections ?? [],
          mdblist: payload.mdblist ?? [],
          revision: saved?.revision ?? 0,
          updatedAt: saved?.updatedAt ?? null,
        };
      };
      const franchises = () => [
        ...Object.values(seed).map((entry) => view(entry, true)),
        ...[...franchiseSaved.keys()].filter((id) => !seed[id]).map((id) => view({ id }, false)),
      ];
      const parts = url.pathname.split("/").filter(Boolean);
      try {
        if (parts.length === 2 && request.method === "GET") {
          const stamps = [...franchiseSaved.values()].map((item) => item.updatedAt).concat(overridesUpdatedAt ?? []).sort();
          return json(reply, 200, {
            franchises: franchises(),
            overrides: overridesSaved,
            overridesUpdatedAt,
            updatedAt: stamps.at(-1) ?? null,
            builtinFranchiseIds: Object.keys(seed),
            standards: standards.map(({ id, title, kind, group, sourceUrl, coverUrl, introUrl, mdblist, tmdbCollections, providers, curated, sources }) =>
              ({ id, title, kind, group, sourceUrl, coverUrl, introUrl, mdblist, tmdbCollections, providers, curated, sources, sourceCount: sources.length })),
          });
        }
        if (parts[2] === "list-info" && request.method === "GET") {
          const slugs = String(url.searchParams.get("slugs") || "").split(",").filter(Boolean).slice(0, 30);
          const lists = {};
          for (const slug of slugs) lists[slug] = await mdblistListInfo(slug, async () => null);
          return json(reply, 200, { lists });
        }
        if (parts[2] === "collection-info" && request.method === "GET") {
          const ids = String(url.searchParams.get("ids") || "").split(",").map(Number).filter((id) => id > 0).slice(0, 40);
          return json(reply, 200, { tmdb_available: true, collections: Object.fromEntries(ids.map((id) => [id, { movies: 3 + (id % 5) }])) });
        }
        if (parts[2] === "overrides" && request.method === "PUT") {
          overridesSaved = validateOverrides(await readBody(request), standards);
          overridesUpdatedAt = new Date().toISOString();
          return json(reply, 200, { overrides: overridesSaved });
        }
        if (parts[2] === "franchises" && parts[3]) {
          const id = decodeURIComponent(parts[3]);
          const builtin = Boolean(seed[id]);
          if (request.method === "DELETE") {
            if (!builtin && !franchiseSaved.has(id)) return json(reply, 404, { error: "Unknown franchise" });
            franchiseSaved.delete(id);
            return json(reply, 200, { deleted: !builtin, franchise: builtin ? view(seed[id], true) : null });
          }
          if (request.method === "PUT") {
            if (!builtin && !/^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$/.test(id)) {
              return json(reply, 400, { error: "Id: 3-40 characters, lowercase letters, digits and hyphens" });
            }
            if (!builtin && standards.some((item) => item.id === catalogIdFor(id))) {
              return json(reply, 400, { error: "This id belongs to a built-in franchise" });
            }
            const payload = validateFranchise(id, builtin, await readBody(request));
            franchiseSaved.set(id, { payload, revision: (franchiseSaved.get(id)?.revision ?? 0) + 1, updatedAt: new Date().toISOString() });
            return json(reply, 200, { franchise: view(builtin ? seed[id] : { id }, builtin) });
          }
        }
      } catch (error) {
        return json(reply, error.statusCode || 500, { error: error.message });
      }
    }
    if (request.method === "PATCH" && /^\/admin-api\/accounts\/[^/]+\/snapshot$/.test(url.pathname)) {
      const account = accounts.find((item) => url.pathname === `/admin-api/accounts/${item.id}/snapshot`);
      if (!account) return json(reply, 404, { error: "Demo-Account nicht gefunden" });
      try {
        const body = await readBody(request);
        const next = applyAdminSnapshotMutation(withDemoEdits(account), body);
        demoSettingEdits.set(account.id, next);
        account.revision += 1;
        return json(reply, 200, { accepted: true, revision: account.revision });
      } catch (error) {
        return json(reply, 400, { error: error.message });
      }
    }
    if (request.method === "GET" && url.pathname === "/admin-api/global/default-catalogs") {
      return json(reply, 200, { catalogs: [] });
    }
    if (request.method === "GET" && url.pathname === "/admin-api/global/mdblist-titles") {
      return json(reply, 200, { titles: {} });
    }
    if (request.method === "DELETE" && /^\/admin-api\/accounts\/demo-gap-/.test(url.pathname)) {
      demoGaps = demoGaps.filter((gap) => url.pathname !== `/admin-api/accounts/${gap.id}`);
      return json(reply, 200, { accepted: true });
    }
    if (request.method === "PUT" && url.pathname === "/admin-api/global/app-defaults") {
      try {
        const body = await readBody(request);
        demoAppDefaults = { settings: normalizeAppSettings(body.settings ?? {}, { allowEmpty: true }), updatedAt: new Date().toISOString() };
        return json(reply, 200, { appDefaults: demoAppDefaults });
      } catch (error) {
        return json(reply, 400, { error: error.message });
      }
    }
    if (request.method === "POST" && url.pathname === "/admin-api/global/preview") {
      try {
        const body = await readBody(request);
        normalizeAppSettings(body.data?.settings);
        return json(reply, 200, { preview: true, accepted: false, state: "demo", total: 128, configurable: 116, changed: 116, unchanged: 0, skipped: 12 });
      } catch (error) {
        return json(reply, 400, { error: error.message });
      }
    }
    if (request.method === "PATCH" && url.pathname === "/admin-api/global/snapshot") {
      return json(reply, 200, { preview: false, accepted: true, state: "demo", total: 128, configurable: 116, changed: 116, unchanged: 0, skipped: 12 });
    }
    if (request.method === "GET" && url.pathname === "/admin-api/global") {
      const gaps = demoGaps;
      return json(reply, 200, {
        settingsCatalog: profileSettingGroups,
        appDefaults: demoAppDefaults,
        total: 128,
        configurable: 116,
        skipped: 12,
        playlists: [
          { id: "streamnet_tv", name: "StreamNet TV", accountCount: 116 - gaps.length, missingAccounts: gaps },
          { id: "demo-playlist", name: "Demo-Playlist", accountCount: 32 },
        ],
        addons: [
          { id: "opensubtitles", name: "OpenSubtitles v3", accountCount: 110, missingAccounts: [] },
          { id: "demo-addon", name: "Demo-Add-on", accountCount: 72 },
        ],
        catalogs: [
          {
            id: "demo-trakt",
            name: "Demo-Filmliste",
            sourceType: "TRAKT",
            accountCount: 28,
          },
          {
            id: "demo-system",
            name: "Beliebte Filme",
            sourceType: "PREINSTALLED",
            accountCount: 116,
          },
          {
            id: "demo-addon-catalog",
            name: "Demo-Add-on-Katalog",
            sourceType: "ADDON",
            accountCount: 72,
          },
        ],
      });
    }
    if (url.pathname === "/admin-api/account-stats") {
      return json(reply, 200, {
        total: accounts.length,
        new24h: 2,
        new7d: 9,
        neverSynced: 1,
        online: accounts.filter((account) => account.online_device_count > 0).length,
        active24h: Math.round(accounts.length * 0.42),
        active7d: Math.round(accounts.length * 0.71),
        pendingSignups: 3,
        passwordResets7d: 5,
      });
    }
    if (url.pathname === "/admin-api/accounts") {
      const query = (url.searchParams.get("q") || "").toLowerCase();
      const onlineOnly = url.searchParams.get("online_only") === "1";
      const filtered = accounts.filter(
        (account) =>
          account.email.includes(query) &&
          (!onlineOnly || account.online_device_count > 0),
      );
      const limit = Number(url.searchParams.get("limit") || 10);
      const offset = Number(url.searchParams.get("offset") || 0);
      return json(reply, 200, {
        accounts: filtered.slice(offset, offset + limit),
        total: filtered.length,
        limit,
        offset,
      });
    }
    if (request.method === "GET" && /^\/admin-api\/accounts\/[^/]+\/recently-watched$/.test(url.pathname)) {
      const profile = url.searchParams.get("profile_id") || "demo-profile";
      const now = Date.now();
      return json(reply, 200, {
        tmdb_available: true,
        movies: [
          { profile_id: profile, tmdb_id: 331, title: "Jurassic Park III", release_date: "2001-07-18", poster_path: null, changed_at: now - 3_600_000 },
          { profile_id: profile, tmdb_id: 603, title: "Matrix", release_date: "1999-03-30", poster_path: null, changed_at: now - 86_400_000 },
        ],
        series: [
          { profile_id: profile, tmdb_id: 1399, title: "Beispielserie", release_date: "2011-04-17", poster_path: null, season: 2, episode: 3, episodes: 12, changed_at: now - 7_200_000 },
        ],
      });
    }
    if (request.method === "GET" && /^\/admin-api\/accounts\/[^/]+\/watch-history$/.test(url.pathname)) {
      const profile = url.searchParams.get("profile_id");
      const limit = Number(url.searchParams.get("limit") || 25);
      const offset = Number(url.searchParams.get("offset") || 0);
      const all = demoHistory.filter((item) => !profile || item.profile_id === profile);
      return json(reply, 200, { total: all.length, limit, offset, items: all.slice(offset, offset + limit) });
    }
    if (
      request.method === "GET" &&
      url.pathname.startsWith("/admin-api/accounts/")
    ) {
      const account = accounts.find(
        (item) => url.pathname === `/admin-api/accounts/${item.id}`,
      );
      if (!account)
        return json(reply, 404, { error: "Demo-Account nicht gefunden" });
      const demoPayload = withDemoEdits(account);
      const device = {
        kind: "app_event",
        removable: false,
        profile_id: "demo-profile",
        platform: "android",
        device_type: "tv",
        app_version: "2.5.082",
        app_version_code: 483,
        distribution: "sideload",
      };
      return json(reply, 200, {
        account: {
          ...account,
          active_sessions: 1,
          watch_history_items: 24,
          watch_state_items: 3,
          web: { profiles: 3, last_seen: new Date(Date.now() - 5 * 3_600_000).toISOString(), online: false },
          devices: [
            {
              ...device,
              install_id: "demo-live",
              event_name: "heartbeat",
              last_seen: new Date().toISOString(),
              online: true,
              status_label: "Online (Demo)",
            },
            {
              ...device,
              install_id: "demo-old",
              event_name: "heartbeat",
              last_seen: new Date(Date.now() - 3_600_000).toISOString(),
              online: false,
              status_label: "Offline (Demo)",
            },
            {
              ...device,
              install_id: "demo-legacy",
              platform: "android",
              device_type: "phone",
              event_name: "app_open",
              last_seen: new Date().toISOString(),
              online: false,
              status_label: "Kein Live-Status",
            },
          ],
        },
        settingsCatalog: profileSettingGroups,
        snapshot: {
          revision: account.revision,
          updated_at: account.snapshot_updated_at,
          ...summarizeAdminPayload(demoPayload),
        },
      });
    }
    if (url.pathname === "/admin-api/audits") {
      const ago = (hours) => new Date(Date.now() - hours * 3_600_000).toISOString();
      const entry = (hours, operation, details, extra = {}) => ({
        id: `demo-${hours}-${operation}`, operation, profile_id: null, reason: "Ohne Kommentar", details, revision_before: 0, revision_after: 0,
        created_at: ago(hours), account_id: null, account_email: null, admin_email: "preview", group_count: 1, profile_name: null, ...extra,
      });
      const all = [
        entry(0.2, "maintenance_automatic", { enabled: true, steps: { sessions: { on: true, days: 7 }, pairing: { on: true }, superseded: { on: true, days: 3 } } }, { reason: "Automatische Wartung: Auswahl geändert" }),
        entry(0.5, "maintenance_vacuum", { mode: "full", table: null, sizeBefore: 22_297_623, sizeAfter: 20_627_983 }, { reason: "VACUUM FULL (ganze Datenbank)" }),
        entry(1, "maintenance_run", { results: { sessions: { rows: 1252 }, pairing: { tvPairings: 38, discordLogins: 1 }, superseded: { presence: 7 } } }, { reason: "Wartungsseite" }),
        entry(5, "global_clear_streamnet_host_override", { targetId: "streamnet_tv", batchId: "b1" }, { group_count: 121 }),
        entry(6, "global_add_catalog", { targetId: null, itemId: "custom_7e9f31c7a0e00a4c", batchId: "b2" }, { group_count: 140 }),
        entry(20, "set_profile_field", { field: "trailerDelaySeconds", rootKey: "profileSettingsById" }, { account_id: "demo-1", account_email: "viel.push@example.test", profile_id: "p1", profile_name: "Wohnzimmer", revision_before: 53228, revision_after: 53229 }),
        entry(24, "delete_addon", { itemId: "community.streamnzb", itemName: "StreamNet NZB" }, { account_id: "demo-2", account_email: "mehrere.geraete@example.test", revision_before: 410, revision_after: 411, reason: "Kaputtes Add-on" }),
        entry(30, "cleanup_orphan_profiles", { orphanProfiles: 1, entries: 14 }, { account_id: "demo-1", account_email: "viel.push@example.test", revision_before: 120, revision_after: 121 }),
        entry(48, "catalog_overrides_save", { rows: 0, covers: 0, extras: 0, hidden: 0, newRows: 1, sources: 3 }),
        entry(60, "delete_account", { email: "weg@example.test", accountId: "x" }),
      ];
      const category = url.searchParams.get("category") || "";
      const q = (url.searchParams.get("q") || "").toLowerCase();
      const kind = (op) => op.startsWith("maintenance_") ? "maintenance" : op.startsWith("global_") ? "global" : op.startsWith("catalog_") || op === "app_defaults_save" ? "config" : "account";
      const audits = all.filter((item) => (!category || kind(item.operation) === category) && (!q || `${item.operation} ${item.reason} ${item.account_email ?? ""}`.toLowerCase().includes(q)));
      return json(reply, 200, {
        audits,
        total: audits.length,
        limit: Number(url.searchParams.get("limit") || 10),
        offset: 0,
      });
    }
    return json(reply, 501, {
      error: "Diese Aktion ist im Demo-Modus deaktiviert",
    });
  }

  const requestedPath =
    url.pathname === "/admin"
      ? "admin.html"
      : url.pathname.startsWith("/admin/")
        ? url.pathname.slice("/admin/".length)
        : url.pathname.startsWith("/assets/")
          ? url.pathname.slice(1)
          : null;
  if (!requestedPath) return json(reply, 404, { error: "Not found" });
  const resolvedPath = path.resolve(publicDirectory, requestedPath);
  if (!resolvedPath.startsWith(`${publicDirectory}${path.sep}`)) {
    return json(reply, 404, { error: "Not found" });
  }
  try {
    const content = await readFile(resolvedPath);
    reply.writeHead(200, {
      "content-type":
        mimeTypes[path.extname(resolvedPath)] || "application/octet-stream",
    });
    reply.end(content);
  } catch (error) {
    if (error.code === "ENOENT")
      return json(reply, 404, { error: "Not found" });
    console.error(error);
    return json(reply, 500, {
      error: "Preview-Datei konnte nicht geladen werden",
    });
  }
});

server.listen(4173, "127.0.0.1", () => {
  console.log("Admin preview ready at http://127.0.0.1:4173/admin");
});
