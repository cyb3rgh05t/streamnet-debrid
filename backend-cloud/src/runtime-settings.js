// Settings that can be changed in the admin panel instead of the .env file: the TMDB key, the Resend key (mail delivery),
// the sender address of the mails, the origins allowed to call the API from a browser (CORS), the token and link
// lifetimes and the log level. A value saved here wins over the .env variable; the secrets are encrypted at
// rest (src/secret-box.js), never returned to the browser and never part of an error message or the audit log.
import { createTmdbLookup } from "./tmdb-lookup.js";
import { decryptSecret, encryptSecret } from "./secret-box.js";

const secretFields = {
  tmdbApiKey: { column: "tmdb_api_key_enc", label: "TMDB-Schlüssel", pattern: /^[A-Za-z0-9._-]{8,2000}$/ },
  resendApiKey: { column: "resend_api_key_enc", label: "Resend-Schlüssel", pattern: /^[A-Za-z0-9._-]{8,300}$/ },
};

// Whole numbers with a range, so a typo cannot lock everybody out (a token that lives 1 second) or keep a link forever.
const numberFields = {
  accessTokenTtlSeconds: { column: "access_token_ttl_seconds", label: "Laufzeit Zugangs-Token", min: 60, max: 86_400, unit: "Sekunden" },
  refreshTokenTtlDays: { column: "refresh_token_ttl_days", label: "Laufzeit Login-Sitzung", min: 1, max: 365, unit: "Tage" },
  passwordResetTtlMinutes: { column: "password_reset_ttl_minutes", label: "Gültigkeit Passwort-Link", min: 5, max: 1440, unit: "Minuten" },
  // 0 switches the grace period off: a replaced refresh token is refused at once.
  refreshReuseGraceSeconds: { column: "refresh_reuse_grace_seconds", label: "Schonfrist alter Login-Token", min: 0, max: 600, unit: "Sekunden" },
};

export const logLevels = ["error", "warn", "info", "debug", "trace"];
const maxOrigins = 20;
const maxOriginsLength = 2000;

/**
 * "https://web.example.com, http://localhost:3000" (commas, spaces or line breaks) -> { origins: [...] } or { error }.
 * An origin is scheme, host and optional port, with no path and no trailing slash; "*" is refused because the API
 * answers with credentials allowed.
 */
export function parseOrigins(text) {
  const raw = String(text ?? "").trim();
  if (raw.length > maxOriginsLength) return { error: `Die Liste darf höchstens ${maxOriginsLength} Zeichen haben.` };
  const origins = [];
  for (const entry of raw.split(/[\s,]+/).filter(Boolean)) {
    let url;
    try {
      url = new URL(entry);
    } catch {
      return { error: `„${entry.slice(0, 80)}“ ist keine gültige Adresse. Erlaubt ist z. B. https://web.example.com.` };
    }
    if (!["http:", "https:"].includes(url.protocol) || url.origin !== entry || !url.hostname) {
      return { error: `„${entry.slice(0, 80)}“ muss genau so aussehen: https://host oder https://host:port, ohne Pfad und ohne Schrägstrich am Ende.` };
    }
    if (!origins.includes(entry)) origins.push(entry);
  }
  if (origins.length > maxOrigins) return { error: `Es sind höchstens ${maxOrigins} Adressen erlaubt.` };
  return { origins };
}

// "name@host" or "Name <name@host>"; no line breaks or quotes, so it cannot add mail headers.
const senderPattern = /^(?:[^<>\r\n"@]{1,100}<[^\s<>@"]+@[^\s<>@"]+\.[^\s<>@"]+>|[^\s<>@"]+@[^\s<>@"]+\.[^\s<>@"]+)$/;
export const validSender = (value) => value.length <= 200 && senderPattern.test(value);

const missingTable = (error) => error?.code === "42P01";
const missingColumn = (error) => error?.code === "42703";

const storedColumns = "tmdb_api_key_enc, resend_api_key_enc, email_from";
const extraColumns = "cors_allowed_origins, access_token_ttl_seconds, refresh_token_ttl_days, password_reset_ttl_minutes, refresh_reuse_grace_seconds, log_level";

export async function readStored(pool, jwtKey) {
  let row;
  try {
    try {
      row = (await pool.query(`select ${storedColumns}, ${extraColumns} from server_settings where id = 1`)).rows[0];
    } catch (error) {
      // Migration 024 has not run yet: the keys and the sender saved before it must keep working.
      if (!missingColumn(error)) throw error;
      row = (await pool.query(`select ${storedColumns} from server_settings where id = 1`)).rows[0];
    }
  } catch (error) {
    if (!missingTable(error)) throw error;
  }
  const tmdbApiKey = decryptSecret(row?.tmdb_api_key_enc, jwtKey);
  const resendApiKey = decryptSecret(row?.resend_api_key_enc, jwtKey);
  return {
    tmdbApiKey,
    resendApiKey,
    emailFrom: row?.email_from || null,
    corsAllowedOrigins: row?.cors_allowed_origins || null,
    accessTokenTtlSeconds: row?.access_token_ttl_seconds ?? null,
    refreshTokenTtlDays: row?.refresh_token_ttl_days ?? null,
    passwordResetTtlMinutes: row?.password_reset_ttl_minutes ?? null,
    refreshReuseGraceSeconds: row?.refresh_reuse_grace_seconds ?? null,
    logLevel: row?.log_level || null,
    // Stored but not decryptable (JWT_SECRET changed): has to be entered again.
    unreadable: Boolean((row?.tmdb_api_key_enc && !tmdbApiKey) || (row?.resend_api_key_enc && !resendApiKey)),
  };
}

/**
 * fallback: what the .env says ({ tmdbApiKey, resendApiKey, emailFrom, emailFromSource: "env" | "default", and for
 * the other values { value, source } under corsAllowedOrigins, accessTokenTtlSeconds, refreshTokenTtlDays,
 * passwordResetTtlMinutes, refreshReuseGraceSeconds and logLevel }).
 * onChange(settings) runs whenever the settings are read afresh (at most every ttlMs, and after a save).
 */
export function createRuntimeSettings({ pool, jwtKey, fallback = {}, log = null, ttlMs = 30_000, now = Date.now, onChange = null }) {
  let cached = null;
  let cachedAt = 0;
  let lookup = null;
  let lookupKey = null;
  let originsText = null;
  let originsSet = new Set();

  const merge = (stored) => {
    const pick = (own, env) => (own ? { value: own, source: "panel" } : env ? { value: env, source: "env" } : { value: "", source: "none" });
    // A value of the panel, else the .env or the built-in default (the caller says which of the two it is).
    const withDefault = (own, env) => (own !== null && own !== undefined
      ? { value: own, source: "panel" }
      : { value: env?.value, source: env?.source ?? "default" });
    return {
      tmdbApiKey: pick(stored.tmdbApiKey, fallback.tmdbApiKey),
      resendApiKey: pick(stored.resendApiKey, fallback.resendApiKey),
      emailFrom: stored.emailFrom
        ? { value: stored.emailFrom, source: "panel" }
        : { value: fallback.emailFrom || "", source: fallback.emailFromSource ?? (fallback.emailFrom ? "env" : "none") },
      corsAllowedOrigins: withDefault(stored.corsAllowedOrigins, fallback.corsAllowedOrigins),
      accessTokenTtlSeconds: withDefault(stored.accessTokenTtlSeconds, fallback.accessTokenTtlSeconds),
      refreshTokenTtlDays: withDefault(stored.refreshTokenTtlDays, fallback.refreshTokenTtlDays),
      passwordResetTtlMinutes: withDefault(stored.passwordResetTtlMinutes, fallback.passwordResetTtlMinutes),
      refreshReuseGraceSeconds: withDefault(stored.refreshReuseGraceSeconds, fallback.refreshReuseGraceSeconds),
      logLevel: withDefault(stored.logLevel, fallback.logLevel),
      unreadable: stored.unreadable,
    };
  };

  async function get() {
    if (cached && now() - cachedAt < ttlMs) return cached;
    try {
      cached = merge(await readStored(pool, jwtKey));
    } catch (error) {
      // A database hiccup must not stop mails, logins or lookups: keep the last values, or fall back to the .env.
      log?.warn?.({ err: error?.name }, "server settings could not be read");
      cached ??= merge({});
    }
    cachedAt = now();
    try {
      onChange?.(cached);
    } catch (error) {
      log?.warn?.({ err: error?.name }, "server settings could not be applied");
    }
    return cached;
  }

  return {
    get,
    invalidate() {
      cached = null;
      cachedAt = 0;
    },
    /** The TMDB lookup for the current key, or null without a key. */
    async tmdbLookup() {
      const { value } = (await get()).tmdbApiKey;
      if (!value) return null;
      if (value !== lookupKey) {
        lookup = createTmdbLookup({ apiKey: value });
        lookupKey = value;
      }
      return lookup;
    },
    /** The origins allowed to call the API from a browser (a Set, parsed again only when the list changes). */
    async corsOrigins() {
      const text = String((await get()).corsAllowedOrigins.value ?? "");
      if (text !== originsText) {
        originsText = text;
        originsSet = new Set(text.split(/[\s,]+/).filter(Boolean));
      }
      return originsSet;
    },
  };
}

/** What the browser may see: where each value comes from, the last four characters of a stored key, the sender. */
export async function publicView(pool, jwtKey, runtime) {
  const stored = await readStored(pool, jwtKey);
  const effective = await runtime.get();
  const hint = (value) => (value ? value.slice(-4) : null);
  const plain = (entry) => ({ source: entry.source, value: entry.value });
  return {
    tmdb: { source: effective.tmdbApiKey.source, hint: hint(stored.tmdbApiKey) },
    resend: { source: effective.resendApiKey.source, hint: hint(stored.resendApiKey) },
    emailFrom: { source: effective.emailFrom.source, value: effective.emailFrom.value },
    cors: plain(effective.corsAllowedOrigins),
    accessTokenTtlSeconds: plain(effective.accessTokenTtlSeconds),
    refreshTokenTtlDays: plain(effective.refreshTokenTtlDays),
    passwordResetTtlMinutes: plain(effective.passwordResetTtlMinutes),
    refreshReuseGraceSeconds: plain(effective.refreshReuseGraceSeconds),
    logLevel: plain(effective.logLevel),
    limits: Object.fromEntries(Object.entries(numberFields).map(([name, spec]) => [name, { min: spec.min, max: spec.max, unit: spec.unit }])),
    logLevels,
    unreadable: stored.unreadable,
  };
}

/**
 * input: { tmdbApiKey, resendApiKey, emailFrom, corsAllowedOrigins, accessTokenTtlSeconds, refreshTokenTtlDays,
 * passwordResetTtlMinutes, refreshReuseGraceSeconds, logLevel, clear: [any of these names] }.
 * A secret is only replaced when a value is given; "clear" removes the stored value so the .env applies again.
 */
export async function saveServerSettings(pool, jwtKey, input) {
  const clear = new Set(Array.isArray(input.clear) ? input.clear : []);
  const changes = {};
  const updates = {};
  for (const [name, spec] of Object.entries(secretFields)) {
    const value = String(input[name] ?? "").trim();
    if (value) {
      if (!spec.pattern.test(value)) return { error: `${spec.label}: ungültige Zeichen oder Länge.` };
      updates[spec.column] = encryptSecret(value, jwtKey);
      changes[name] = "changed";
    } else if (clear.has(name)) {
      updates[spec.column] = null;
      changes[name] = "cleared";
    }
  }
  const sender = input.emailFrom === undefined ? undefined : String(input.emailFrom).trim();
  if (sender) {
    if (!validSender(sender)) return { error: "Der Absender muss wie „name@domain.de“ oder „Name <name@domain.de>“ aussehen." };
    updates.email_from = sender;
    changes.emailFrom = sender;
  } else if (sender === "" || clear.has("emailFrom")) {
    updates.email_from = null;
    changes.emailFrom = "cleared";
  }
  for (const [name, spec] of Object.entries(numberFields)) {
    const raw = String(input[name] ?? "").trim();
    if (raw) {
      const value = /^\d{1,7}$/.test(raw) ? Number(raw) : NaN;
      if (!(value >= spec.min && value <= spec.max)) return { error: `${spec.label}: eine ganze Zahl von ${spec.min} bis ${spec.max} (${spec.unit}).` };
      updates[spec.column] = value;
      changes[name] = value;
    } else if (clear.has(name)) {
      updates[spec.column] = null;
      changes[name] = "cleared";
    }
  }
  const origins = String(input.corsAllowedOrigins ?? "").trim();
  if (origins) {
    const parsed = parseOrigins(origins);
    if (parsed.error) return { error: parsed.error };
    updates.cors_allowed_origins = parsed.origins.join(",");
    changes.corsAllowedOrigins = parsed.origins.join(",");
  } else if (clear.has("corsAllowedOrigins")) {
    updates.cors_allowed_origins = null;
    changes.corsAllowedOrigins = "cleared";
  }
  const level = String(input.logLevel ?? "").trim().toLowerCase();
  if (level) {
    if (!logLevels.includes(level)) return { error: `Log-Stufe: erlaubt sind ${logLevels.join(", ")}.` };
    updates.log_level = level;
    changes.logLevel = level;
  } else if (clear.has("logLevel")) {
    updates.log_level = null;
    changes.logLevel = "cleared";
  }
  const columns = Object.keys(updates);
  if (!columns.length) return { changes };
  await pool.query(
    `insert into server_settings (id, ${columns.join(", ")}, updated_at)
     values (1, ${columns.map((_, index) => `$${index + 1}`).join(", ")}, now())
     on conflict (id) do update set ${columns.map((column) => `${column} = excluded.${column}`).join(", ")}, updated_at = now()`,
    columns.map((column) => updates[column]),
  );
  return { changes };
}

const testTimeoutMs = 10_000;

/** Asks the service whether the key is accepted. Returns { ok, message }; never includes anything of the reply. */
export async function testKey(service, key, fetchImpl = fetch) {
  if (!key) return { ok: false, message: "Es ist kein Schlüssel eingetragen." };
  const asking = async (url, headers) => {
    try {
      return await fetchImpl(url, { headers: { accept: "application/json", ...headers }, redirect: "error", signal: AbortSignal.timeout(testTimeoutMs) });
    } catch {
      return null;
    }
  };
  if (service === "tmdb") {
    const bearer = key.startsWith("eyJ");
    const url = new URL("https://api.themoviedb.org/3/configuration");
    if (!bearer) url.searchParams.set("api_key", key);
    const response = await asking(url, bearer ? { authorization: `Bearer ${key}` } : {});
    if (!response) return { ok: false, message: "TMDB ist nicht erreichbar." };
    if (response.ok) return { ok: true, message: "TMDB akzeptiert den Schlüssel." };
    if (response.status === 401) return { ok: false, message: "TMDB lehnt den Schlüssel ab." };
    return { ok: false, message: `TMDB hat die Prüfung abgelehnt (HTTP ${response.status}).` };
  }
  if (service === "resend") {
    const response = await asking("https://api.resend.com/domains", { authorization: `Bearer ${key}` });
    if (!response) return { ok: false, message: "Resend ist nicht erreichbar." };
    if (response.ok) return { ok: true, message: "Resend akzeptiert den Schlüssel." };
    // Resend answers a wrongly formed key with 400, a missing or limited one with 401/403.
    if ([400, 401, 403].includes(response.status)) {
      const body = await response.json().catch(() => ({}));
      // A key limited to sending mails may not list domains, which still shows that it is valid.
      if (body?.name === "restricted_api_key") return { ok: true, message: "Resend akzeptiert den Schlüssel (nur zum Senden)." };
      return { ok: false, message: "Resend lehnt den Schlüssel ab." };
    }
    return { ok: false, message: `Resend hat die Prüfung abgelehnt (HTTP ${response.status}).` };
  }
  return { ok: false, message: "Unbekannter Dienst." };
}
