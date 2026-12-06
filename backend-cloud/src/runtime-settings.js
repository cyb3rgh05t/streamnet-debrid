// Settings that can be changed in the admin panel instead of the .env file: the TMDB key, the Resend key (mail delivery)
// and the sender address of the mails. A value saved here wins over the .env variable; the secrets are encrypted at
// rest (src/secret-box.js), never returned to the browser and never part of an error message or the audit log.
import { createTmdbLookup } from "./tmdb-lookup.js";
import { decryptSecret, encryptSecret } from "./secret-box.js";

const secretFields = {
  tmdbApiKey: { column: "tmdb_api_key_enc", label: "TMDB-Schlüssel", pattern: /^[A-Za-z0-9._-]{8,2000}$/ },
  resendApiKey: { column: "resend_api_key_enc", label: "Resend-Schlüssel", pattern: /^[A-Za-z0-9._-]{8,300}$/ },
};

// "name@host" or "Name <name@host>"; no line breaks or quotes, so it cannot add mail headers.
const senderPattern = /^(?:[^<>\r\n"@]{1,100}<[^\s<>@"]+@[^\s<>@"]+\.[^\s<>@"]+>|[^\s<>@"]+@[^\s<>@"]+\.[^\s<>@"]+)$/;
export const validSender = (value) => value.length <= 200 && senderPattern.test(value);

const missingTable = (error) => error?.code === "42P01";

export async function readStored(pool, jwtKey) {
  let row;
  try {
    row = (await pool.query("select tmdb_api_key_enc, resend_api_key_enc, email_from from server_settings where id = 1")).rows[0];
  } catch (error) {
    if (!missingTable(error)) throw error;
  }
  const tmdbApiKey = decryptSecret(row?.tmdb_api_key_enc, jwtKey);
  const resendApiKey = decryptSecret(row?.resend_api_key_enc, jwtKey);
  return {
    tmdbApiKey,
    resendApiKey,
    emailFrom: row?.email_from || null,
    // Stored but not decryptable (JWT_SECRET changed): has to be entered again.
    unreadable: Boolean((row?.tmdb_api_key_enc && !tmdbApiKey) || (row?.resend_api_key_enc && !resendApiKey)),
  };
}

/**
 * fallback: what the .env says ({ tmdbApiKey, resendApiKey, emailFrom, emailFromSource: "env" | "default" }).
 */
export function createRuntimeSettings({ pool, jwtKey, fallback = {}, log = null, ttlMs = 30_000, now = Date.now }) {
  let cached = null;
  let cachedAt = 0;
  let lookup = null;
  let lookupKey = null;

  const merge = (stored) => {
    const pick = (own, env) => (own ? { value: own, source: "panel" } : env ? { value: env, source: "env" } : { value: "", source: "none" });
    return {
      tmdbApiKey: pick(stored.tmdbApiKey, fallback.tmdbApiKey),
      resendApiKey: pick(stored.resendApiKey, fallback.resendApiKey),
      emailFrom: stored.emailFrom
        ? { value: stored.emailFrom, source: "panel" }
        : { value: fallback.emailFrom || "", source: fallback.emailFromSource ?? (fallback.emailFrom ? "env" : "none") },
      unreadable: stored.unreadable,
    };
  };

  async function get() {
    if (cached && now() - cachedAt < ttlMs) return cached;
    try {
      cached = merge(await readStored(pool, jwtKey));
    } catch (error) {
      // A database hiccup must not stop mails or lookups: keep the last values, or fall back to the .env.
      log?.warn?.({ err: error?.name }, "server settings could not be read");
      cached ??= merge({});
    }
    cachedAt = now();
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
  };
}

/** What the browser may see: where each value comes from, the last four characters of a stored key, the sender. */
export async function publicView(pool, jwtKey, runtime) {
  const stored = await readStored(pool, jwtKey);
  const effective = await runtime.get();
  const hint = (value) => (value ? value.slice(-4) : null);
  return {
    tmdb: { source: effective.tmdbApiKey.source, hint: hint(stored.tmdbApiKey) },
    resend: { source: effective.resendApiKey.source, hint: hint(stored.resendApiKey) },
    emailFrom: { source: effective.emailFrom.source, value: effective.emailFrom.value },
    unreadable: stored.unreadable,
  };
}

/**
 * input: { tmdbApiKey, resendApiKey, emailFrom, clear: ["tmdbApiKey", "resendApiKey", "emailFrom"] }.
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
