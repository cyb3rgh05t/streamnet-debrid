// The Resend webhook: Resend tells the server what became of each mail (delivered, bounced, marked as spam ...).
// The admin panel creates and removes the webhook at Resend; POST /webhooks/resend receives the events. Every request
// is checked against the signing secret (Svix scheme: HMAC-SHA256 over "id.timestamp.body"), so nobody else can feed
// events in. The secret is stored encrypted and is never returned to the browser. Received events are kept until an admin
// clears them in the panel; nothing is removed automatically.
import crypto from "node:crypto";
import { decryptSecret, encryptSecret } from "./secret-box.js";

export const webhookPath = "/webhooks/resend";
export const subscribedEvents = [
  "email.sent",
  "email.delivered",
  "email.delivery_delayed",
  "email.bounced",
  "email.complained",
  "email.failed",
  "email.suppressed",
];
// What the panel lists as "needs a look".
export const problemEvents = ["email.bounced", "email.complained", "email.failed", "email.suppressed", "email.delivery_delayed"];

const toleranceSeconds = 300;
const requestTimeoutMs = 10_000;
const resendApi = "https://api.resend.com";

/** Checks the Svix headers of a webhook request against the signing secret ("whsec_" + base64). */
export function verifySignature({ secret, id, timestamp, signature, body, now = Date.now }) {
  if (!secret || !id || !timestamp || !signature) return false;
  const seconds = Number(timestamp);
  if (!Number.isFinite(seconds) || Math.abs(now() / 1000 - seconds) > toleranceSeconds) return false;
  const key = Buffer.from(String(secret).replace(/^whsec_/, ""), "base64");
  if (!key.length) return false;
  const expected = crypto.createHmac("sha256", key).update(`${id}.${timestamp}.${body}`).digest();
  return String(signature)
    .split(" ")
    .some((entry) => {
      const [version, value] = entry.split(",");
      if (version !== "v1" || !value) return false;
      const given = Buffer.from(value, "base64");
      return given.length === expected.length && crypto.timingSafeEqual(given, expected);
    });
}

const clip = (value, length) => (value === undefined || value === null ? null : String(value).slice(0, length));

function recipientOf(data) {
  const first = Array.isArray(data?.to) ? data.to[0] : data?.to;
  if (typeof first !== "string") return null;
  const address = /<([^<>]+)>/.exec(first)?.[1] ?? first;
  return address.trim().toLowerCase().slice(0, 254) || null;
}

/** The payload of an event, or null when it is not one we can store. */
export function parseEvent(body) {
  let payload;
  try {
    payload = JSON.parse(body);
  } catch {
    return null;
  }
  const type = payload?.type;
  if (typeof type !== "string" || !/^[a-z_]+\.[a-z_.]+$/.test(type) || type.length > 40) return null;
  const data = payload.data && typeof payload.data === "object" ? payload.data : {};
  const bounce = data.bounce && typeof data.bounce === "object" ? data.bounce : null;
  const reason =
    bounce?.message ?? data.failed?.reason ?? data.suppressed?.message ?? data.delayed?.message ?? data.reason ?? null;
  const kind = [bounce?.type, bounce?.subType].filter(Boolean).join("/");
  const occurred = new Date(payload.created_at ?? data.created_at ?? Date.now());
  return {
    type,
    emailId: clip(data.email_id, 100),
    recipient: recipientOf(data),
    subject: clip(data.subject, 200),
    detail: clip([kind, reason].filter(Boolean).join(": "), 400),
    occurredAt: Number.isNaN(occurred.getTime()) ? new Date() : occurred,
  };
}

const missingTable = (error) => error?.code === "42P01";

async function readWebhook(pool) {
  try {
    return (await pool.query("select webhook_id, signing_secret_enc, endpoint, events, created_at from resend_webhook where id = 1")).rows[0] ?? null;
  } catch (error) {
    if (missingTable(error)) return null;
    throw error;
  }
}

/** POST /webhooks/resend (no login: the signature is the proof). */
export function registerResendWebhookReceiver(app, { pool, jwtKey, now = Date.now }) {
  let cachedSecret = { value: null, at: 0 };
  const secret = async () => {
    if (now() - cachedSecret.at > 30_000) {
      const row = await readWebhook(pool);
      cachedSecret = { value: row ? decryptSecret(row.signing_secret_enc, jwtKey) : null, at: now() };
    }
    return cachedSecret.value;
  };

  app.register(async (scope) => {
    // The signature covers the exact bytes, so this route needs the body as text instead of parsed JSON.
    scope.addContentTypeParser("application/json", { parseAs: "string", bodyLimit: 256 * 1024 }, (request, body, done) => done(null, body));
    scope.post(webhookPath, async (request, reply) => {
      const body = typeof request.body === "string" ? request.body : "";
      const valid = verifySignature({
        secret: await secret(),
        id: request.headers["svix-id"],
        timestamp: request.headers["svix-timestamp"],
        signature: request.headers["svix-signature"],
        body,
        now,
      });
      if (!valid) return reply.code(401).send({ error: "invalid signature" });
      const event = parseEvent(body);
      if (!event) return reply.code(400).send({ error: "unsupported event" });
      await pool.query(
        `insert into mail_events (id, event_type, email_id, recipient, subject, detail, occurred_at)
         values ($1, $2, $3, $4, $5, $6, $7) on conflict (id) do nothing`,
        [String(request.headers["svix-id"]).slice(0, 100), event.type, event.emailId, event.recipient, event.subject, event.detail, event.occurredAt],
      );
      return { ok: true };
    });
  });
}

async function resendRequest(fetchImpl, apiKey, method, path, body) {
  try {
    const response = await fetchImpl(`${resendApi}${path}`, {
      method,
      headers: { Authorization: `Bearer ${apiKey}`, "Content-Type": "application/json", Accept: "application/json" },
      body: body ? JSON.stringify(body) : undefined,
      redirect: "error",
      signal: AbortSignal.timeout(requestTimeoutMs),
    });
    const json = await response.json().catch(() => ({}));
    return { status: response.status, ok: response.ok, json };
  } catch {
    return { status: 0, ok: false, json: {} };
  }
}

const resendProblem = (result, what) => {
  if (result.status === 0) return `Resend ist nicht erreichbar (${what}).`;
  if ([401, 403].includes(result.status)) return `Resend lehnt den Schlüssel ab (${what}). Der Schlüssel braucht volle Rechte, ein reiner Sende-Schlüssel genügt dafür nicht.`;
  const message = typeof result.json?.message === "string" ? `: ${result.json.message.slice(0, 200)}` : "";
  return `Resend hat die Anfrage abgelehnt (${what}, HTTP ${result.status})${message}`;
};

export function registerResendWebhookAdminRoutes(app, { pool, jwtKey, authenticateAdmin, runtime, baseUrl = "", fetchImpl = fetch }) {
  const endpoint = `${baseUrl}${webhookPath}`;
  const audit = (admin, request, operation, details) =>
    pool.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, null, $3, null, $4, $5::jsonb, 0, 0, $6, $7)`,
      [
        crypto.randomUUID(), admin.id, operation, "Resend-Webhook", JSON.stringify(details), request.ip || null,
        String(request.headers["user-agent"] || "").slice(0, 500) || null,
      ],
    );

  async function status() {
    const [{ resendApiKey }, row] = await Promise.all([runtime.get(), readWebhook(pool)]);
    const view = {
      endpoint,
      endpointUsable: endpoint.startsWith("https://"),
      resendConfigured: Boolean(resendApiKey.value),
      configured: Boolean(row),
      webhookId: row?.webhook_id ?? null,
      events: row?.events ?? subscribedEvents,
      createdAt: row?.created_at ?? null,
      counts: {},
      problems: [],
      lastEventAt: null,
      missing: false,
    };
    try {
      const counts = await pool.query(
        "select event_type, count(*)::int as count from mail_events where occurred_at > now() - interval '7 days' group by event_type",
      );
      for (const entry of counts.rows) view.counts[entry.event_type] = entry.count;
      view.problems = (
        await pool.query(
          `select event_type, recipient, subject, detail, occurred_at from mail_events
            where event_type = any($1::text[]) order by occurred_at desc limit 25`,
          [problemEvents],
        )
      ).rows.map((entry) => ({ type: entry.event_type, recipient: entry.recipient, subject: entry.subject, detail: entry.detail, at: entry.occurred_at }));
      view.lastEventAt = (await pool.query("select max(received_at) as at from mail_events")).rows[0]?.at ?? null;
    } catch (error) {
      if (!missingTable(error)) throw error;
      view.missing = true;
    }
    return view;
  }

  app.get("/admin-api/mail/webhook", async (request, reply) => {
    await authenticateAdmin(request);
    reply.header("Cache-Control", "no-store");
    return status();
  });

  app.post("/admin-api/mail/webhook/create", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    const { resendApiKey } = await runtime.get();
    if (!resendApiKey.value) return reply.code(400).send({ error: "Der Resend-Schlüssel fehlt (oben unter „Passwort-Mails“ eintragen)." });
    if (!endpoint.startsWith("https://")) {
      return reply.code(400).send({ error: `Resend ruft nur https-Adressen auf. PUBLIC_BASE_URL ist „${baseUrl || "leer"}“, nötig wäre eine https-Adresse, die aus dem Internet erreichbar ist.` });
    }
    const existing = await readWebhook(pool).catch((error) => {
      if (missingTable(error)) return undefined;
      throw error;
    });
    if (existing === undefined) return reply.code(400).send({ error: "Die Migration 026_resend_webhook.sql ist noch nicht gelaufen (npm run migrate)." });
    if (existing) return reply.code(409).send({ error: "Es gibt schon einen Webhook. Erst entfernen, dann neu anlegen." });
    const result = await resendRequest(fetchImpl, resendApiKey.value, "POST", "/webhooks", { endpoint, events: subscribedEvents });
    if (!result.ok || !result.json?.id || !result.json?.signing_secret) {
      return reply.code(502).send({ error: resendProblem(result, "Webhook anlegen") });
    }
    await pool.query(
      `insert into resend_webhook (id, webhook_id, signing_secret_enc, endpoint, events) values (1, $1, $2, $3, $4)
       on conflict (id) do update set webhook_id = excluded.webhook_id, signing_secret_enc = excluded.signing_secret_enc,
         endpoint = excluded.endpoint, events = excluded.events, created_at = now()`,
      [String(result.json.id), encryptSecret(String(result.json.signing_secret), jwtKey), endpoint, subscribedEvents],
    );
    await audit(admin, request, "catalog_resend_webhook_create", { endpoint, events: subscribedEvents.length });
    return status();
  });

  app.post("/admin-api/mail/webhook/check", async (request, reply) => {
    await authenticateAdmin(request);
    const { resendApiKey } = await runtime.get();
    const row = await readWebhook(pool);
    if (!row) return reply.code(400).send({ error: "Es ist kein Webhook eingerichtet." });
    if (!resendApiKey.value) return reply.code(400).send({ error: "Der Resend-Schlüssel fehlt." });
    const result = await resendRequest(fetchImpl, resendApiKey.value, "GET", `/webhooks/${encodeURIComponent(row.webhook_id)}`);
    if (result.status === 404) return { ok: false, message: "Resend kennt diesen Webhook nicht mehr (dort gelöscht?). Entfernen und neu anlegen." };
    if (!result.ok) return reply.code(502).send({ error: resendProblem(result, "Webhook prüfen") });
    const enabled = result.json?.status ? result.json.status === "enabled" : true;
    const sameEndpoint = result.json?.endpoint === row.endpoint;
    const message = !enabled
      ? "Der Webhook ist bei Resend ausgeschaltet."
      : !sameEndpoint
        ? "Bei Resend steht eine andere Adresse. Entfernen und neu anlegen."
        : "Der Webhook ist bei Resend eingeschaltet und zeigt auf diesen Server.";
    return { ok: enabled && sameEndpoint, message };
  });

  app.delete("/admin-api/mail/webhook/events", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    let removed;
    try {
      removed = (await pool.query("delete from mail_events")).rowCount;
    } catch (error) {
      if (missingTable(error)) return reply.code(400).send({ error: "Die Migration 026_resend_webhook.sql ist noch nicht gelaufen (npm run migrate)." });
      throw error;
    }
    await audit(admin, request, "catalog_resend_events_clear", { removed });
    return status();
  });

  app.delete("/admin-api/mail/webhook", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    const row = await readWebhook(pool);
    if (!row) return status();
    const localOnly = request.query?.local === "1";
    if (!localOnly) {
      const { resendApiKey } = await runtime.get();
      if (!resendApiKey.value) return reply.code(400).send({ error: "Der Resend-Schlüssel fehlt. Ohne ihn lässt sich der Webhook nur hier entfernen (nicht bei Resend)." });
      const result = await resendRequest(fetchImpl, resendApiKey.value, "DELETE", `/webhooks/${encodeURIComponent(row.webhook_id)}`);
      // Already gone at Resend is the same as removed.
      if (!result.ok && result.status !== 404) return reply.code(502).send({ error: resendProblem(result, "Webhook entfernen") });
    }
    await pool.query("delete from resend_webhook where id = 1");
    await audit(admin, request, "catalog_resend_webhook_delete", { localOnly });
    return status();
  });
}
