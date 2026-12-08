// Minimum Android app version. Old apps (2.6.029/030) cannot update themselves and have no place to show a message
// from the server, but they do send "User-Agent: StreamNet/<version> (Android ...)" and show the "error" text of a
// refused sign-in. So the sign-in and the token refresh of an app below the minimum are refused with a message that
// says how to update. A refused refresh (401/403) also ends the app's cloud session.

const versionPattern = /^\d{1,3}\.\d{1,3}\.\d{1,4}$/;
const agentPattern = /^StreamNet\/(\d{1,3})\.(\d{1,3})\.(\d{1,4})(?:[-+][\w.+-]*)?\s*\(Android/i;
const missingTable = (error) => error?.code === "42P01";

/**
 * The first app version that sends "StreamNet/<version> (Android)" on its sign-in and token refresh. Older apps
 * (including 2.6.029 and 2.6.030) send a browser User-Agent, so the server cannot tell their version and cannot block them.
 */
export const identifiesFromVersion = "2.6.052";

export const maxBlockMessageLength = 300;

/** Requests an outdated app is not allowed to make; everything else (sync, history) keeps working as before. */
export const blockedPaths = new Set(["/auth-login", "/auth-refresh", "/cloud-auth-email"]);

export function parseVersion(text) {
  const match = versionPattern.exec(String(text ?? "").trim());
  return match ? match[0].split(".").map(Number) : null;
}

/** The version of a StreamNet Android app from its User-Agent, or null for anything else (browser, web player). */
export function appVersionFromAgent(userAgent) {
  const match = agentPattern.exec(String(userAgent ?? "").trim());
  return match ? [Number(match[1]), Number(match[2]), Number(match[3])] : null;
}

export function compareVersions(left, right) {
  for (let index = 0; index < 3; index += 1) {
    if (left[index] !== right[index]) return left[index] < right[index] ? -1 : 1;
  }
  return 0;
}

export function defaultBlockMessage(version) {
  return `Diese App-Version (${version}) wird nicht mehr unterstützt. Bitte aktualisiere die App.`;
}

/** The refusal for this request, or null when the app may go on. policy: { minVersion: "2.6.031" | null, message }. */
export function blockFor(userAgent, policy) {
  const minimum = parseVersion(policy?.minVersion);
  const version = appVersionFromAgent(userAgent);
  if (!minimum || !version || compareVersions(version, minimum) >= 0) return null;
  // As the app writes it ("2.6.029"), not as numbers.
  const shown = agentPattern.exec(String(userAgent).trim()).slice(1, 4).join(".");
  return { error: String(policy.message || "").trim() || defaultBlockMessage(shown), code: "app_update_required", appVersion: shown };
}

export function validatePolicyInput(input) {
  const minVersion = String(input?.minVersion ?? "").trim();
  const message = String(input?.message ?? "").replace(/\r/g, "").trim();
  if (minVersion && !parseVersion(minVersion)) return { error: "Die Mindestversion muss wie „2.6.031“ aussehen." };
  if (message.length > maxBlockMessageLength) return { error: `Der Text darf höchstens ${maxBlockMessageLength} Zeichen haben.` };
  // eslint-disable-next-line no-control-regex
  if (/[\u0000-\u0008\u000b-\u001f\u007f]/.test(message)) return { error: "Der Text enthält unzulässige Zeichen." };
  return { minVersion: minVersion || null, message: message || null };
}

export async function readPolicy(pool) {
  try {
    const row = (await pool.query("select min_android_version, block_message from app_policy where id = 1")).rows[0];
    return { minVersion: row?.min_android_version || null, message: row?.block_message || null };
  } catch (error) {
    if (missingTable(error)) return { minVersion: null, message: null, missing: true };
    throw error;
  }
}

export async function savePolicy(pool, input) {
  await pool.query(
    `insert into app_policy (id, min_android_version, block_message, updated_at) values (1, $1, $2, now())
     on conflict (id) do update set min_android_version = excluded.min_android_version,
       block_message = excluded.block_message, updated_at = now()`,
    [input.minVersion, input.message],
  );
}

/** Cached for a short time so the sign-in does not read the table every time. A database error never blocks anyone. */
export function createAppPolicy({ pool, log = null, ttlMs = 15_000, now = Date.now }) {
  let cached = { minVersion: null, message: null };
  let cachedAt = 0;
  return {
    async get() {
      if (cachedAt && now() - cachedAt < ttlMs) return cached;
      try {
        cached = await readPolicy(pool);
      } catch (error) {
        log?.warn?.({ err: error?.name }, "app policy could not be read");
      }
      cachedAt = now();
      return cached;
    },
    invalidate() {
      cachedAt = 0;
    },
  };
}

/** Refuses the sign-in and token refresh of an app below the minimum version (HTTP 403 with a message and a code). */
export function registerAppVersionGate(app, appPolicy) {
  app.addHook("onRequest", async (request, reply) => {
    if (request.method !== "POST" || !blockedPaths.has(request.url.split("?")[0])) return;
    const block = blockFor(request.headers["user-agent"], await appPolicy.get());
    if (!block) return;
    request.backendFailureReason = "app_update_required";
    return reply.code(403).send(block);
  });
}

/**
 * How many Android devices (and accounts) the block would hit: those that reported a version from
 * [identifiesFromVersion] on and below the minimum, in the last 30 days. Older apps cannot be recognised.
 */
export async function affectedBy(pool, minVersion) {
  const minimum = parseVersion(minVersion);
  const first = parseVersion(identifiesFromVersion);
  if (!minimum) return { devices: 0, accounts: 0 };
  let rows;
  try {
    rows = (await pool.query(
      `select account_id, app_version from device_presence
        where platform = 'android' and app_version is not null and last_seen > now() - interval '30 days'`,
    )).rows;
  } catch (error) {
    if (missingTable(error)) return { devices: 0, accounts: 0 };
    throw error;
  }
  const accounts = new Set();
  let devices = 0;
  for (const row of rows) {
    const version = parseVersion(String(row.app_version).replace(/[-+].*$/, ""));
    if (version && compareVersions(version, first) >= 0 && compareVersions(version, minimum) < 0) {
      devices += 1;
      accounts.add(row.account_id);
    }
  }
  return { devices, accounts: accounts.size };
}
