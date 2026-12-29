import Fastify, { LogController } from "fastify";
import { readFile } from "node:fs/promises";
import path from "node:path";
import { SignJWT, jwtVerify } from "jose";
import pg from "pg";
import { config } from "./config.js";
import {
  hashToken,
  hashScryptPassword,
  newRefreshToken,
  verifyScryptPassword,
} from "./passwords.js";
import { normalizeAndValidateEmail } from "./email.js";
import {
  dropRedundantLegacyCatalogs,
  mergePushPayloadByFieldTimestamps,
  changedTopLevelKeys,
  payloadMetrics,
  payloadsEquivalent,
  payloadUpdatedAtMillis,
} from "./snapshots.js";
import { backendLoggerOptions, registerRequestLogging } from "./logger.js";
import { deleteAccountData } from "./account-deletion.js";
import { isValidWatchHistoryIdentity } from "./watch-history.js";
import { registerAdminRoutes } from "./admin-routes.js";
import { createIptvPanelService } from "./iptv-panel.js";
import { rotateSession } from "./session-rotation.js";
import { createRuntimeSettings, logLevels } from "./runtime-settings.js";
import { createAppPolicy, registerAppVersionGate } from "./app-policy.js";
import { applyAppSettingValues } from "./admin-snapshots.js";
import { readAppSettingDefaults } from "./app-setting-defaults.js";
import { registerPresenceRoutes } from "./presence.js";
import { buildAccountSyncEvent, normalizeSourceDeviceId, syncEventKinds } from "./sync-events.js";
import { readMaintenanceSettings, startMaintenance } from "./maintenance.js";
import { passwordResetMail, verificationMail } from "./mail-templates.js";
import { registerResendWebhookReceiver } from "./resend-webhook.js";
import { markResetCompleted, recordReset } from "./password-reset-log.js";
import {
  confirmationHours,
  deletePendingSignup,
  findPendingSignup,
  registerConfirmationRoute,
  renewPendingSignup,
  savePendingSignup,
} from "./pending-signups.js";

const { Pool } = pg;
const pool = new Pool({ connectionString: config.databaseUrl });
const jwtKey = new TextEncoder().encode(config.jwtSecret);
const app = Fastify({
  logger: backendLoggerOptions(),
  logController: new LogController({ disableRequestLogging: true }),
  bodyLimit: 2 * 1024 * 1024,
});
registerRequestLogging(app);
const signupAttemptsByEmail = new Map();
const signupCooldownMs = 5 * 60_000;
const passwordResetAttemptsByEmail = new Map();
const passwordResetCooldownMs = 5 * 60_000;
const tvAuthTtlMs = 10 * 60_000;
const publicDirectory = path.join(process.cwd(), "public");
const deletionReceipts = new Map();

const defaultCorsOrigins = "https://web.streamnet.live,http://localhost:3000,http://localhost:3001";

app.addHook("onRequest", async (request, reply) => {
  const origin = request.headers.origin;
  if (origin && (await runtimeSettings.corsOrigins()).has(origin)) {
    reply.header("Access-Control-Allow-Origin", origin);
    reply.header("Vary", "Origin");
    reply.header("Access-Control-Allow-Credentials", "true");
    reply.header("Access-Control-Allow-Headers", "Content-Type, Authorization");
    reply.header(
      "Access-Control-Allow-Methods",
      "GET,POST,PUT,PATCH,DELETE,OPTIONS",
    );
  }
  if (request.method === "OPTIONS") return reply.code(204).send();
});

const appPolicy = createAppPolicy({ pool, log: app.log });
registerAppVersionGate(app, appPolicy);

const iptvPanel = createIptvPanelService({ pool, jwtKey, log: app.log });
const envSource = (name) => (process.env[name]?.trim() ? "env" : "default");
const runtimeSettings = createRuntimeSettings({
  pool,
  jwtKey,
  log: app.log,
  fallback: {
    tmdbApiKey: config.tmdbApiKey,
    resendApiKey: config.resendApiKey,
    emailFrom: config.emailFrom,
    emailFromSource: process.env.EMAIL_FROM?.trim() ? "env" : "default",
    corsAllowedOrigins: { value: process.env.CORS_ALLOWED_ORIGINS?.trim() || defaultCorsOrigins, source: envSource("CORS_ALLOWED_ORIGINS") },
    accessTokenTtlSeconds: { value: config.accessTokenTtlSeconds, source: envSource("ACCESS_TOKEN_TTL_SECONDS") },
    refreshTokenTtlDays: { value: config.refreshTokenTtlDays, source: envSource("REFRESH_TOKEN_TTL_DAYS") },
    passwordResetTtlMinutes: { value: config.passwordResetTtlMinutes, source: envSource("PASSWORD_RESET_TTL_MINUTES") },
    refreshReuseGraceSeconds: { value: config.refreshReuseGraceSeconds, source: "default" },
    logLevel: { value: process.env.LOG_LEVEL?.trim() || "info", source: envSource("LOG_LEVEL") },
  },
  // The log level of the panel applies within the next request after saving; the log targets let every level through.
  onChange: (settings) => {
    const level = settings.logLevel.value;
    if (logLevels.includes(level) && app.log.level !== level) app.log.level = level;
  },
});
registerAdminRoutes(app, {
  pool,
  jwtKey,
  iptvPanel,
  runtimeSettings,
  appPolicy,
  publicDirectory,
  databaseUrl: config.databaseUrl,
  publicBaseUrl: config.publicBaseUrl,
  tmdbLookup: () => runtimeSettings.tmdbLookup(),
});
registerPresenceRoutes(app, { pool, authenticatedAccount });
registerConfirmationRoute(app, { pool, hashToken });
registerResendWebhookReceiver(app, { pool, jwtKey });

function randomCode(length) {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const bytes = crypto.getRandomValues(new Uint8Array(length));
  return Array.from(bytes, (byte) => alphabet[byte % alphabet.length]).join("");
}

async function issueAccessToken(account, ttlSeconds) {
  return new SignJWT({ email: account.email_normalized, purpose: "access" })
    .setProtectedHeader({ alg: "HS256" })
    .setSubject(account.id)
    .setIssuedAt()
    .setExpirationTime(`${ttlSeconds}s`)
    .sign(jwtKey);
}

function sessionMetadata(request, defaults = {}) {
  const body =
    request?.body && typeof request.body === "object" ? request.body : {};
  return {
    clientType:
      String(body.client_type || defaults.clientType || "")
        .trim()
        .slice(0, 40) || null,
    deviceType:
      String(body.device_type || defaults.deviceType || "")
        .trim()
        .slice(0, 40) || null,
    requestIp:
      String(request?.ip || "")
        .trim()
        .slice(0, 80) || null,
    userAgent:
      String(request?.headers?.["user-agent"] || "")
        .trim()
        .slice(0, 500) || null,
  };
}

async function issueSession(account, request, defaults = {}) {
  const refreshToken = newRefreshToken();
  const { accessTokenTtlSeconds, refreshTokenTtlDays } = await runtimeSettings.get();
  const expiresAt = new Date(
    Date.now() + refreshTokenTtlDays.value * 86_400_000,
  );
  const metadata = sessionMetadata(request, defaults);
  await pool.query(
    `insert into account_sessions
       (account_id, refresh_token_hash, expires_at, client_type, device_type, request_ip, user_agent)
     values ($1, $2, $3, $4, $5, $6, $7)`,
    [
      account.id,
      hashToken(refreshToken),
      expiresAt,
      metadata.clientType,
      metadata.deviceType,
      metadata.requestIp,
      metadata.userAgent,
    ],
  );
  return {
    access_token: await issueAccessToken(account, accessTokenTtlSeconds.value),
    refresh_token: refreshToken,
    token_type: "bearer",
    expires_in: accessTokenTtlSeconds.value,
    user: { id: account.id, email: account.email },
  };
}

async function sendResendMail(settings, { to, subject, text, html }, what) {
  const response = await fetch("https://api.resend.com/emails", {
    method: "POST",
    headers: {
      Authorization: `Bearer ${settings.resendApiKey.value}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ from: settings.emailFrom.value, to: [to], subject, text, html }),
  });
  if (!response.ok) {
    const body = await response.text().catch(() => "");
    const error = new Error(`Resend rejected ${what} mail (${response.status})`);
    error.providerResponse = body.slice(0, 500);
    error.statusCode = 502;
    throw error;
  }
}

async function sendPasswordResetEmail(account, token) {
  // The panel value wins over the .env variable.
  const settings = await runtimeSettings.get();
  if (!settings.resendApiKey.value) {
    const error = new Error("Password reset mail delivery is not configured");
    error.statusCode = 503;
    throw error;
  }
  const resetUrl = `${config.publicBaseUrl}/?mode=recovery&token=${encodeURIComponent(token)}`;
  const mail = passwordResetMail({ resetUrl, minutes: settings.passwordResetTtlMinutes.value });
  await sendResendMail(settings, { to: account.email, ...mail }, "password reset");
}

async function sendVerificationEmail(settings, email, token) {
  const verifyUrl = `${config.publicBaseUrl}/verify-email?token=${encodeURIComponent(token)}`;
  await sendResendMail(settings, { to: email, ...verificationMail({ verifyUrl, hours: confirmationHours }) }, "confirmation");
}

// What the apps and the web player get when a sign-up (or a sign-in of an address that is still waiting for its
// link) needs the confirmation first. Old apps show `error` as it is, newer ones react to `code`.
const confirmationRequired = (emailSent, resent = false) => ({
  code: resent ? "email_not_verified" : "email_verification_required",
  email_sent: emailSent,
  error: resent
    ? emailSent
      ? "Please confirm your email address first. We sent you a new link. / Bitte bestätige zuerst deine E-Mail-Adresse. Wir haben dir einen neuen Link geschickt."
      : "Please confirm your email address first: use the link in the email we sent you (check the spam folder). / Bitte bestätige zuerst deine E-Mail-Adresse: Nutze den Link in der Mail, die wir dir geschickt haben (auch im Spam-Ordner nachsehen)."
    : "Almost done! We sent a confirmation link to your email address. Open it, then sign in. / Fast geschafft! Wir haben dir einen Bestätigungslink per E-Mail geschickt. Öffne ihn und melde dich danach an.",
});

/**
 * Creates an account from a sign-up. With mail delivery set up the account only comes into being when the link in the
 * confirmation mail is opened ("pending"); without it (or before migration 025) it is created right away.
 * Returns { kind: "exists" | "pending" | "created", account? }.
 */
async function signUpAccount(email, password) {
  const passwordHash = await hashScryptPassword(password);
  const settings = await runtimeSettings.get();
  if (settings.resendApiKey.value) {
    const existing = await pool.query("select 1 from accounts where email_normalized = $1", [email]);
    if (existing.rowCount) return { kind: "exists" };
    const token = newRefreshToken();
    const tokenHash = hashToken(token);
    if (await savePendingSignup(pool, { email, emailNormalized: email, passwordHash, tokenHash })) {
      try {
        await sendVerificationEmail(settings, email, token);
      } catch (error) {
        await deletePendingSignup(pool, tokenHash);
        throw error;
      }
      return { kind: "pending" };
    }
  }
  try {
    const result = await pool.query(
      `insert into accounts (email, email_normalized, password_hash, password_hash_scheme)
       values ($1, $2, $3, 'scrypt_v1')
       returning id, email, email_normalized`,
      [email, email, passwordHash],
    );
    return { kind: "created", account: result.rows[0] };
  } catch (error) {
    if (error?.code === "23505") return { kind: "exists" };
    throw error;
  }
}

/**
 * A sign-in with an address that has no account yet but a pending sign-up: with the right password the user gets a
 * new link (at most once a minute) and the answer says so. Null for everything else (then it is just a failed login).
 */
async function pendingSignInResponse(email, password) {
  const pending = await findPendingSignup(pool, email);
  if (!pending || !(await verifyScryptPassword(password, pending.password_hash))) return null;
  const settings = await runtimeSettings.get();
  let sent = false;
  if (settings.resendApiKey.value) {
    const token = newRefreshToken();
    if (await renewPendingSignup(pool, pending.id, hashToken(token))) {
      try {
        await sendVerificationEmail(settings, pending.email, token);
        sent = true;
      } catch (error) {
        app.log.warn({ err: error?.message }, "Confirmation mail could not be sent again");
      }
    }
  }
  return confirmationRequired(sent, true);
}

const sseClientsByAccount = new Map();

function broadcastAccountSyncRevision(
  accountId,
  revision,
  sourceDeviceId = null,
  kind = syncEventKinds.snapshot,
) {
  const clients = sseClientsByAccount.get(accountId);
  if (!clients || clients.size === 0) return;
  const eventPayload = JSON.stringify(
    buildAccountSyncEvent({ revision, sourceDeviceId, kind }),
  );
  const data = `data: ${eventPayload}\n\n`;
  for (const clientReply of clients) {
    try {
      clientReply.raw.write(data);
    } catch {
      // Socket write failure cleaned up by close handler
    }
  }
}

async function authenticatedAccount(request) {
  let value = request.headers.authorization;
  if (!value?.startsWith("Bearer ")) {
    const tokenQuery = request.query?.token;
    if (tokenQuery && typeof tokenQuery === "string") {
      value = `Bearer ${tokenQuery}`;
    } else {
      const error = new Error("Missing bearer token");
      error.statusCode = 401;
      throw error;
    }
  }
  try {
    const { payload } = await jwtVerify(value.slice(7), jwtKey);
    if (payload.purpose !== "access" || !payload.sub)
      throw new Error("Invalid token purpose");
    const result = await pool.query(
      "select id, email, email_normalized from accounts where id = $1",
      [payload.sub],
    );
    if (!result.rows[0]) throw new Error("Unknown account");
    return result.rows[0];
  } catch {
    const error = new Error("Invalid or expired bearer token");
    error.statusCode = 401;
    throw error;
  }
}

app.get("/health", async () => {
  await pool.query("select 1");
  return { ok: true };
});

function watchHistoryKey({
  profile_id: profileId,
  profileId: camelProfileId,
  media_type: mediaType,
  mediaType: camelMediaType,
  show_tmdb_id: showTmdbId,
  showTmdbId: camelShowTmdbId,
  season,
  episode,
}) {
  return [
    String(profileId ?? camelProfileId ?? "default"),
    String(mediaType ?? camelMediaType ?? ""),
    String(showTmdbId ?? camelShowTmdbId ?? ""),
    String(season ?? ""),
    String(episode ?? ""),
  ].join("|");
}

function watchHistoryPayload(row) {
  return {
    ...row.payload,
    id: row.id,
    user_id: row.payload.user_id,
    profile_id: row.profile_id,
    media_type: row.media_type,
    show_tmdb_id: row.show_tmdb_id,
    season: row.season,
    episode: row.episode,
    updated_at: row.updated_at,
  };
}

app.get("/watch-history", async (request) => {
  const account = await authenticatedAccount(request);
  const query = request.query || {};
  const values = [account.id];
  const filters = ["account_id = $1"];
  if (query.profile_id) {
    values.push(String(query.profile_id));
    filters.push(`profile_id = $${values.length}`);
  }
  if (query.show_tmdb_id) {
    values.push(Number(query.show_tmdb_id));
    filters.push(`show_tmdb_id = $${values.length}`);
  }
  if (query.media_type) {
    values.push(String(query.media_type));
    filters.push(`media_type = $${values.length}`);
  }
  if (query.season !== undefined && query.season !== "") {
    values.push(Number(query.season));
    filters.push(`season = $${values.length}`);
  }
  if (query.episode !== undefined && query.episode !== "") {
    values.push(Number(query.episode));
    filters.push(`episode = $${values.length}`);
  }
  const result = await pool.query(
    `select id, payload, profile_id, media_type, show_tmdb_id, season, episode, updated_at
       from watch_history
      where ${filters.join(" and ")}
      order by updated_at desc
      limit 500`,
    values,
  );
  return result.rows.map(watchHistoryPayload);
});

app.post("/watch-history", async (request, reply) => {
  const account = await authenticatedAccount(request);
  const body = request.body || {};
  const mediaType = String(body.media_type || "").trim();
  const showTmdbId = Number(body.show_tmdb_id);
  if (!isValidWatchHistoryIdentity(body))
    return reply
      .code(400)
      .send({ error: "media_type and show_tmdb_id are required" });
  const profileId = String(body.profile_id || "default");
  const historyKey = watchHistoryKey(body);
  const result = await pool.query(
    `insert into watch_history (
       account_id, history_key, profile_id, media_type, show_tmdb_id,
       season, episode, payload, updated_at
     ) values ($1, $2, $3, $4, $5, $6, $7, $8::jsonb, now())
     on conflict (account_id, history_key) do update set
       payload = excluded.payload,
       profile_id = excluded.profile_id,
       media_type = excluded.media_type,
       show_tmdb_id = excluded.show_tmdb_id,
       season = excluded.season,
       episode = excluded.episode,
       updated_at = now()
     returning id, payload, profile_id, media_type, show_tmdb_id, season, episode, updated_at`,
    [
      account.id,
      historyKey,
      profileId,
      mediaType,
      showTmdbId,
      body.season ?? null,
      body.episode ?? null,
      JSON.stringify(body),
    ],
  );
  const response = watchHistoryPayload(result.rows[0]);
  broadcastAccountSyncRevision(
    account.id,
    Date.now(),
    request.headers["x-source-device-id"],
    syncEventKinds.watchHistory,
  );
  return response;
});

app.delete("/watch-history", async (request, reply) => {
  const account = await authenticatedAccount(request);
  const query = request.query || {};
  const values = [account.id];
  const filters = ["account_id = $1"];
  for (const [name, expression] of [
    ["profile_id", "profile_id ="],
    ["media_type", "media_type ="],
    ["show_tmdb_id", "show_tmdb_id ="],
    ["season", "season ="],
    ["episode", "episode ="],
  ]) {
    if (query[name] === undefined || query[name] === "") continue;
    values.push(
      name === "show_tmdb_id" || name === "season" || name === "episode"
        ? Number(query[name])
        : String(query[name]),
    );
    filters.push(`${expression} $${values.length}`);
  }
  await pool.query(
    `delete from watch_history where ${filters.join(" and ")}`,
    values,
  );
  broadcastAccountSyncRevision(
    account.id,
    Date.now(),
    request.headers["x-source-device-id"],
    syncEventKinds.watchHistory,
  );
  return reply.code(204).send();
});

function stateQueryValue(value) {
  const raw = String(value ?? "");
  return raw.startsWith("eq.") ? raw.slice(3) : raw;
}

function watchStateKey(type, body) {
  if (type === "watched_movies") {
    return `${body.profile_id || "default"}|${body.tmdb_id}`;
  }
  if (type === "watched_episodes") {
    return `${body.profile_id || "default"}|${body.tmdb_id}|${body.season}|${body.episode}`;
  }
  return String(body.profile_id || "default");
}

function watchStateProfile(query) {
  return stateQueryValue(query.profile_id);
}

function watchStatePage(query) {
  const parsedLimit = Number.parseInt(String(query.limit ?? "1000"), 10);
  const parsedOffset = Number.parseInt(String(query.offset ?? "0"), 10);
  return {
    limit:
      Number.isFinite(parsedLimit) && parsedLimit > 0
        ? Math.min(parsedLimit, 1000)
        : 1000,
    offset:
      Number.isFinite(parsedOffset) && parsedOffset > 0 ? parsedOffset : 0,
  };
}

async function readWatchState(type, request) {
  const account = await authenticatedAccount(request);
  const query = request.query || {};
  const values = [account.id, type];
  const filters = ["account_id = $1", "state_type = $2"];
  const fields =
    type === "watched_movies"
      ? [
          ["profile_id", "profile_id"],
          ["tmdb_id", "(payload->>'tmdb_id')::integer"],
        ]
      : type === "watched_episodes"
        ? [
            ["profile_id", "profile_id"],
            ["tmdb_id", "(payload->>'tmdb_id')::integer"],
            ["season", "(payload->>'season')::integer"],
            ["episode", "(payload->>'episode')::integer"],
          ]
        : [["profile_id", "profile_id"]];
  for (const [queryName, column] of fields) {
    if (query[queryName] === undefined || query[queryName] === "") continue;
    values.push(
      Number.isNaN(Number(stateQueryValue(query[queryName])))
        ? stateQueryValue(query[queryName])
        : Number(stateQueryValue(query[queryName])),
    );
    filters.push(`${column} = $${values.length}`);
  }
  const page = watchStatePage(query);
  values.push(page.limit, page.offset);
  const result = await pool.query(
    `select payload from watch_state where ${filters.join(" and ")} order by updated_at desc, id desc limit $${values.length - 1} offset $${values.length}`,
    values,
  );
  return result.rows.map((row) => row.payload);
}

async function writeWatchState(type, request) {
  const account = await authenticatedAccount(request);
  const records = Array.isArray(request.body)
    ? request.body
    : [request.body || {}];
  for (const payload of records) {
    const profileId = String(payload.profile_id || "default");
    await pool.query(
      `insert into watch_state (account_id, state_type, state_key, profile_id, payload, updated_at)
       values ($1, $2, $3, $4, $5::jsonb, now())
       on conflict (account_id, state_type, state_key) do update set payload = excluded.payload, profile_id = excluded.profile_id, updated_at = now()`,
      [
        account.id,
        type,
        watchStateKey(type, payload),
        profileId,
        JSON.stringify(payload),
      ],
    );
  }
  return { accepted: true };
}

async function deleteWatchState(type, request, reply) {
  const account = await authenticatedAccount(request);
  const query = request.query || {};
  const values = [account.id, type];
  const filters = ["account_id = $1", "state_type = $2"];
  for (const [name, expression] of [
    ["profile_id", "profile_id"],
    ["tmdb_id", "(payload->>'tmdb_id')::integer"],
    ["season", "(payload->>'season')::integer"],
    ["episode", "(payload->>'episode')::integer"],
  ]) {
    if (query[name] === undefined || query[name] === "") continue;
    values.push(
      Number(stateQueryValue(query[name])) || stateQueryValue(query[name]),
    );
    filters.push(`${expression} = $${values.length}`);
  }
  await pool.query(
    `delete from watch_state where ${filters.join(" and ")}`,
    values,
  );
  return reply.code(204).send();
}

for (const [type, pathName] of [
  ["watched_movies", "watched-movies"],
  ["watched_episodes", "watched-episodes"],
  ["sync_state", "sync-state"],
]) {
  app.get(`/watch-state/${pathName}`, (request) =>
    readWatchState(type, request),
  );
  app.post(`/watch-state/${pathName}`, (request) =>
    writeWatchState(type, request),
  );
  app.delete(`/watch-state/${pathName}`, (request, reply) =>
    deleteWatchState(type, request, reply),
  );
}

app.post("/app-usage-event", async (request, reply) => {
  const body = request.body || {};
  const eventName = String(body.event_name || "").trim();
  const installId = String(body.install_id || "").trim();
  if (!eventName || !installId)
    return reply
      .code(400)
      .send({ error: "event_name and install_id are required" });
  const rawAccountId = String(body.user_id || "").trim();
  const accountId =
    /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(
      rawAccountId,
    )
      ? rawAccountId
      : "";
  await pool.query(
    `insert into app_usage_events
       (event_name, install_id, account_id, email, profile_id, platform, device_type, app_version, app_version_code, distribution, metadata)
     values ($1, $2, nullif($3, '')::uuid, nullif($4, ''), nullif($5, ''), nullif($6, ''), nullif($7, ''), nullif($8, ''), $9, nullif($10, ''), $11::jsonb)`,
    [
      eventName,
      installId,
      accountId,
      String(body.email || "").trim(),
      String(body.profile_id || "").trim(),
      String(body.platform || "").trim(),
      String(body.device_type || "").trim(),
      String(body.app_version || "").trim(),
      Number.isSafeInteger(body.app_version_code)
        ? body.app_version_code
        : null,
      String(body.distribution || "").trim(),
      JSON.stringify(
        body.metadata && typeof body.metadata === "object" ? body.metadata : {},
      ),
    ],
  );
  return reply.send({ ok: true });
});

const publicAssets = new Map([
  ["streamnet-logo.svg", "image/svg+xml"],
  ["streamnet-club-logo.svg", "image/svg+xml"],
  ["streamnet-app-logo.svg", "image/svg+xml"],
  ["streamnet-icon.svg", "image/svg+xml"],
  ["streamnet-cloud-logo.svg", "image/svg+xml"],
  ["streamnet-cloud-icon.svg", "image/svg+xml"],
  // Mail programs do not show SVG, so the mails use these PNG copies.
  ["streamnet-cloud-logo.png", "image/png"],
  ["streamnet-club-logo.png", "image/png"],
  // Logos of the other panels, shown on /panels.
  ["panel-nzbstreamer.svg", "image/svg+xml"],
  ["panel-komandorr.svg", "image/svg+xml"],
  ["streamnet-tv-logo.svg", "image/svg+xml"],
  ["streamnet-tv-icon.svg", "image/svg+xml"],
  ["inter-latin.woff2", "font/woff2"],
]);

app.get("/assets/:asset", async (request, reply) => {
  const asset = String(request.params.asset || "");
  if (!publicAssets.has(asset)) {
    return reply.code(404).send({ error: "Asset not found" });
  }
  const servedAsset =
    asset === "streamnet-logo.svg" ? "streamnet-club-logo.svg" : asset;
  return reply
    .type(publicAssets.get(asset))
    .send(await readFile(path.join(publicDirectory, "assets", servedAsset)));
});

app.get("/", async (request, reply) => {
  const page = await readFile(path.join(publicDirectory, "index.html"), "utf8");
  return reply.type("text/html; charset=utf-8").send(page);
});

app.get("/delete-account", async (_request, reply) => {
  const page = await readFile(
    path.join(publicDirectory, "delete-account.html"),
    "utf8",
  );
  return reply.type("text/html; charset=utf-8").send(page);
});

app.get("/privacy", async (_request, reply) =>
  reply
    .type("text/html; charset=utf-8")
    .send(await readFile(path.join(publicDirectory, "privacy.html"), "utf8")),
);

// Landing page with cards for the StreamNet, NZBStreamer and Komandorr panels.
for (const route of ["/panels", "/panels/"]) {
  app.get(route, async (_request, reply) =>
    reply
      .type("text/html; charset=utf-8")
      .send(await readFile(path.join(publicDirectory, "panels.html"), "utf8")),
  );
}

app.get("/discord/", async (_request, reply) =>
  reply
    .type("text/html; charset=utf-8")
    .send(
      await readFile(
        path.join(publicDirectory, "discord", "index.html"),
        "utf8",
      ),
    ),
);

app.get("/discord/callback", async (_request, reply) => {
  const page = await readFile(
    path.join(publicDirectory, "discord", "callback.html"),
    "utf8",
  );
  return reply.type("text/html; charset=utf-8").send(page);
});

app.get("/discord/callback.js", async (_request, reply) => {
  const script = await readFile(
    path.join(publicDirectory, "discord", "callback.js"),
    "utf8",
  );
  return reply.type("application/javascript; charset=utf-8").send(script);
});

app.post("/auth-login", async (request, reply) => {
  const email = String(request.body?.email || "")
    .trim()
    .toLowerCase();
  const password = String(request.body?.password || "");
  if (!email || !password)
    return reply.code(400).send({ error: "Email and password are required" });
  const result = await pool.query(
    "select id, email, email_normalized, password_hash, password_hash_scheme from accounts where email_normalized = $1",
    [email],
  );
  const account = result.rows[0];
  if (!account) {
    const waiting = await pendingSignInResponse(email, password);
    if (waiting) return reply.code(403).send(waiting);
  }
  if (
    !account?.password_hash ||
    !account.password_hash.startsWith("scrypt:") ||
    !(await verifyScryptPassword(password, account.password_hash))
  ) {
    return reply.code(401).send({ error: "Invalid email or password" });
  }
  return issueSession(account, request, { clientType: "web" });
});

app.post("/cloud-auth-reset", async (request, reply) => {
  const email = normalizeAndValidateEmail(request.body?.email);
  if (!email)
    return reply.code(400).send({ error: "Enter a valid email address" });

  const previousAttempt = passwordResetAttemptsByEmail.get(email) || 0;
  if (Date.now() - previousAttempt < passwordResetCooldownMs) {
    return reply
      .code(429)
      .send({ error: "Please wait before requesting another password reset" });
  }
  passwordResetAttemptsByEmail.set(email, Date.now());

  const result = await pool.query(
    "select id, email, email_normalized from accounts where email_normalized = $1",
    [email],
  );
  const account = result.rows[0];
  if (!account) {
    await recordReset(pool, { email, outcome: "unknown_account", log: app.log });
    return { account_exists: false, email_sent: false };
  }

  const token = newRefreshToken();
  const { passwordResetTtlMinutes } = await runtimeSettings.get();
  const issued = (
    await pool.query(
      `insert into password_reset_tokens (account_id, token_hash, expires_at)
       values ($1, $2, now() + ($3 * interval '1 minute'))
       returning id, expires_at`,
      [account.id, hashToken(token), passwordResetTtlMinutes.value],
    )
  ).rows[0];
  try {
    await sendPasswordResetEmail(account, token);
    await recordReset(pool, { accountId: account.id, email, outcome: "sent", tokenId: issued.id, expiresAt: issued.expires_at, log: app.log });
    return { account_exists: true, email_sent: true };
  } catch (error) {
    await pool.query(
      "delete from password_reset_tokens where token_hash = $1",
      [hashToken(token)],
    );
    await recordReset(pool, { accountId: account.id, email, outcome: "mail_failed", log: app.log });
    throw error;
  }
});

app.post("/auth-password-complete", async (request, reply) => {
  const token = String(request.body?.token || "").trim();
  const password = String(request.body?.password || "");
  if (!token || password.length < 6) {
    return reply
      .code(400)
      .send({ error: "Password must be at least 6 characters" });
  }

  const client = await pool.connect();
  try {
    await client.query("begin");
    const result = await client.query(
      `select password_reset_tokens.id as token_id, password_reset_tokens.account_id
         from password_reset_tokens
        where token_hash = $1 and used_at is null and expires_at > now()
        for update`,
      [hashToken(token)],
    );
    const reset = result.rows[0];
    if (!reset) {
      await client.query("rollback");
      return reply
        .code(400)
        .send({ error: "This password link is no longer valid" });
    }
    const claimed = await client.query(
      `update password_reset_tokens
          set used_at = now()
        where id = $1 and used_at is null and expires_at > now()
      returning id`,
      [reset.token_id],
    );
    if (!claimed.rowCount) {
      await client.query("rollback");
      return reply
        .code(400)
        .send({ error: "This password link is no longer valid" });
    }
    await client.query(
      `update accounts
          set password_hash = $1, password_hash_scheme = 'scrypt_v1', updated_at = now()
        where id = $2`,
      [await hashScryptPassword(password), reset.account_id],
    );
    await client.query(
      "update account_sessions set revoked_at = now() where account_id = $1 and revoked_at is null",
      [reset.account_id],
    );
    await client.query("commit");
    await markResetCompleted(pool, reset.token_id, app.log);
    return { ok: true };
  } catch (error) {
    await client.query("rollback");
    throw error;
  } finally {
    client.release();
  }
});

app.post("/cloud-auth-email", async (request, reply) => {
  const email = normalizeAndValidateEmail(request.body?.email);
  const password = String(request.body?.password || "");
  if (!email)
    return reply.code(400).send({ error: "Enter a valid email address" });
  if (password.length < 6) {
    return reply
      .code(400)
      .send({ error: "Password must be at least 6 characters" });
  }
  const now = Date.now();
  const previousAttempt = signupAttemptsByEmail.get(email) || 0;
  if (now - previousAttempt < signupCooldownMs) {
    return reply
      .code(429)
      .send({ error: "Please wait before creating this account again" });
  }
  signupAttemptsByEmail.set(email, now);
  const signUp = await signUpAccount(email, password);
  if (signUp.kind === "exists") {
    return reply
      .code(409)
      .send({ error: "Account already exists. Sign in instead." });
  }
  if (signUp.kind === "pending") {
    return reply.code(403).send(confirmationRequired(true));
  }
  return issueSession(signUp.account, request, { clientType: "web" });
});

app.post("/auth-refresh", async (request, reply) => {
  const refreshToken = String(request.body?.refresh_token || "");
  if (!refreshToken)
    return reply.code(400).send({ error: "refresh_token is required" });
  const client = await pool.connect();
  try {
    await client.query("begin");
    const { accessTokenTtlSeconds, refreshTokenTtlDays, refreshReuseGraceSeconds } = await runtimeSettings.get();
    const nextRefreshToken = newRefreshToken();
    const expiresAt = new Date(
      Date.now() + refreshTokenTtlDays.value * 86_400_000,
    );
    const rotation = await rotateSession(client, {
      tokenHash: hashToken(refreshToken),
      graceSeconds: refreshReuseGraceSeconds.value,
      insertSession: async (id, current) => {
        // The client type and device type of the login stay; only the request details are new.
        const metadata = sessionMetadata(request, {
          clientType: current.clientType,
          deviceType: current.deviceType,
        });
        await client.query(
          `insert into account_sessions
             (id, account_id, refresh_token_hash, expires_at, client_type, device_type, request_ip, user_agent)
           values ($1, $2, $3, $4, $5, $6, $7, $8)`,
          [
            id,
            current.accountId,
            hashToken(nextRefreshToken),
            expiresAt,
            metadata.clientType,
            metadata.deviceType,
            metadata.requestIp,
            metadata.userAgent,
          ],
        );
      },
    });
    if (rotation.rejected) {
      await client.query("rollback");
      // Why a login was refused is the first thing to know when someone is signed out unexpectedly.
      request.log.warn({ reason: rotation.rejected }, "Refresh token rejected");
      return reply.code(401).send({ error: "Invalid refresh token" });
    }
    if (rotation.reused) request.log.info("Refresh token reused within the grace period; the next login was issued");
    await client.query("commit");
    return {
      access_token: await issueAccessToken(rotation.account, accessTokenTtlSeconds.value),
      refresh_token: nextRefreshToken,
      token_type: "bearer",
      expires_in: accessTokenTtlSeconds.value,
      user: { id: rotation.account.id, email: rotation.account.email },
    };
  } catch (error) {
    await client.query("rollback");
    throw error;
  } finally {
    client.release();
  }
});

app.post("/account-delete-start", async (request, reply) => {
  const account = await authenticatedAccount(request);
  if (request.body?.confirmation !== "DELETE")
    return reply.code(400).send({ error: "Type DELETE to confirm" });

  const receiptToken = newRefreshToken();
  const jobId = newRefreshToken();
  const client = await pool.connect();
  try {
    await client.query("begin");
    await deleteAccountData(client, account);
    await client.query("commit");
    deletionReceipts.set(`${jobId}:${hashToken(receiptToken)}`, {
      status: "complete",
      expiresAt: Date.now() + 10 * 60_000,
    });
    return reply.send({ job_id: jobId, receipt_token: receiptToken });
  } catch (error) {
    await client.query("rollback");
    throw error;
  } finally {
    client.release();
  }
});

app.post("/account-delete-status", async (request, reply) => {
  const jobId = String(request.body?.job_id || "");
  const receiptToken = String(request.body?.receipt_token || "");
  const key = `${jobId}:${hashToken(receiptToken)}`;
  const receipt = deletionReceipts.get(key);
  if (!receipt || Date.now() > receipt.expiresAt) {
    deletionReceipts.delete(key);
    return reply.code(404).send({ error: "Deletion receipt not found" });
  }
  deletionReceipts.delete(key);
  return reply.send({ status: receipt.status });
});

app.post("/discord-auth-start", async (request, reply) => {
  const clientId = String(request.body?.client_id || "").trim();
  const challenge = String(request.body?.code_challenge || "").trim();
  if (
    !/^\d{17,20}$/.test(clientId) ||
    !/^[A-Za-z0-9_-]{43,128}$/.test(challenge)
  )
    return reply
      .code(400)
      .send({ error: "Invalid Discord authorization request" });
  const deviceCode = randomCode(48);
  await pool.query(
    `insert into discord_auth_sessions (device_code, client_id, code_challenge, expires_at)
     values ($1, $2, $3, now() + interval '10 minutes')`,
    [deviceCode, clientId, challenge],
  );
  const query = new URLSearchParams({
    session: deviceCode,
    challenge,
    client_id: clientId,
  });
  const verificationUrl = `${config.publicBaseUrl}/discord/?${query}`;
  return reply.send({
    device_code: deviceCode,
    verification_uri_complete: verificationUrl,
    expires_in: 600,
    interval: 3,
  });
});

app.post("/discord-auth-status", async (request, reply) => {
  const deviceCode = String(request.body?.device_code || "").trim();
  if (!/^[A-Za-z0-9_-]{48}$/.test(deviceCode))
    return reply.code(400).send({ error: "Invalid device_code" });
  const result = await pool.query(
    "select status, authorization_code, expires_at from discord_auth_sessions where device_code = $1",
    [deviceCode],
  );
  const session = result.rows[0];
  if (!session || Date.now() > Date.parse(session.expires_at)) {
    await pool.query(
      "delete from discord_auth_sessions where device_code = $1",
      [deviceCode],
    );
    return reply.send({ status: "expired" });
  }
  if (session.status === "approved" && session.authorization_code) {
    await pool.query(
      "delete from discord_auth_sessions where device_code = $1",
      [deviceCode],
    );
    return reply.send({ status: "approved", code: session.authorization_code });
  }
  return reply.send({ status: "pending" });
});

app.post("/discord-auth-callback", async (request, reply) => {
  const deviceCode = String(request.body?.device_code || "").trim();
  const code = String(request.body?.code || "").trim();
  if (!/^\w{48}$/.test(deviceCode) || !code || code.length > 2048)
    return reply.code(400).send({ error: "Invalid Discord pairing request" });
  const result = await pool.query(
    "update discord_auth_sessions set status = 'approved', authorization_code = $2, approved_at = now() where device_code = $1 and status = 'pending' and expires_at > now() returning device_code",
    [deviceCode, code],
  );
  if (!result.rows[0])
    return reply
      .code(400)
      .send({ error: "Invalid or expired pairing session" });
  return reply.send({ ok: true });
});

app.post("/tv-auth-start", async (_request, reply) => {
  const deviceCode = randomCode(32);
  const userCode = `${randomCode(4)}-${randomCode(4)}`;
  const expiresAt = new Date(Date.now() + tvAuthTtlMs);
  await pool.query(
    "insert into tv_device_auth_sessions (device_code, user_code, expires_at) values ($1, $2, $3)",
    [deviceCode, userCode, expiresAt],
  );
  const verificationUrl = `${config.publicBaseUrl}/?code=${encodeURIComponent(userCode)}`;
  return reply.send({
    device_code: deviceCode,
    user_code: userCode,
    verification_url: verificationUrl,
    verification_uri: verificationUrl,
    expires_in: Math.floor(tvAuthTtlMs / 1000),
    interval: 3,
  });
});

async function tvAuthStatus(request, reply) {
  const deviceCode = String(request.body?.device_code || "").trim();
  if (!deviceCode)
    return reply.code(400).send({ error: "device_code is required" });
  const consumed = await pool.query(
    `with approved as materialized (
       select device_code, access_token, refresh_token, user_email
         from tv_device_auth_sessions
        where device_code = $1 and status = 'approved' and access_token is not null and refresh_token is not null and expires_at > now()
          for update
     ), consumed as (
       update tv_device_auth_sessions as sessions
          set status = 'consumed', consumed_at = now(), access_token = null, refresh_token = null
         from approved
        where sessions.device_code = approved.device_code
        returning approved.access_token, approved.refresh_token, approved.user_email
     )
     select access_token, refresh_token, user_email from consumed`,
    [deviceCode],
  );
  const approvedSession = consumed.rows[0];
  if (approvedSession) {
    return reply.send({
      status: "approved",
      access_token: approvedSession.access_token,
      refresh_token: approvedSession.refresh_token,
      email: approvedSession.user_email,
    });
  }
  const result = await pool.query(
    "select status, expires_at from tv_device_auth_sessions where device_code = $1",
    [deviceCode],
  );
  const session = result.rows[0];
  if (!session || Date.now() > Date.parse(session.expires_at)) {
    if (session)
      await pool.query(
        "delete from tv_device_auth_sessions where device_code = $1",
        [deviceCode],
      );
    return reply.send({ status: "expired", message: "Code expired" });
  }
  return reply.send({ status: "pending" });
}

app.post("/tv-auth-status", tvAuthStatus);
app.post("/tv-auth-poll", tvAuthStatus);

async function completeTvAuth(request, reply) {
  const userCode = String(request.body?.code || "")
    .trim()
    .toUpperCase();
  const email = normalizeAndValidateEmail(request.body?.email);
  const password = String(request.body?.password || "");
  const intent = String(
    request.body?.intent || request.body?.action || "signin",
  )
    .trim()
    .toLowerCase();
  if (!userCode || !email || !password)
    return reply.code(400).send({ error: "Missing required fields" });
  const sessionResult = await pool.query(
    "select device_code, status, expires_at from tv_device_auth_sessions where user_code = $1",
    [userCode],
  );
  const pairing = sessionResult.rows[0];
  if (
    !pairing ||
    pairing.status !== "pending" ||
    Date.now() > Date.parse(pairing.expires_at)
  ) {
    return reply.code(400).send({ error: "Invalid or expired code" });
  }
  let account;
  if (intent === "signup") {
    if (password.length < 6)
      return reply
        .code(400)
        .send({ error: "Password must be at least 6 characters" });
    const signUp = await signUpAccount(email, password);
    if (signUp.kind === "exists")
      return reply
        .code(409)
        .send({ error: "Account already exists. Sign in instead." });
    // The code stays open; once the link is confirmed the user signs in with it (it is valid for ten minutes).
    if (signUp.kind === "pending")
      return reply.code(403).send(confirmationRequired(true));
    account = signUp.account;
  } else {
    const existing = await pool.query(
      "select id, email, email_normalized, password_hash, password_hash_scheme from accounts where email_normalized = $1",
      [email],
    );
    account = existing.rows[0];
    if (!account) {
      const waiting = await pendingSignInResponse(email, password);
      if (waiting) return reply.code(403).send(waiting);
    }
    if (
      !account?.password_hash ||
      !account.password_hash.startsWith("scrypt:") ||
      !(await verifyScryptPassword(password, account.password_hash))
    ) {
      return reply.code(401).send({ error: "Invalid email or password" });
    }
  }
  const tokens = await issueSession(account, request, {
    clientType: "tv_pairing",
    deviceType: "tv",
  });
  await pool.query(
    `update tv_device_auth_sessions
        set status = 'approved', approved_at = now(), account_id = $2, user_email = $3, access_token = $4, refresh_token = $5
      where device_code = $1 and status = 'pending'`,
    [
      pairing.device_code,
      account.id,
      account.email,
      tokens.access_token,
      tokens.refresh_token,
    ],
  );
  return reply.send({ ok: true });
}

app.post("/tv-auth-complete", completeTvAuth);
app.post("/tv-auth-web", completeTvAuth);

app.get("/account-sync-events", async (request, reply) => {
  const account = await authenticatedAccount(request);

  reply.raw.setHeader("Content-Type", "text/event-stream");
  reply.raw.setHeader("Cache-Control", "no-cache, no-transform");
  reply.raw.setHeader("Connection", "keep-alive");
  reply.raw.setHeader("X-Accel-Buffering", "no");

  const origin = request.headers.origin;
  if (origin && (await runtimeSettings.corsOrigins()).has(origin)) {
    reply.raw.setHeader("Access-Control-Allow-Origin", origin);
    reply.raw.setHeader("Access-Control-Allow-Credentials", "true");
  }

  reply.raw.write(": heartbeat\n\n");

  if (!sseClientsByAccount.has(account.id)) {
    sseClientsByAccount.set(account.id, new Set());
  }
  const clientSet = sseClientsByAccount.get(account.id);
  clientSet.add(reply);

  const heartbeatInterval = setInterval(() => {
    try {
      reply.raw.write(": heartbeat\n\n");
    } catch {
      clearInterval(heartbeatInterval);
    }
  }, 25_000);

  const cleanup = () => {
    clearInterval(heartbeatInterval);
    const set = sseClientsByAccount.get(account.id);
    if (set) {
      set.delete(reply);
      if (set.size === 0) sseClientsByAccount.delete(account.id);
    }
  };

  request.raw.on("close", cleanup);
  request.raw.on("end", cleanup);
  return reply;
});

// Cheap change check for clients that poll: the revision without downloading the snapshot.
app.get("/account-sync-revision", async (request) => {
  const account = await authenticatedAccount(request);
  const result = await pool.query(
    "select revision from account_sync_snapshots where account_id = $1",
    [account.id],
  );
  return { revision: Number(result.rows[0]?.revision || 0) };
});

app.route({
  method: ["GET", "POST"],
  url: "/account-sync-pull",
  handler: async (request) => {
    const account = await authenticatedAccount(request);
    const result = await pool.query(
      "select payload, revision, payload_updated_at, updated_at from account_sync_snapshots where account_id = $1",
      [account.id],
    );
    const snapshot = result.rows[0];
    if (!snapshot)
      return { payload: null, source: null, updatedAt: null, revision: 0 };
    const metrics = payloadMetrics(snapshot.payload);
    return {
      payload: snapshot.payload,
      source: "self_hosted",
      updatedAt: snapshot.updated_at,
      payloadUpdatedAt: snapshot.payload_updated_at,
      revision: Number(snapshot.revision),
      ...metrics,
    };
  },
});

// The first snapshot of an account starts with the admin's app-setting defaults. A setting the device has
// already changed itself (it carries a field timestamp) keeps the device's value. Never blocks a sync.
async function seedAppSettingDefaults(payload) {
  try {
    const { settings } = await readAppSettingDefaults(pool);
    if (Object.keys(settings).length) applyAppSettingValues(payload, settings, Date.now(), { skipStamped: true });
  } catch (error) {
    app.log.warn({ err: error }, "App setting defaults could not be applied to a new snapshot");
  }
}

// Measurement only (see scripts/sync-stats.js): never delays or fails a sync, and a missing table or column is ignored.
function recordSyncPush(request, accountId, outcome, changedKeys = null) {
  const bytes = Math.min(Number(request.headers["content-length"]) || 0, 2 ** 31 - 1);
  const deviceId = normalizeSourceDeviceId(request.body?.sourceDeviceId);
  pool
    .query(
      "insert into sync_push_log (account_id, outcome, payload_bytes, source_device_id, changed_keys) values ($1, $2, $3, $4, $5)",
      [accountId, outcome, bytes, deviceId, changedKeys?.length ? changedKeys.join(",") : null],
    )
    // Before migration 022 there is no changed_keys column: log the push without it.
    .catch((error) => {
      if (error?.code !== "42703") throw error;
      return pool.query(
        "insert into sync_push_log (account_id, outcome, payload_bytes, source_device_id) values ($1, $2, $3, $4)",
        [accountId, outcome, bytes, deviceId],
      );
    })
    .then(() => (Math.random() < 0.01
      ? pool.query("delete from sync_push_log where created_at < now() - interval '14 days'")
      : null))
    .catch((error) => {
      // 42P01/42703: migration 015/016 has not run yet. 23514: outcome not allowed before migration 016.
      if (!["42P01", "42703", "23514"].includes(error?.code)) app.log.warn({ err: error }, "Sync push could not be recorded");
    });
}

app.post("/account-sync-push", async (request, reply) => {
  const account = await authenticatedAccount(request);
  const payload = request.body?.payload;
  const expectedRevision = request.body?.expectedRevision;
  if (!payload || typeof payload !== "object" || Array.isArray(payload))
    return reply.code(400).send({ accepted: false, reason: "missing_payload" });
  if (
    expectedRevision !== undefined &&
    (!Number.isSafeInteger(expectedRevision) || expectedRevision < 0)
  )
    return reply
      .code(400)
      .send({ accepted: false, reason: "invalid_expected_revision" });
  const client = await pool.connect();
  try {
    await client.query("begin");
    const currentResult = await client.query(
      "select payload, revision from account_sync_snapshots where account_id = $1 for update",
      [account.id],
    );
    const current = currentResult.rows[0];
    const revision = Number(current?.revision || 0);
    if (expectedRevision !== undefined && expectedRevision !== revision) {
      await client.query("rollback");
      recordSyncPush(request, account.id, "conflict");
      return reply.code(409).send({
        accepted: false,
        reason: "revision_conflict",
        revision,
        current: current ? { payload: current.payload, revision } : null,
      });
    }
    if (!current) await seedAppSettingDefaults(payload);
    const storedPayload = mergePushPayloadByFieldTimestamps(
      payload,
      current?.payload,
      { keepMissingProfiles: expectedRevision === undefined },
    );
    dropRedundantLegacyCatalogs(storedPayload);
    // A push that changes nothing (the merged result equals what is stored) writes no new revision and wakes no
    // other device: that only made every device download the same snapshot again.
    if (current && payloadsEquivalent(storedPayload, current.payload)) {
      await client.query("rollback");
      recordSyncPush(request, account.id, "unchanged");
      return {
        accepted: true,
        unchanged: true,
        revision,
        ...payloadMetrics(current.payload),
      };
    }
    const nextRevision = revision + 1;
    await client.query(
      `insert into account_sync_snapshots (account_id, payload, revision, payload_updated_at, source)
       values ($1, $2::jsonb, $3, to_timestamp($4::double precision / 1000.0), 'self_hosted')
       on conflict (account_id) do update set payload = excluded.payload, revision = excluded.revision, payload_updated_at = excluded.payload_updated_at, source = excluded.source, updated_at = now()`,
      [
        account.id,
        JSON.stringify(storedPayload),
        nextRevision,
        payloadUpdatedAtMillis(storedPayload),
      ],
    );
    await client.query("commit");
    recordSyncPush(request, account.id, "accepted", changedTopLevelKeys(current?.payload, storedPayload));
    broadcastAccountSyncRevision(
      account.id,
      nextRevision,
      request.body?.sourceDeviceId,
    );
    return {
      accepted: true,
      revision: nextRevision,
      ...payloadMetrics(storedPayload),
    };
  } catch (error) {
    await client.query("rollback");
    throw error;
  } finally {
    client.release();
  }
});

let stopMaintenance = () => {};
app.addHook("onClose", async () => {
  stopMaintenance();
  iptvPanel.stop();
  await pool.end();
});
app.listen({ host: "0.0.0.0", port: config.port })
  .then(async () => {
    // The switch saved in the admin panel wins over MAINTENANCE_ENABLED.
    const saved = await readMaintenanceSettings(pool);
    stopMaintenance = startMaintenance(pool, app.log, { enabled: saved.enabled ?? config.maintenanceEnabled, steps: saved.steps });
    iptvPanel.start();
  })
  .catch((error) => {
    app.log.error(error);
    process.exit(1);
  });
