import crypto from "node:crypto";
import { readFile } from "node:fs/promises";
import path from "node:path";
import os from "node:os";
import { presenceTimeoutSeconds } from "./presence.js";
import { SignJWT, jwtVerify } from "jose";
import { normalizeAdminUsername } from "./admin-username.js";
import { verifyScryptPassword } from "./passwords.js";
import { payloadMetrics, payloadUpdatedAtMillis } from "./snapshots.js";
import { recentlyWatched } from "./admin-watched.js";
import { deleteAccountData } from "./account-deletion.js";
import { registerCatalogConfigRoutes } from "./catalog-config.js";
import { registerMaintenanceRoutes } from "./admin-maintenance-routes.js";
import { registerIptvPanelRoutes } from "./admin-iptv-routes.js";
import { deleteProfileHistory, historyOrphans, mergeOrphanLists } from "./orphan-history.js";
import { orphanProfileData } from "./admin-snapshots.js";
import { registerServerSettingsRoutes } from "./admin-server-settings-routes.js";
import { createRuntimeSettings } from "./runtime-settings.js";
import { registerAppPolicyRoutes } from "./admin-app-policy-routes.js";
import { registerOutdatedMailRoutes } from "./admin-outdated-mail-routes.js";
import { registerResendWebhookAdminRoutes } from "./resend-webhook.js";
import { registerPasswordResetLogRoutes } from "./password-reset-log.js";
import { profileSettingGroups, normalizeAppSettings } from "./profile-settings-catalog.js";
import { appSettingDefaultsId, readAppSettingDefaults } from "./app-setting-defaults.js";
import { readSyncHealth } from "./sync-health.js";
import { readVersionStatus } from "./version-status.js";
import { supersededDefaultDays, supersededDeviceCondition } from "./cleanup-conditions.js";
import { parseCleanupDays } from "./db-cleanup.js";
import {
  applyAdminSnapshotMutation,
  adminGlobalInventory,
  applyAdminGlobalMutation,
  adminCatalogFingerprint,
  adminEditableDefaultCatalogs,
  prepareAdminGlobalMutation,
  resolveAdminCatalogTemplate,
  hydrateAdminStremioAddon,
  summarizeAdminPayload,
} from "./admin-snapshots.js";

const backendPackage = JSON.parse(
  await readFile(new URL("../package.json", import.meta.url), "utf8"),
);

const adminLoginAttempts = new Map();
const adminLoginWindowMs = 15 * 60_000;
const adminLoginMaxAttempts = 8;
const uuidPattern =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const mutationFailureReasons = new Map([
  ["Snapshot payload is invalid", "invalid_snapshot_payload"],
  ["Mutation request is invalid", "invalid_mutation_request"],
  ["profileId is invalid", "invalid_profile_id"],
  ["Unknown profile", "unknown_profile"],
  ["Addon data must be an object", "invalid_addon_data"],
  ["Addon data is too large", "addon_data_too_large"],
  ["Addon id is invalid", "invalid_addon_id"],
  ["Addon name is invalid", "invalid_addon_name"],
  ["Addon manifest URL is required", "addon_manifest_url_required"],
  ["Addon manifest fetch failed", "addon_manifest_fetch_failed"],
  ["Addon manifest is invalid", "invalid_addon_manifest"],
  ["Addon manifest is too large", "addon_manifest_too_large"],
  ["Addon manifest id is invalid", "invalid_addon_manifest_id"],
  ["Addon manifest name is invalid", "invalid_addon_manifest_name"],
  ["Addon manifest version is invalid", "invalid_addon_manifest_version"],
  ["Playlist data must be an object", "invalid_playlist_data"],
  ["Playlist data is too large", "playlist_data_too_large"],
  ["Playlist id is invalid", "invalid_playlist_id"],
  ["Playlist name is invalid", "invalid_playlist_name"],
  ["Playlist m3uUrl is required", "playlist_url_required"],
  ["Catalog id is invalid", "invalid_catalog_id"],
  ["Catalog title is invalid", "invalid_catalog_title"],
  ["Catalog enabled must be a boolean", "invalid_catalog_enabled"],
  ["Catalog data must be an object", "invalid_catalog_data"],
  ["Catalog source type is invalid", "invalid_catalog_source_type"],
  ["Catalog list URL is invalid", "invalid_catalog_list_url"],
  ["Catalog template is unavailable", "catalog_template_unavailable"],
  ["Xtream server URL is invalid", "invalid_xtream_host"],
  ["Xtream username and password are required", "invalid_xtream_credentials"],
  [
    "Selected playlist has no valid Xtream credentials",
    "missing_xtream_credentials",
  ],
  ["Playlist source type is invalid", "invalid_playlist_source_type"],
  [
    "Select StreamNet TV to edit its configuration",
    "invalid_streamnet_tv_target",
  ],
  [
    "StreamNet TV is not configured for this account",
    "streamnet_tv_not_configured",
  ],
  ["StreamNet TV host is already set", "streamnet_tv_host_unchanged"],
  ["StreamNet TV has no host override", "streamnet_tv_no_override"],
  ["rootKey is invalid", "invalid_profile_root"],
  ["field is invalid", "invalid_profile_field"],
  [
    "Profile field is not editable through this operation",
    "profile_field_not_editable",
  ],
  ["Field data is too large", "field_data_too_large"],
  ["Unsafe property name", "unsafe_property_name"],
  ["Payload data must be valid JSON", "invalid_payload_data"],
  ["Payload data is too large", "payload_data_too_large"],
  ["Payload must include at least one profile", "invalid_payload_profiles"],
  ["Cannot delete the only profile", "cannot_delete_last_profile"],
  ["No orphaned profile data", "no_orphan_profile_data"],
  ["Unsupported operation", "unsupported_operation"],
]);

function mutationFailureReason(error) {
  return mutationFailureReasons.get(error?.message) || "invalid_mutation_data";
}

function loginAttemptKey(request) {
  return request.ip || "unknown";
}

function isLoginBlocked(key, now = Date.now()) {
  const entry = adminLoginAttempts.get(key);
  if (!entry || now - entry.startedAt >= adminLoginWindowMs) {
    adminLoginAttempts.delete(key);
    return false;
  }
  return entry.count >= adminLoginMaxAttempts;
}

function recordLoginFailure(key, now = Date.now()) {
  const entry = adminLoginAttempts.get(key);
  if (!entry || now - entry.startedAt >= adminLoginWindowMs) {
    adminLoginAttempts.set(key, { count: 1, startedAt: now });
  } else {
    entry.count += 1;
  }
}

async function issueAdminToken(admin, jwtKey) {
  return new SignJWT({ email: admin.email_normalized, purpose: "admin" })
    .setProtectedHeader({ alg: "HS256" })
    .setSubject(admin.id)
    .setIssuedAt()
    .setExpirationTime("30m")
    .sign(jwtKey);
}

async function authenticatedAdmin(request, pool, jwtKey) {
  const value = request.headers.authorization;
  if (!value?.startsWith("Bearer ")) {
    const error = new Error("Missing admin token");
    error.statusCode = 401;
    throw error;
  }
  try {
    const { payload } = await jwtVerify(value.slice(7), jwtKey);
    if (payload.purpose !== "admin" || !payload.sub) {
      throw new Error("Invalid token purpose");
    }
    const result = await pool.query(
      `select id, email, email_normalized
         from admin_accounts
        where id = $1 and disabled_at is null`,
      [payload.sub],
    );
    if (!result.rows[0]) throw new Error("Unknown admin");
    return result.rows[0];
  } catch {
    const error = new Error("Invalid or expired admin token");
    error.statusCode = 401;
    throw error;
  }
}

const auditCategories = ["account", "global", "config", "maintenance"];

function parseLimit(value, fallback, maximum) {
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) && parsed > 0
    ? Math.min(parsed, maximum)
    : fallback;
}

function parseOffset(value) {
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) && parsed >= 0 ? parsed : 0;
}

function validAccountId(request, reply) {
  const accountId = String(request.params.accountId || "");
  if (!uuidPattern.test(accountId)) {
    reply.code(400).send({ error: "Invalid account id" });
    return null;
  }
  return accountId;
}

function cleanInstallId(value) {
  const installId = String(value || "").trim();
  if (!installId || installId.length > 200) return null;
  return installId;
}

function auditDetails(request) {
  const data =
    request.data && typeof request.data === "object" ? request.data : {};
  return {
    reason: String(request.reason || "").trim() || null,
    itemId: String(data.id || "").trim() || null,
    itemName: String(data.name || "").trim() || null,
    host:
      request.operation === "change_streamnet_host"
        ? String(data.host || "")
            .trim()
            .slice(0, 300) || null
        : null,
    rootKey: request.rootKey || null,
    field: request.field || null,
  };
}

function optionalAuditReason(value) {
  return (
    String(value || "")
      .trim()
      .slice(0, 500) || "Ohne Kommentar"
  );
}

function setAdminSecurityHeaders(reply) {
  reply
    .header("Cache-Control", "no-store")
    .header("X-Content-Type-Options", "nosniff")
    .header("X-Frame-Options", "DENY")
    .header("Referrer-Policy", "no-referrer")
    .header(
      "Content-Security-Policy",
      "default-src 'self'; img-src 'self' https:; style-src 'self'; script-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'",
    );
}

function globalState(rows, mutation) {
  const hostChange = mutation?.operation === "change_xtream_host";
  // Catalog actions only depend on the catalogs they touch, not on every account revision.
  const catalogChange = !hostChange && typeof mutation?.operation === "string" &&
    mutation.operation.includes("catalog");
  const state = catalogChange
    ? {
        mutation,
        accounts: rows.map((row) => ({
          id: row.account_id,
          hasSnapshot: Boolean(row.payload),
          catalogs: row.payload ? adminCatalogFingerprint(row.payload, mutation) : null,
        })),
      }
    : hostChange
    ? {
        mutation,
        accounts: rows.map((row) => ({
          id: row.account_id,
          hasSnapshot: Boolean(row.payload),
          profiles: [...new Set(
            (Array.isArray(row.payload?.profiles) ? row.payload.profiles : [])
              .map((profile) => String(profile?.id || "").trim())
              .filter(Boolean),
          )].sort().map((id) => {
            const playlists = row.payload.iptvByProfile?.[id]?.playlists;
            return {
              id,
              override: mutation.targetId === "streamnet_tv"
                ? row.payload.streamNetHostOverridesByProfile?.[id] ?? null
                : null,
              playlists: (Array.isArray(playlists) ? playlists : [])
                .filter((playlist) => playlist?.id === mutation.targetId)
                .map(({ expiresAtEpochSeconds, expirationCheckedAtMillis, ...playlist }) => playlist),
            };
          }),
        })),
      }
    : rows.map((row) => [
        row.account_id,
        // Content, not revision: any device sync push bumps the revision and made previews stale.
        row.payload ? adminGlobalInventory(row.payload) : null,
      ]);
  return crypto
    .createHash("sha256")
    .update(
      JSON.stringify(state, hostChange || catalogChange ? (_key, value) =>
        value && typeof value === "object" && !Array.isArray(value)
          ? Object.fromEntries(Object.keys(value).sort().map((key) => [key, value[key]]))
          : value : undefined),
    )
    .digest("hex");
}

// Entries the app itself provides: accounts whose snapshot lacks one of them have never synced it from a device.
const appOwnedEntries = { playlists: [["streamnet_tv", "StreamNet TV"]], addons: [["opensubtitles", "OpenSubtitles v3"]] };
const maxMissingAccounts = 300;

function globalSummary(rows, mutation) {
  const addons = new Map();
  const playlists = new Map();
  const catalogs = new Map();
  const present = { playlists: new Map(), addons: new Map() };
  let configurable = 0;
  const configurableRows = [];
  for (const row of rows) {
    if (!row.payload) continue;
    const inventory = adminGlobalInventory(row.payload);
    if (!inventory.profileCount) continue;
    configurable += 1;
    configurableRows.push(row);
    for (const [kind, items] of [["playlists", inventory.playlists], ["addons", inventory.addons]]) {
      for (const item of items) {
        const ids = present[kind].get(item.id) || new Set();
        ids.add(row.account_id);
        present[kind].set(item.id, ids);
      }
    }
    for (const [map, items] of [
      [addons, inventory.addons],
      [playlists, inventory.playlists],
      [catalogs, inventory.catalogs],
    ]) {
      for (const item of items) {
        const entry = map.get(item.id) || { ...item, accountCount: 0 };
        entry.accountCount += 1;
        map.set(item.id, entry);
      }
    }
  }
  const withGaps = (map, kind) => {
    for (const [id, name] of appOwnedEntries[kind]) {
      const entry = map.get(id) || { id, name, accountCount: 0 };
      entry.name = name;
      const have = present[kind].get(id) || new Set();
      entry.missingAccounts = configurableRows.filter((row) => !have.has(row.account_id))
        .map((row) => ({
          id: row.account_id,
          email: row.email ?? null,
          createdAt: row.created_at ?? null,
          lastDeviceSeenAt: row.last_device_seen_at ?? null,
          snapshotUpdatedAt: row.updated_at ?? null,
        }))
        // Accounts that never reported a device first, then the oldest contact.
        .sort((a, b) => Number(Boolean(a.lastDeviceSeenAt)) - Number(Boolean(b.lastDeviceSeenAt)) ||
          String(a.lastDeviceSeenAt ?? "").localeCompare(String(b.lastDeviceSeenAt ?? "")))
        .slice(0, maxMissingAccounts);
      map.set(id, entry);
    }
  };
  withGaps(playlists, "playlists");
  withGaps(addons, "addons");
  return {
    total: rows.length,
    configurable,
    skipped: rows.length - configurable,
    state: globalState(rows, mutation),
    addons: [...addons.values()].sort((a, b) => a.name.localeCompare(b.name)),
    playlists: [...playlists.values()].sort((a, b) =>
      a.name.localeCompare(b.name),
    ),
    catalogs: [...catalogs.values()].sort((a, b) =>
      a.name.localeCompare(b.name),
    ),
  };
}

const mdblistTitleCache = new Map();
const mdblistTitleTtlMs = 24 * 60 * 60_000;
const mdblistTitleFailureTtlMs = 10 * 60_000;
const mdblistSlugPattern = /^(?!\.+\/)[A-Za-z0-9_.-]{1,100}\/(?!\.+$)[A-Za-z0-9_.-]{1,100}$/;

function decodeHtmlText(value) {
  return value
    .replace(/&#(\d+);/g, (_m, code) => String.fromCodePoint(Number(code)))
    .replace(/&#x([0-9a-f]+);/gi, (_m, code) => String.fromCodePoint(parseInt(code, 16)))
    .replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&lt;/g, "<").replace(/&gt;/g, ">")
    .replace(/&amp;/g, "&");
}

/** Public name of a MDBList list, read from the page title. Null when it cannot be determined. */
async function mdblistListTitle(slug) {
  const cached = mdblistTitleCache.get(slug);
  if (cached && Date.now() - cached.at < (cached.title ? mdblistTitleTtlMs : mdblistTitleFailureTtlMs)) {
    return cached.title;
  }
  let title = null;
  try {
    const response = await fetch(`https://mdblist.com/lists/${slug}`, {
      headers: { "User-Agent": "Mozilla/5.0 (StreamNet admin)", Accept: "text/html" },
      signal: AbortSignal.timeout(6000),
    });
    if (response.ok) {
      const html = (await response.text()).slice(0, 262144);
      const match = /<title>([^<]{1,300})<\/title>/i.exec(html);
      title = match
        ? decodeHtmlText(match[1]).replace(/,?\s*a list by .*$/i, "").replace(/\s*-\s*mdblist\.com\s*$/i, "").trim() || null
        : null;
    }
  } catch {
    title = null;
  }
  mdblistTitleCache.set(slug, { title, at: Date.now() });
  return title;
}

export function registerAdminRoutes(app, { pool, jwtKey, publicDirectory, tmdbLookup = null, databaseUrl = "", publicBaseUrl = "", maintenanceOptions = {}, iptvPanel = null, iptvFetch = fetch, runtimeSettings = null, appPolicy = null }) {
  const runtime = runtimeSettings ?? createRuntimeSettings({ pool, jwtKey });
  const globalAccountsQuery = `select a.id as account_id, a.email, a.created_at, s.payload, s.revision, s.updated_at,
      (select max(d.last_seen) from device_presence d where d.account_id = a.id) as last_device_seen_at
    from accounts a left join account_sync_snapshots s on s.account_id = a.id
    order by a.id`;

  app.get("/admin-api/global", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    return {
      ...globalSummary((await pool.query(globalAccountsQuery)).rows),
      settingsCatalog: profileSettingGroups,
      appDefaults: await readAppSettingDefaults(pool),
    };
  });

  // Defaults for accounts created later: their first snapshot starts with these values (see /account-sync-push).
  app.put("/admin-api/global/app-defaults", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticatedAdmin(request, pool, jwtKey);
    let settings;
    try {
      settings = normalizeAppSettings(request.body?.settings ?? {}, { allowEmpty: true });
    } catch (error) {
      request.backendFailureReason = mutationFailureReason(error);
      return reply.code(400).send({ error: error.message });
    }
    const client = await pool.connect();
    try {
      await client.query("begin");
      await client.query(
        `insert into catalog_config (id, payload, revision, updated_at) values ($1, $2::jsonb, 1, now())
         on conflict (id) do update
           set payload = excluded.payload, revision = catalog_config.revision + 1, updated_at = now()`,
        [appSettingDefaultsId, JSON.stringify({ settings })],
      );
      await client.query(
        `insert into admin_audit_logs (
           id, admin_id, account_id, operation, profile_id, reason,
           details, revision_before, revision_after, request_ip, user_agent
         ) values ($1, $2, null, 'app_defaults_save', null, $3, $4::jsonb, 0, 0, $5, $6)`,
        [
          crypto.randomUUID(), admin.id, optionalAuditReason(request.body?.reason),
          JSON.stringify({ fields: Object.keys(settings) }), request.ip || null,
          String(request.headers["user-agent"] || "").slice(0, 500) || null,
        ],
      );
      await client.query("commit");
    } catch (error) {
      await client.query("rollback");
      throw error;
    } finally {
      client.release();
    }
    return { appDefaults: await readAppSettingDefaults(pool) };
  });

  app.get("/admin-api/global/mdblist-titles", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const slugs = [...new Set(String(request.query?.slugs || "").split(",").map((value) => value.trim()))]
      .filter((value) => mdblistSlugPattern.test(value))
      .slice(0, 60);
    const titles = {};
    // Few parallel requests: the admin must not hammer a public site.
    for (let index = 0; index < slugs.length; index += 5) {
      const batch = slugs.slice(index, index + 5);
      const resolved = await Promise.all(batch.map((slug) => mdblistListTitle(slug)));
      batch.forEach((slug, position) => { titles[slug] = resolved[position]; });
    }
    return { titles };
  });

  app.get("/admin-api/global/default-catalogs", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const rows = (await pool.query(globalAccountsQuery)).rows;
    const catalogs = new Map();
    for (const row of rows) {
      if (!row.payload) continue;
      // Count each account once per catalog and value, however many profiles carry it.
      const seen = new Set();
      for (const item of adminEditableDefaultCatalogs(row.payload)) {
        const entry = catalogs.get(item.id) || { id: item.id, title: item.title, kind: item.kind, sources: new Map(), extras: new Map() };
        catalogs.set(item.id, entry);
        for (const ref of item.extraRefs || []) {
          const token = `${item.id}|extra|${ref}`;
          if (!seen.has(token)) entry.extras.set(ref, (entry.extras.get(ref) || 0) + 1);
          seen.add(token);
        }
        for (const source of item.sources) {
          const slot = entry.sources.get(source.key) ||
            { key: source.key, label: source.label, variants: new Map() };
          entry.sources.set(source.key, slot);
          const token = `${item.id}|${source.key}|${source.value}`;
          const count = slot.variants.get(source.value) || 0;
          slot.variants.set(source.value, seen.has(token) ? count : count + 1);
          seen.add(token);
        }
      }
    }
    return {
      catalogs: [...catalogs.values()]
        .map(({ extras, ...entry }) => ({
          ...entry,
          extraRefs: [...extras].map(([ref, accounts]) => ({ ref, accounts })).sort((a, b) => b.accounts - a.accounts),
          sources: [...entry.sources.values()].map((slot) => ({
            ...slot,
            variants: [...slot.variants].map(([value, accounts]) => ({ value, accounts }))
              .sort((a, b) => b.accounts - a.accounts),
          })),
        }))
        .sort((a, b) => a.kind.localeCompare(b.kind) || a.title.localeCompare(b.title)),
    };
  });

  async function globalMutation(request, reply, preview) {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticatedAdmin(request, pool, jwtKey);
    if (
      !preview &&
      (request.body?.confirmation !== "ALLE ACCOUNTS" ||
        typeof request.body?.expectedState !== "string")
    ) {
      request.backendFailureReason = "invalid_global_confirmation";
      return reply
        .code(400)
        .send({ error: "Globale Bestätigung und Vorschau sind erforderlich." });
    }
    let mutation;
    try {
      const body = { ...request.body };
      if (body.operation === "add_addon" || body.operation === "edit_addon") {
        body.data = await hydrateAdminStremioAddon(body.data);
      }
      mutation = prepareAdminGlobalMutation(body);
    } catch (error) {
      request.backendFailureReason = mutationFailureReason(error);
      return reply.code(400).send({ error: error.message });
    }
    const client = await pool.connect();
    try {
      await client.query("begin");
      // Serialize with account deletion first, then with snapshot pushes.
      if (!preview) {
        await client.query("select id from accounts order by id for update");
        await client.query(
          "select account_id from account_sync_snapshots order by account_id for update",
        );
      }
      const rows = (await client.query(globalAccountsQuery)).rows;
      const summary = globalSummary(rows, mutation);
      if (!preview && summary.state !== request.body.expectedState) {
        await client.query("rollback");
        request.backendFailureReason = "global_revision_conflict";
        return reply
          .code(409)
          .send({
            error:
              "Accounts wurden zwischenzeitlich geändert. Bitte erneut eine Vorschau laden.",
          });
      }
      if (mutation.operation === "add_catalog" && mutation.data.templateId) {
        const input = mutation.data;
        const template = rows
          .filter((row) => row.payload)
          .map((row) =>
            resolveAdminCatalogTemplate(row.payload, input.templateId),
          )
          .find(
            (catalog) =>
              catalog &&
              (input.sourceType === "PREINSTALLED"
                ? catalog.isPreinstalled ||
                  String(catalog.sourceType).toUpperCase() === "PREINSTALLED"
                : String(catalog.sourceType).toUpperCase() ===
                  input.sourceType),
          );
        if (!template) {
          await client.query("rollback");
          request.backendFailureReason = "catalog_template_unavailable";
          return reply
            .code(400)
            .send({ error: "Catalog template is unavailable" });
        }
        mutation.data = {
          ...template,
          enabled: input.enabled,
          remoteManaged: true,
          ...(input.title
            ? {
                title: input.title,
                name: input.title,
                remoteTitle: input.title,
              }
            : {}),
        };
      }
      let changed = 0;
      const now = Date.now();
      const batchId = crypto.randomUUID();
      for (const row of rows) {
        if (!row.payload || !adminGlobalInventory(row.payload).profileCount)
          continue;
        let nextPayload;
        try {
          nextPayload = applyAdminGlobalMutation(row.payload, mutation, now);
        } catch (error) {
          await client.query("rollback");
          request.backendFailureReason = mutationFailureReason(error);
          return reply
            .code(400)
            .send({ error: `Account ${row.account_id}: ${error.message}` });
        }
        if (!nextPayload) continue;
        changed += 1;
        if (preview) continue;
        const revision = Number(row.revision);
        await client.query(
          `update account_sync_snapshots set payload = $2::jsonb, revision = $3,
            payload_updated_at = to_timestamp($4::double precision / 1000.0),
            source = 'admin', updated_at = now() where account_id = $1`,
          [
            row.account_id,
            JSON.stringify(nextPayload),
            revision + 1,
            payloadUpdatedAtMillis(nextPayload),
          ],
        );
        await client.query(
          `insert into admin_audit_logs (
            id, admin_id, account_id, operation, reason, details,
            revision_before, revision_after, request_ip, user_agent
          ) values ($1, $2, $3, $4, $5, $6::jsonb, $7, $8, $9, $10)`,
          [
            crypto.randomUUID(),
            admin.id,
            row.account_id,
            `global_${mutation.operation}`,
            optionalAuditReason(request.body.reason),
            JSON.stringify({
              batchId,
              targetId: mutation.targetId,
              itemId: mutation.data?.id || null,
              ...(mutation.data?.settings ? { settings: mutation.data.settings } : {}),
            }),
            revision,
            revision + 1,
            request.ip || null,
            String(request.headers["user-agent"] || "").slice(0, 500) || null,
          ],
        );
      }
      await client.query("commit");
      return {
        preview,
        accepted: !preview,
        state: summary.state,
        total: summary.total,
        configurable: summary.configurable,
        changed,
        unchanged: summary.configurable - changed,
        skipped: summary.skipped,
      };
    } catch (error) {
      await client.query("rollback");
      throw error;
    } finally {
      client.release();
    }
  }

  app.post("/admin-api/global/preview", (request, reply) =>
    globalMutation(request, reply, true),
  );
  app.patch("/admin-api/global/snapshot", (request, reply) =>
    globalMutation(request, reply, false),
  );

  registerCatalogConfigRoutes(app, {
    pool,
    authenticateAdmin: (request) => authenticatedAdmin(request, pool, jwtKey),
    listTitle: mdblistListTitle,
    tmdbLookup,
  });

  registerMaintenanceRoutes(app, {
    pool,
    authenticateAdmin: (request) => authenticatedAdmin(request, pool, jwtKey),
    databaseUrl,
    ...maintenanceOptions,
  });

  registerServerSettingsRoutes(app, { pool, jwtKey, runtime, authenticateAdmin: (request) => authenticatedAdmin(request, pool, jwtKey), fetchImpl: iptvFetch });
  registerAppPolicyRoutes(app, { pool, appPolicy, authenticateAdmin: (request) => authenticatedAdmin(request, pool, jwtKey) });
  registerOutdatedMailRoutes(app, { pool, runtime, fetchImpl: iptvFetch, baseUrl: publicBaseUrl, authenticateAdmin: (request) => authenticatedAdmin(request, pool, jwtKey) });
  registerPasswordResetLogRoutes(app, { pool, authenticateAdmin: (request) => authenticatedAdmin(request, pool, jwtKey) });
  registerResendWebhookAdminRoutes(app, { pool, jwtKey, runtime, fetchImpl: iptvFetch, baseUrl: publicBaseUrl, authenticateAdmin: (request) => authenticatedAdmin(request, pool, jwtKey) });
  registerIptvPanelRoutes(app, {
    pool,
    jwtKey,
    authenticateAdmin: (request) => authenticatedAdmin(request, pool, jwtKey),
    service: iptvPanel,
    fetchImpl: iptvFetch,
  });

  app.get("/admin", async (_request, reply) => {
    setAdminSecurityHeaders(reply);
    return reply
      .type("text/html; charset=utf-8")
      .send(await readFile(path.join(publicDirectory, "admin.html"), "utf8"));
  });

  app.get("/admin/admin.css", async (_request, reply) => {
    setAdminSecurityHeaders(reply);
    return reply
      .type("text/css; charset=utf-8")
      .send(await readFile(path.join(publicDirectory, "admin.css"), "utf8"));
  });

  app.get("/admin/admin.js", async (_request, reply) => {
    setAdminSecurityHeaders(reply);
    return reply
      .type("application/javascript; charset=utf-8")
      .send(await readFile(path.join(publicDirectory, "admin.js"), "utf8"));
  });

  app.post("/admin-api/login", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const username = normalizeAdminUsername(request.body?.username);
    const password = String(request.body?.password || "");
    const attemptKey = loginAttemptKey(request);
    if (isLoginBlocked(attemptKey)) {
      return reply.code(429).send({ error: "Too many sign-in attempts" });
    }
    if (!username || !password) {
      recordLoginFailure(attemptKey);
      return reply.code(401).send({ error: "Invalid admin credentials" });
    }
    const result = await pool.query(
      `select id, email, email_normalized, password_hash
         from admin_accounts
        where email_normalized = $1 and disabled_at is null`,
      [username],
    );
    const admin = result.rows[0];
    if (
      !admin ||
      !(await verifyScryptPassword(password, admin.password_hash))
    ) {
      recordLoginFailure(attemptKey);
      return reply.code(401).send({ error: "Invalid admin credentials" });
    }
    adminLoginAttempts.delete(attemptKey);
    await pool.query(
      "update admin_accounts set last_login_at = now() where id = $1",
      [admin.id],
    );
    return {
      access_token: await issueAdminToken(admin, jwtKey),
      token_type: "bearer",
      expires_in: 1800,
      admin: { id: admin.id, username: admin.email },
    };
  });

  app.get("/admin-api/device-activity", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const period = String(request.query?.days || "7");
    if (!["7", "14", "30", "all"].includes(period)) {
      return reply.code(400).send({ error: "days must be 7, 14, 30 or all" });
    }
    let days = Number(period);
    if (period === "all") {
      // From the first recorded day, at most a year back so the chart stays readable.
      const first = await pool.query(
        "select (now() at time zone 'UTC')::date - min(activity_date) + 1 as days from device_activity_daily",
      );
      days = Math.min(365, Math.max(1, Number(first.rows[0]?.days) || 1));
    }
    const mixParams = [days];
    const mixSql = (platform, deviceType) => `
      with latest as (
        select distinct on (activity.account_id, activity.install_id)
               activity.account_id, activity.install_id,
               ${platform} as platform, ${deviceType} as device_type
          from device_activity_daily activity
          left join device_presence presence
            on presence.account_id = activity.account_id and presence.install_id = activity.install_id
         where activity.activity_date >= (now() at time zone 'UTC')::date - ($1::int - 1)
         order by activity.account_id, activity.install_id, activity.activity_date desc
      )
      select platform, device_type, count(*)::int as devices
        from latest group by 1, 2 order by devices desc`;
    // Each device counts once for the whole period. Its type is the one stored with its newest activity (migration
    // 017), else the one in the device list; only devices that are in neither fall into the empty group ("Unbekannt").
    // Without the migration the device list is all there is.
    const mixQuery = pool
      .query(
        mixSql(
          "coalesce(activity.platform, presence.platform, '')",
          "coalesce(activity.device_type, presence.device_type, '')",
        ),
        mixParams,
      )
      .catch((error) => {
        if (error?.code !== "42703") throw error;
        return pool.query(mixSql("coalesce(presence.platform, '')", "coalesce(presence.device_type, '')"), mixParams);
      });
    const [result, mix] = await Promise.all([
      pool.query(
        `select to_char(day, 'YYYY-MM-DD') as date, count(activity.install_id)::int as devices
           from generate_series(
             (now() at time zone 'UTC')::date - ($1::int - 1),
             (now() at time zone 'UTC')::date, interval '1 day') as dates(day)
           left join device_activity_daily activity on activity.activity_date = dates.day::date
          group by day order by day`,
        [days],
      ),
      mixQuery,
    ]);
    return { timezone: "UTC", days: result.rows, mix: mix.rows };
  });

  app.get("/admin-api/info", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    return { version: backendPackage.version };
  });

  app.get("/admin-api/sync-health", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    return readSyncHealth(pool);
  });

  app.get("/admin-api/overview", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const queryStarted = performance.now();
    const [result, recentAccounts, recentAudits, migrations] =
      await Promise.all([
        pool.query(
          `select
         (select count(*)::int from accounts) as accounts,
         (select count(*)::int from account_sync_snapshots) as snapshots,
         (select count(*)::int from account_sessions where revoked_at is null and expires_at > now()) as active_sessions,
         (select count(*)::int from device_presence
           where last_seen >= now() - interval '${presenceTimeoutSeconds} seconds') as online_devices,
         (select count(*)::int from app_usage_events where created_at >= now() - interval '24 hours') as events_24h,
         (select count(*)::int from watch_history) as watch_history_items,
         (with snapshot_lists as (
            select snapshots.account_id, source.state_type, profiles.key as profile_id,
                   profiles.value as items
              from account_sync_snapshots snapshots
              cross join lateral (values
                ('watched_movies', snapshots.payload->'localWatchedMoviesByProfile'),
                ('watched_episodes', snapshots.payload->'localWatchedEpisodesByProfile')
              ) as source(state_type, by_profile)
              cross join lateral jsonb_each(
                case when jsonb_typeof(source.by_profile) = 'object'
                  then source.by_profile else '{}'::jsonb end
              ) profiles
          ), snapshot_marks as (
            select lists.account_id, lists.state_type,
                   coalesce(nullif(lists.profile_id, ''), 'default') || '|' ||
                   case when lists.state_type = 'watched_movies'
                     then ltrim(item.value, '0')
                     else ltrim(split_part(item.value, ':', 2), '0') || '|' ||
                       coalesce(nullif(ltrim(split_part(item.value, ':', 3), '0'), ''), '0') || '|' ||
                       coalesce(nullif(ltrim(split_part(item.value, ':', 4), '0'), ''), '0')
                   end as state_key
              from snapshot_lists lists
              cross join lateral jsonb_array_elements_text(
                case when jsonb_typeof(lists.items) = 'array'
                  then lists.items else '[]'::jsonb end
              ) item(value)
             where (lists.state_type = 'watched_movies'
                    and item.value ~ '^[0-9]+$' and item.value !~ '^0+$')
                or (lists.state_type = 'watched_episodes'
                    and item.value ~ '^show_tmdb:[0-9]+:[0-9]+:[0-9]+$'
                    and split_part(item.value, ':', 2) !~ '^0+$')
          ), watched_marks as (
            select account_id, state_type, state_key from snapshot_marks
            union
            select account_id, state_type, state_key from watch_state
             where state_type in ('watched_movies', 'watched_episodes')
               and payload->>'watched' is distinct from 'false'
          )
          select count(*)::int from watched_marks) as watch_state_items,
         (select coalesce(sum(case when jsonb_typeof(payload->'profiles') = 'array'
            then jsonb_array_length(payload->'profiles') else 0 end), 0)::int
            from account_sync_snapshots) as profiles,
         (select count(*)::int from accounts where created_at >= now() - interval '24 hours') as new_accounts_24h,
         (select count(*)::int from accounts where created_at >= now() - interval '7 days') as new_accounts_7d,
         (select count(*)::int from account_sync_snapshots where updated_at >= now() - interval '24 hours') as syncs_24h,
         pg_database_size(current_database())::bigint as database_bytes`,
        ),
        pool.query(
          "select id, email, created_at from accounts order by created_at desc, id desc limit 5",
        ),
        pool.query(`select audit.id, audit.operation, audit.reason, audit.created_at, audit.account_id,
                        accounts.email as account_email, admins.email as admin_email
                   from admin_audit_logs audit
                   left join accounts on accounts.id = audit.account_id
                   left join admin_accounts admins on admins.id = audit.admin_id
                  order by audit.created_at desc, audit.id desc limit 5`),
        pool.query(
          "select version from schema_migrations order by version desc limit 1",
        ),
      ]);
    const databaseQueryMs = performance.now() - queryStarted;
    const row = result.rows[0];
    const memory = process.memoryUsage();
    const cpu = process.cpuUsage();
    const uptime = process.uptime();
    return {
      ...Object.fromEntries(
        Object.entries(row).map(([key, value]) => [key, Number(value)]),
      ),
      system: {
        checked_at: new Date().toISOString(),
        uptime_seconds: Math.floor(uptime),
        database_connected: true,
        database_query_ms: Math.round(databaseQueryMs),
        memory_rss_bytes: memory.rss,
        heap_used_bytes: memory.heapUsed,
        heap_total_bytes: memory.heapTotal,
        host_memory_total_bytes: os.totalmem(),
        host_memory_free_bytes: os.freemem(),
        cpu_average_percent:
          Math.round(((cpu.user + cpu.system) / (uptime * 1e6)) * 1000) / 10,
        node_version: process.version,
        platform: `${process.platform} / ${process.arch}`,
        schema_version: migrations.rows[0]?.version ?? null,
      },
      versions: { backend: backendPackage.version },
      recent_accounts: recentAccounts.rows,
      recent_audits: recentAudits.rows,
    };
  });

  // The version dashboard and the version status card both ask for the published versions; a short cache keeps
  // one dashboard load from querying GitHub and the web player twice.
  let latestVersionsCache = null;
  function fetchLatestComponents(log) {
    if (latestVersionsCache && Date.now() - latestVersionsCache.at < 30_000) return latestVersionsCache.promise;
    const promise = requestLatestComponents(log);
    latestVersionsCache = { at: Date.now(), promise };
    return promise;
  }

  async function requestLatestComponents(log) {
    const sources = [
      ["web", "https://web.streamnet.live/api/version"],
      [
        "android",
        "https://api.github.com/repos/cyb3rgh05t/streamnet-debrid/releases/latest",
      ],
    ];
    const results = await Promise.allSettled(
      sources.map(async ([component, url]) => {
        const response = await fetch(url, {
          signal: AbortSignal.timeout(8000),
          redirect: "error",
          headers: { accept: "application/json" },
          cache: "no-store",
        });
        if (!response.ok)
          throw new Error(
            `${component === "web" ? "Webplayer" : "GitHub"} HTTP ${response.status}`,
          );
        const data = await response.json();
        const version = component === "android" ? data.tag_name : data.version;
        if (typeof version !== "string" || !/^\d+\.\d+\.\d+$/.test(version)) {
          throw new Error("Ungültige Versionsantwort");
        }
        if (
          component === "android" &&
          (data.draft ||
            data.prerelease ||
            !Array.isArray(data.assets) ||
            !data.assets.some(
              (asset) => asset.name === `StreamNet-Debrid-${version}.apk`,
            ) ||
            !Number.isFinite(Date.parse(data.published_at)))
        ) {
          throw new Error("Kein veröffentlichtes APK-Release gefunden");
        }
        return component === "web"
          ? {
              component,
              version,
              build: data.build == null ? null : String(data.build),
              source: "web.streamnet.live · Live-Abfrage",
            }
          : {
              component,
              version,
              published_at: data.published_at,
              source: "GitHub · Veröffentlichtes APK-Release",
            };
      }),
    );
    return results.map((result, index) => {
      if (result.status === "fulfilled") return result.value;
      log.warn(
        { err: result.reason, component: sources[index][0] },
        "Admin update check failed",
      );
      return { component: sources[index][0], error: result.reason.message };
    });
  }

  async function liveVersions(request, reply) {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const components = await fetchLatestComponents(request.log);
    return {
      checked_at: new Date().toISOString(),
      source: "Live-Webplayer und veröffentlichtes APK-Release",
      components: [
        {
          component: "backend",
          version: backendPackage.version,
          source: "Laufender Backend-Prozess",
        },
        ...components,
      ],
    };
  }
  app.get("/admin-api/versions", liveVersions);
  app.get("/admin-api/updates", liveVersions);

  app.get("/admin-api/version-status", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const components = await fetchLatestComponents(request.log);
    const latest = {};
    const lookupErrors = {};
    for (const component of components) {
      if (component.error) lookupErrors[component.component] = component.error;
      else latest[component.component] = component.version;
    }
    return { ...(await readVersionStatus(pool, latest)), lookupErrors };
  });

  // The numbers above the account list (independent of the search and the online filter). The two optional tables
  // belong to later migrations; without them their tiles simply show nothing.
  app.get("/admin-api/account-stats", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const optional = async (sql) => {
      try {
        return Number((await pool.query(sql)).rows[0].count);
      } catch (error) {
        if (error?.code === "42P01") return null;
        throw error;
      }
    };
    const [totals, pendingSignups, resets7d] = await Promise.all([
      pool.query(
        `select count(*)::int as total,
                count(*) filter (where a.created_at > now() - interval '24 hours')::int as new24h,
                count(*) filter (where a.created_at > now() - interval '7 days')::int as new7d,
                count(*) filter (where s.account_id is null)::int as never_synced,
                count(*) filter (where p.last_seen >= now() - interval '${presenceTimeoutSeconds} seconds')::int as online,
                count(*) filter (where greatest(s.updated_at, p.last_seen) > now() - interval '24 hours')::int as active24h,
                count(*) filter (where greatest(s.updated_at, p.last_seen) > now() - interval '7 days')::int as active7d
           from accounts a
           left join account_sync_snapshots s on s.account_id = a.id
           left join (select account_id, max(last_seen) as last_seen from device_presence group by account_id) p on p.account_id = a.id`,
      ),
      optional("select count(*)::int as count from pending_signups where expires_at > now()"),
      optional("select count(*)::int as count from password_reset_log where requested_at > now() - interval '7 days'"),
    ]);
    const row = totals.rows[0];
    return {
      total: row.total,
      new24h: row.new24h,
      new7d: row.new7d,
      neverSynced: row.never_synced,
      online: row.online,
      active24h: row.active24h,
      active7d: row.active7d,
      pendingSignups,
      passwordResets7d: resets7d,
    };
  });

  app.get("/admin-api/accounts", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const query = String(request.query?.q || "")
      .trim()
      .toLowerCase()
      .slice(0, 254);
    const onlineOnly = String(request.query?.online_only || "") === "1";
    const limit = parseLimit(request.query?.limit, 50, 100);
    const offset = parseOffset(request.query?.offset);
    const [accounts, count] = await Promise.all([
      pool.query(
        `select accounts.id, accounts.email, accounts.created_at, accounts.updated_at,
                snapshots.revision, snapshots.updated_at as snapshot_updated_at,
                case when jsonb_typeof(snapshots.payload->'profiles') = 'array'
                  then jsonb_array_length(snapshots.payload->'profiles') else 0 end as profile_count,
                online_devices.online_device_count
           from accounts
           left join account_sync_snapshots snapshots on snapshots.account_id = accounts.id
           left join lateral (
             select count(*)::int as online_device_count
               from device_presence
              where account_id = accounts.id
                and last_seen >= now() - interval '${presenceTimeoutSeconds} seconds'
           ) online_devices on true
          where ($1 = '' or accounts.email_normalized like '%' || $1 || '%')
            and ($4::boolean is false or online_devices.online_device_count > 0)
          order by accounts.created_at desc
          limit $2 offset $3`,
        [query, limit, offset, onlineOnly],
      ),
      pool.query(
        `select count(*)::int as total from accounts
          where ($1 = '' or email_normalized like '%' || $1 || '%')
            and ($2::boolean is false or exists (
              select 1 from device_presence
               where account_id = accounts.id
                 and last_seen >= now() - interval '${presenceTimeoutSeconds} seconds'
            ))`,
        [query, onlineOnly],
      ),
    ]);
    return {
      accounts: accounts.rows.map((row) => ({
        ...row,
        revision: row.revision === null ? null : Number(row.revision),
        profile_count: Number(row.profile_count),
        online_device_count: Number(row.online_device_count),
      })),
      total: Number(count.rows[0].total),
      limit,
      offset,
    };
  });

  app.get("/admin-api/accounts/:accountId", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const accountId = validAccountId(request, reply);
    if (!accountId) return;
    const [result, devicesResult, sessionsResult, webResult] = await Promise.all([
      pool.query(
        `select accounts.id, accounts.email, accounts.created_at, accounts.updated_at,
                snapshots.payload, snapshots.revision, snapshots.source,
                snapshots.payload_updated_at, snapshots.updated_at as snapshot_updated_at,
                (select count(*)::int from account_sessions where account_id = accounts.id and revoked_at is null and expires_at > now()) as active_sessions,
                (select count(*)::int from watch_history where account_id = accounts.id) as watch_history_items,
                (select count(*)::int from watch_state where account_id = accounts.id) as watch_state_items
           from accounts
           left join account_sync_snapshots snapshots on snapshots.account_id = accounts.id
          where accounts.id = $1`,
        [accountId],
      ),
      pool.query(
        `select install_id, profile_id, platform, device_type, app_version,
                app_version_code, distribution, event_name, last_seen,
                presence_supported,
                presence_supported and last_seen >= now() - interval '${presenceTimeoutSeconds} seconds' as online
           from (
             select install_id, profile_id, platform, device_type, app_version,
                    app_version_code, distribution, 'heartbeat' as event_name,
                    last_seen, true as presence_supported
               from device_presence where account_id = $1 and platform <> 'web'
             union all
             select legacy.*, false as presence_supported from (
             select distinct on (install_id)
                    install_id, profile_id, platform, device_type, app_version,
                    app_version_code, distribution, event_name, created_at as last_seen
               from app_usage_events
              where account_id = $1 and coalesce(install_id, '') <> '' and coalesce(platform, '') <> 'web'
                and not exists (select 1 from device_presence presence
                                 where presence.account_id = $1
                                   and presence.install_id = app_usage_events.install_id)
              order by install_id, created_at desc, id desc
             ) legacy
           ) latest_events
          order by online desc, last_seen desc
          limit 50`,
        [accountId],
      ),
      pool.query(
        `select id, created_at, expires_at, client_type, device_type, user_agent
           from account_sessions
          where account_id = $1 and revoked_at is null and expires_at > now()
          order by created_at desc
          limit 20`,
        [accountId],
      ),
      // The web player is summarised, not listed: a "device" there is a browser profile.
      pool.query(
        `select count(*)::int as profiles, max(last_seen) as last_seen,
                coalesce(bool_or(last_seen >= now() - interval '${presenceTimeoutSeconds} seconds'), false) as online
           from device_presence where account_id = $1 and platform = 'web'`,
        [accountId],
      ),
    ]);
    const account = result.rows[0];
    if (!account) return reply.code(404).send({ error: "Account not found" });
    const summary = summarizeAdminPayload(account.payload);
    // Profiles that only the watch_history table still knows come on top of the snapshot's own leftovers.
    const orphanProfiles = account.payload
      ? mergeOrphanLists(summary.orphanProfiles, await historyOrphans(pool, account.id, account.payload))
      : [];
    return {
      account: {
        id: account.id,
        email: account.email,
        created_at: account.created_at,
        updated_at: account.updated_at,
        active_sessions: Number(account.active_sessions),
        watch_history_items: Number(account.watch_history_items),
        watch_state_items: Number(account.watch_state_items),
        web: {
          profiles: Number(webResult.rows[0]?.profiles ?? 0),
          last_seen: webResult.rows[0]?.last_seen ?? null,
          online: webResult.rows[0]?.online === true,
        },
        devices: [
          ...devicesResult.rows.map((row) => ({
            kind: "app_event",
            removable: true,
            install_id: row.install_id,
            profile_id: row.profile_id,
            platform: row.platform,
            device_type: row.device_type,
            app_version: row.app_version,
            app_version_code: row.app_version_code,
            distribution: row.distribution,
            event_name: row.event_name,
            last_seen: row.last_seen,
            online: row.online === true,
            status_label: row.presence_supported
              ? row.online
                ? "Online"
                : "Offline"
              : "Kein Live-Status",
          })),
          ...sessionsResult.rows.map((row) => ({
            kind: "session",
            removable: true,
            install_id: row.id,
            profile_id: null,
            platform: row.client_type || "login",
            device_type: row.device_type || row.client_type || "web",
            app_version: null,
            app_version_code: null,
            distribution: "web-login",
            event_name: "active_session",
            status_label: "Login gültig",
            last_seen: row.created_at,
            expires_at: row.expires_at,
            user_agent: row.user_agent,
            online: false,
          })),
        ],
      },
      settingsCatalog: profileSettingGroups,
      snapshot: account.payload
        ? {
            revision: Number(account.revision),
            source: account.source,
            payload_updated_at: account.payload_updated_at,
            updated_at: account.snapshot_updated_at,
            ...payloadMetrics(account.payload),
            ...summary,
            orphanProfiles,
          }
        : null,
    };
  });

  // Watch history of one account for the admin: only the fields the list shows, newest first.
  app.get("/admin-api/accounts/:accountId/watch-history", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const accountId = validAccountId(request, reply);
    if (!accountId) return;
    const limit = Math.min(Math.max(Number.parseInt(request.query?.limit, 10) || 25, 1), 100);
    const offset = Math.max(Number.parseInt(request.query?.offset, 10) || 0, 0);
    const profileId = String(request.query?.profile_id || "").trim().slice(0, 200);
    const values = [accountId];
    let filter = "";
    if (profileId) {
      values.push(profileId);
      filter = " and profile_id = $2";
    }
    const [rows, count] = await Promise.all([
      pool.query(
        `select id, profile_id, media_type, show_tmdb_id, season, episode, updated_at, payload
           from watch_history
          where account_id = $1${filter}
          order by updated_at desc, id desc
          limit ${limit} offset ${offset}`,
        values,
      ),
      pool.query(
        `select count(*)::int as total from watch_history where account_id = $1${filter}`,
        values,
      ),
    ]);
    const text = (value) => (typeof value === "string" ? value.slice(0, 300) : null);
    const number = (value) => (Number.isFinite(Number(value)) && value !== null && value !== "" ? Number(value) : null);
    return {
      total: Number(count.rows[0]?.total || 0),
      limit,
      offset,
      items: rows.rows.map((row) => {
        const payload = row.payload && typeof row.payload === "object" ? row.payload : {};
        return {
          id: row.id,
          profile_id: row.profile_id,
          media_type: row.media_type,
          tmdb_id: row.show_tmdb_id,
          season: row.season,
          episode: row.episode,
          title: text(payload.title),
          episode_title: text(payload.episode_title),
          progress: number(payload.progress),
          position_seconds: number(payload.position_seconds),
          duration_seconds: number(payload.duration_seconds),
          poster_path: text(payload.poster_path),
          stream_title: text(payload.stream_title),
          updated_at: row.updated_at,
        };
      }),
    };
  });

  // Recently watched movies and series of one account (newest first), from the cloud snapshot's watched marks.
  // Titles and posters come from TMDB when the backend has a key; otherwise only ids and times are returned.
  app.get("/admin-api/accounts/:accountId/recently-watched", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const accountId = validAccountId(request, reply);
    if (!accountId) return;
    const limit = Math.min(Math.max(Number.parseInt(request.query?.limit, 10) || 20, 1), 50);
    const profileId = String(request.query?.profile_id || "").trim().slice(0, 200);
    const snapshot = await pool.query(
      "select payload from account_sync_snapshots where account_id = $1",
      [accountId],
    );
    const { movies, series } = recentlyWatched(snapshot.rows[0]?.payload, { profileId, limit });
    let details = new Map();
    // A function so the key can be changed in the admin panel without a restart.
    const lookup = typeof tmdbLookup === "function" ? await tmdbLookup() : tmdbLookup;
    if (lookup) {
      details = await lookup.lookupMany([
        ...movies.map((item) => ({ type: "movie", id: item.tmdb_id })),
        ...series.map((item) => ({ type: "tv", id: item.tmdb_id })),
      ]);
    }
    const withDetails = (type) => (item) => ({ ...item, ...(details.get(`${type}:${item.tmdb_id}`) ?? {}) });
    return {
      tmdb_available: Boolean(lookup),
      movies: movies.map(withDetails("movie")),
      series: series.map(withDetails("tv")),
    };
  });

  app.patch(
    "/admin-api/accounts/:accountId/snapshot",
    async (request, reply) => {
      reply.header("Cache-Control", "no-store");
      const admin = await authenticatedAdmin(request, pool, jwtKey);
      const accountId = validAccountId(request, reply);
      if (!accountId) return;
      const expectedRevision = request.body?.expectedRevision;
      const reason = optionalAuditReason(request.body?.reason);
      if (!Number.isSafeInteger(expectedRevision) || expectedRevision < 0) {
        request.backendFailureReason = "invalid_expected_revision";
        return reply.code(400).send({ error: "expectedRevision is required" });
      }

      const client = await pool.connect();
      try {
        await client.query("begin");
        const currentResult = await client.query(
          `select payload, revision from account_sync_snapshots
          where account_id = $1 for update`,
          [accountId],
        );
        const current = currentResult.rows[0];
        if (!current) {
          await client.query("rollback");
          return reply.code(404).send({ error: "Account snapshot not found" });
        }
        const revision = Number(current.revision);
        if (revision !== expectedRevision) {
          await client.query("rollback");
          return reply.code(409).send({
            accepted: false,
            reason: "revision_conflict",
            revision,
          });
        }

        let nextPayload;
        const mutationBody = { ...request.body };
        if (mutationBody.operation === "upsert_addon") {
          try {
            mutationBody.data = await hydrateAdminStremioAddon(
              mutationBody.data,
            );
          } catch (error) {
            await client.query("rollback");
            request.backendFailureReason = mutationFailureReason(error);
            return reply.code(400).send({ error: error.message });
          }
        }

        try {
          nextPayload = applyAdminSnapshotMutation(
            current.payload,
            mutationBody,
          );
        } catch (error) {
          await client.query("rollback");
          request.backendFailureReason = mutationFailureReason(error);
          return reply.code(400).send({ error: error.message });
        }
        const nextRevision = revision + 1;
        await client.query(
          `update account_sync_snapshots
            set payload = $2::jsonb, revision = $3,
                payload_updated_at = to_timestamp($4::double precision / 1000.0),
                source = 'admin', updated_at = now()
          where account_id = $1`,
          [
            accountId,
            JSON.stringify(nextPayload),
            nextRevision,
            payloadUpdatedAtMillis(nextPayload),
          ],
        );
        // A deleted profile takes its Continue Watching rows of the server table with it.
        let removedHistory = 0;
        if (mutationBody.operation === "delete_profile") {
          removedHistory = await deleteProfileHistory(client, accountId, [String(mutationBody.profileId || "")]);
        } else if (mutationBody.operation === "cleanup_orphan_profiles") {
          const gone = orphanProfileData(current.payload, { minAgeDays: mutationBody.minAgeDays ?? null }).map((orphan) => orphan.id);
          removedHistory = await deleteProfileHistory(client, accountId, gone);
        }
        const auditId = crypto.randomUUID();
        await client.query(
          `insert into admin_audit_logs (
           id, admin_id, account_id, operation, profile_id, reason,
           details, revision_before, revision_after, request_ip, user_agent
         ) values ($1, $2, $3, $4, $5, $6, $7::jsonb, $8, $9, $10, $11)`,
          [
            auditId,
            admin.id,
            accountId,
            mutationBody.operation,
            mutationBody.profileId,
            reason,
            JSON.stringify({ ...auditDetails(mutationBody), ...(removedHistory ? { removedHistory } : {}) }),
            revision,
            nextRevision,
            request.ip || null,
            String(request.headers["user-agent"] || "").slice(0, 500) || null,
          ],
        );
        await client.query("commit");
        return {
          accepted: true,
          revision: nextRevision,
          audit_id: auditId,
          summary: summarizeAdminPayload(nextPayload),
        };
      } catch (error) {
        await client.query("rollback");
        throw error;
      } finally {
        client.release();
      }
    },
  );

  // Continue Watching rows of profiles the account no longer has (the cloud snapshot is the list of profiles).
  app.post("/admin-api/accounts/:accountId/watch-history/remove-orphans", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticatedAdmin(request, pool, jwtKey);
    const accountId = validAccountId(request, reply);
    if (!accountId) return;
    const snapshot = await pool.query("select payload from account_sync_snapshots where account_id = $1", [accountId]);
    if (!snapshot.rows[0]) return reply.code(404).send({ error: "Account snapshot not found" });
    const orphans = await historyOrphans(pool, accountId, snapshot.rows[0].payload);
    const removed = await deleteProfileHistory(pool, accountId, orphans.map((orphan) => orphan.id));
    if (removed) {
      await logDeviceAction(admin, request, accountId, "remove_orphan_history", { profiles: orphans.length, rows: removed });
    }
    return { removed, profiles: orphans.length };
  });

  app.post(
    "/admin-api/accounts/:accountId/sessions/revoke-all",
    async (request, reply) => {
      reply.header("Cache-Control", "no-store");
      const admin = await authenticatedAdmin(request, pool, jwtKey);
      const accountId = validAccountId(request, reply);
      if (!accountId) return;
      const reason = optionalAuditReason(request.body?.reason);

      const client = await pool.connect();
      try {
        await client.query("begin");
        const accountResult = await client.query(
          "select id from accounts where id = $1 for update",
          [accountId],
        );
        if (!accountResult.rows[0]) {
          await client.query("rollback");
          return reply.code(404).send({ error: "Account not found" });
        }
        const revoked = await client.query(
          `update account_sessions set revoked_at = now()
            where account_id = $1 and revoked_at is null
          returning id`,
          [accountId],
        );
        const revisionResult = await client.query(
          "select revision from account_sync_snapshots where account_id = $1",
          [accountId],
        );
        const revision = Number(revisionResult.rows[0]?.revision || 0);
        const auditId = crypto.randomUUID();
        await client.query(
          `insert into admin_audit_logs (
           id, admin_id, account_id, operation, profile_id, reason,
           details, revision_before, revision_after, request_ip, user_agent
         ) values ($1, $2, $3, 'revoke_sessions', null, $4, $5::jsonb, $6, $6, $7, $8)`,
          [
            auditId,
            admin.id,
            accountId,
            reason,
            JSON.stringify({ revokedCount: revoked.rowCount }),
            revision,
            request.ip || null,
            String(request.headers["user-agent"] || "").slice(0, 500) || null,
          ],
        );
        await client.query("commit");
        return { accepted: true, revoked_count: revoked.rowCount };
      } catch (error) {
        await client.query("rollback");
        throw error;
      } finally {
        client.release();
      }
    },
  );

  async function revokeSingleAccountSession(request, reply) {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const accountId = validAccountId(request, reply);
    if (!accountId) return;
    const sessionId = String(request.params.sessionId || "").trim();
    if (!uuidPattern.test(sessionId)) {
      return reply.code(400).send({ error: "Invalid session id" });
    }
    const result = await pool.query(
      `update account_sessions
          set revoked_at = now()
        where account_id = $1 and id = $2 and revoked_at is null
        returning id`,
      [accountId, sessionId],
    );
    if (result.rowCount === 0) {
      return reply.code(404).send({ error: "Login session not found" });
    }
    return { accepted: true, revoked_count: result.rowCount };
  }

  app.post(
    "/admin-api/accounts/:accountId/sessions/:sessionId/revoke",
    revokeSingleAccountSession,
  );

  app.delete(
    "/admin-api/accounts/:accountId/sessions/:sessionId",
    revokeSingleAccountSession,
  );

  app.delete(
    "/admin-api/accounts/:accountId/devices/offline",
    async (request, reply) => {
      reply.header("Cache-Control", "no-store");
      const admin = await authenticatedAdmin(request, pool, jwtKey);
      const accountId = validAccountId(request, reply);
      if (!accountId) return;
      const result = await pool.query(
        `with offline_installs as (
           select install_id from device_presence
            where account_id = $1 and last_seen < now() - interval '${presenceTimeoutSeconds} seconds'
           union
           select distinct install_id from app_usage_events events
            where account_id = $1 and coalesce(install_id, '') <> ''
              and not exists (
                select 1 from device_presence presence
                 where presence.account_id = $1 and presence.install_id = events.install_id
                   and presence.last_seen >= now() - interval '${presenceTimeoutSeconds} seconds'
              )
         ), removed_presence as (
           delete from device_presence where account_id = $1
             and install_id in (select install_id from offline_installs)
           returning install_id
         ), removed_events as (
         delete from app_usage_events events
          using offline_installs
          where events.account_id = $1
            and events.install_id = offline_installs.install_id
          returning events.install_id
         )
         select (select count(*)::int from removed_events) as removed_events,
                (select count(*)::int from (
                  select install_id from removed_events union select install_id from removed_presence
                ) removed) as removed_devices`,
        [accountId],
      );
      await logDeviceAction(admin, request, accountId, "remove_offline_devices", {
        removedDevices: Number(result.rows[0].removed_devices),
        removedEvents: Number(result.rows[0].removed_events),
      });
      return { accepted: true, ...result.rows[0] };
    },
  );

  app.post(
    "/admin-api/accounts/:accountId/devices/cleanup",
    async (request, reply) => {
      reply.header("Cache-Control", "no-store");
      const admin = await authenticatedAdmin(request, pool, jwtKey);
      const accountId = validAccountId(request, reply);
      if (!accountId) return;
      // Only app-start events are cleaned up here. Logins are never revoked: a device keeps exactly one valid login,
      // so a "duplicate" cannot be told apart from a second real device.
      const eventsResult = await pool.query(
        `with ranked_events as (
           select id,
                  row_number() over (
                    partition by install_id
                    order by created_at desc, id desc
                  ) as rank
             from app_usage_events
            where account_id = $1 and coalesce(install_id, '') <> ''
         )
         delete from app_usage_events events
          using ranked_events
          where events.id = ranked_events.id
            and ranked_events.rank > 1`,
        [accountId],
      );
      await logDeviceAction(admin, request, accountId, "cleanup_device_events", { removedEvents: eventsResult.rowCount });
      return { accepted: true, removed_events: eventsResult.rowCount };
    },
  );

  // Removes the live-status entry of devices and their app-start events. A device that is still in use shows up again
  // on its next start, so this never logs anyone out and never touches profiles, history or logins.
  async function removeDevices(accountId, installIds) {
    const result = await pool.query(
      `with removed_presence as (
         delete from device_presence where account_id = $1 and install_id = any($2::text[]) returning install_id
       ), removed_events as (
         delete from app_usage_events
          where account_id = $1 and install_id = any($2::text[]) returning install_id
       )
       select (select count(*)::int from removed_events) as removed_events,
              (select count(*)::int from (
                select install_id from removed_events union select install_id from removed_presence
              ) removed) as removed_devices`,
      [accountId, installIds],
    );
    return result.rows[0];
  }

  // What the protocol keeps about a removal: kind and version of each device, never the full device id.
  const describeDevices = (rows) =>
    rows.map((row) => ({ id: String(row.install_id).slice(0, 8), platform: row.platform, deviceType: row.device_type, version: row.app_version }));

  async function logDeviceAction(admin, request, accountId, operation, details) {
    await pool.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, $3, $4, null, $5, $6::jsonb, 0, 0, $7, $8)`,
      [
        crypto.randomUUID(), admin.id, accountId, operation, optionalAuditReason(request.body?.reason),
        JSON.stringify(details), request.ip || null,
        String(request.headers["user-agent"] || "").slice(0, 500) || null,
      ],
    );
  }

  // Several devices at once (the selection in the device list).
  app.post("/admin-api/accounts/:accountId/devices/remove", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticatedAdmin(request, pool, jwtKey);
    const accountId = validAccountId(request, reply);
    if (!accountId) return;
    const given = Array.isArray(request.body?.install_ids) ? request.body.install_ids : [];
    const installIds = [...new Set(given.map(cleanInstallId).filter(Boolean))];
    if (!installIds.length) return reply.code(400).send({ error: "Bitte mindestens ein Gerät wählen." });
    if (installIds.length > 200) return reply.code(400).send({ error: "Höchstens 200 Geräte auf einmal." });
    const described = await pool.query(
      "select install_id, platform, device_type, app_version from device_presence where account_id = $1 and install_id = any($2::text[])",
      [accountId, installIds],
    );
    const removed = await removeDevices(accountId, installIds);
    await logDeviceAction(admin, request, accountId, "remove_devices", {
      devices: describeDevices(described.rows),
      removedDevices: Number(removed.removed_devices),
      removedEvents: Number(removed.removed_events),
    });
    return { accepted: true, ...removed };
  });

  // Devices that a newer one of the same kind has replaced (see cleanup-conditions.js). With dry_run only the list.
  app.post("/admin-api/accounts/:accountId/devices/superseded", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticatedAdmin(request, pool, jwtKey);
    const accountId = validAccountId(request, reply);
    if (!accountId) return;
    let days;
    try {
      days = parseCleanupDays(request.body?.days, supersededDefaultDays, "Tage");
    } catch (error) {
      return reply.code(400).send({ error: error.message });
    }
    const candidates = await pool.query(
      `select d.install_id, d.platform, d.device_type, d.app_version, d.last_seen
         from device_presence d
        where d.account_id = $1 and ${supersededDeviceCondition("d", "$2")}
        order by d.last_seen desc`,
      [accountId, days],
    );
    const devices = candidates.rows.map((row) => ({
      install_id: row.install_id, platform: row.platform, device_type: row.device_type, app_version: row.app_version, last_seen: row.last_seen,
    }));
    if (request.body?.dry_run === true) return { accepted: true, dry_run: true, days, devices };
    if (!devices.length) return { accepted: true, days, removed_devices: 0, removed_events: 0, devices: [] };
    const removed = await removeDevices(accountId, devices.map((device) => device.install_id));
    await logDeviceAction(admin, request, accountId, "remove_superseded_devices", {
      days,
      devices: describeDevices(candidates.rows),
      removedDevices: Number(removed.removed_devices),
      removedEvents: Number(removed.removed_events),
    });
    return { accepted: true, days, ...removed, devices };
  });

  app.delete(
    "/admin-api/accounts/:accountId/devices/:installId",
    async (request, reply) => {
      reply.header("Cache-Control", "no-store");
      const admin = await authenticatedAdmin(request, pool, jwtKey);
      const accountId = validAccountId(request, reply);
      if (!accountId) return;
      const installId = cleanInstallId(request.params.installId);
      if (!installId)
        return reply.code(400).send({ error: "Invalid device id" });
      const described = await pool.query(
        "select install_id, platform, device_type, app_version from device_presence where account_id = $1 and install_id = $2",
        [accountId, installId],
      );
      const removed = await removeDevices(accountId, [installId]);
      await logDeviceAction(admin, request, accountId, "remove_devices", {
        devices: described.rows.length ? describeDevices(described.rows) : [{ id: installId.slice(0, 8) }],
        removedDevices: Number(removed.removed_devices),
        removedEvents: Number(removed.removed_events),
      });
      return { accepted: true, ...removed };
    },
  );

  app.delete("/admin-api/accounts/:accountId", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticatedAdmin(request, pool, jwtKey);
    const accountId = validAccountId(request, reply);
    if (!accountId) return;
    const reason = optionalAuditReason(request.body?.reason);

    const client = await pool.connect();
    try {
      await client.query("begin");
      const accountResult = await client.query(
        "select id, email, email_normalized from accounts where id = $1 for update",
        [accountId],
      );
      const account = accountResult.rows[0];
      if (!account) {
        await client.query("rollback");
        return reply.code(404).send({ error: "Account not found" });
      }
      const revisionResult = await client.query(
        "select revision from account_sync_snapshots where account_id = $1",
        [accountId],
      );
      const revision = Number(revisionResult.rows[0]?.revision || 0);
      const auditId = crypto.randomUUID();
      await deleteAccountData(client, account);
      await client.query(
        `insert into admin_audit_logs (
           id, admin_id, account_id, operation, profile_id, reason,
           details, revision_before, revision_after, request_ip, user_agent
         ) values ($1, $2, $3, 'delete_account', null, $4, $5::jsonb, $6, $6, $7, $8)`,
        [
          auditId,
          admin.id,
          null,
          reason,
          JSON.stringify({ accountId, email: account.email }),
          revision,
          request.ip || null,
          String(request.headers["user-agent"] || "").slice(0, 500) || null,
        ],
      );
      await client.query("commit");
      return { accepted: true, audit_id: auditId };
    } catch (error) {
      await client.query("rollback");
      throw error;
    } finally {
      client.release();
    }
  });

  // The protocol, optionally narrowed to one account, a kind of entry and a search text. A global action writes one row
  // per account it reached (same batchId); those are folded into one entry that says how many accounts it touched.
  app.get("/admin-api/audits", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const limit = parseLimit(request.query?.limit, 50, 100);
    const offset = parseOffset(request.query?.offset);
    const accountId = String(request.query?.account_id || "").trim();
    const category = String(request.query?.category || "").trim();
    if (category && !auditCategories.includes(category)) return reply.code(400).send({ error: "Unbekannte Kategorie" });
    const search = String(request.query?.q || "").trim().slice(0, 100);
    const filter = `
      where ($1 = '' or audit.account_id::text = $1)
        and ($2 = '' or case $2
              when 'maintenance' then audit.operation like 'maintenance\\_%'
              when 'global' then audit.operation like 'global\\_%'
              when 'config' then (audit.operation like 'catalog\\_%' or audit.operation in ('app_defaults_save', 'set_app_settings'))
              else not (audit.operation like 'maintenance\\_%' or audit.operation like 'global\\_%' or audit.operation like 'catalog\\_%'
                        or audit.operation in ('app_defaults_save', 'set_app_settings'))
            end)
        and ($3 = '' or strpos(lower(coalesce(accounts.email, '') || ' ' || admins.email || ' ' || coalesce(audit.reason, '') || ' ' || audit.operation), lower($3)) > 0)`;
    const base = `
      select audit.id, audit.operation, audit.profile_id, audit.reason, audit.details,
             audit.revision_before, audit.revision_after, audit.created_at, audit.account_id,
             accounts.email as account_email, admins.email as admin_email,
             coalesce(audit.details->>'batchId', audit.id::text) as group_key
        from admin_audit_logs audit
        join admin_accounts admins on admins.id = audit.admin_id
        left join accounts on accounts.id = audit.account_id
        ${filter}`;
    const [result, count] = await Promise.all([
      pool.query(
        `with base as (${base}),
              grouped as (
                select distinct on (group_key) base.*, count(*) over (partition by group_key)::int as group_count
                  from base
                 order by group_key, created_at desc, id desc
              ),
              page as (
                select * from grouped order by created_at desc, id desc limit $4 offset $5
              )
         select audit.id, audit.operation, audit.profile_id, audit.reason,
                audit.details, audit.revision_before, audit.revision_after,
                audit.created_at, audit.account_id, audit.account_email,
                audit.admin_email, audit.group_count,
                profile.name as profile_name
           from page audit
           left join account_sync_snapshots snapshots on snapshots.account_id = audit.account_id
           left join lateral (
             select item->>'name' as name
               from jsonb_array_elements(
                 case when jsonb_typeof(snapshots.payload->'profiles') = 'array'
                      then snapshots.payload->'profiles' else '[]'::jsonb end
               ) item
              where item->>'id' = audit.profile_id
              limit 1
           ) profile on true
          order by audit.created_at desc, audit.id desc`,
        [accountId, category, search, limit, offset],
      ),
      pool.query(
        `with base as (${base}) select count(distinct group_key)::int as total from base`,
        [accountId, category, search],
      ),
    ]);
    return {
      audits: result.rows.map((row) => ({
        ...row,
        revision_before: Number(row.revision_before),
        revision_after: Number(row.revision_after),
        group_count: Number(row.group_count || 1),
      })),
      total: Number(count.rows[0].total),
      limit,
      offset,
    };
  });
  app.delete("/admin-api/audits", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticatedAdmin(request, pool, jwtKey);
    const result = await pool.query("delete from admin_audit_logs");
    return { accepted: true, deleted_count: result.rowCount };
  });
}
