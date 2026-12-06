// Admin routes for the IPTV panel connection (settings, test, live numbers). The secrets are write-only: no route
// ever returns them, and the audit log only records that they were changed.
import crypto from "node:crypto";
import {
  clearSettings,
  createIptvPanelService,
  PanelError,
  publicSettings,
  readSettings,
  resolveCredentials,
  saveSettings,
  testPanel,
} from "./iptv-panel.js";

export function registerIptvPanelRoutes(app, { pool, jwtKey, authenticateAdmin, service = null, fetchImpl = fetch }) {
  const panel = service ?? createIptvPanelService({ pool, jwtKey, log: app.log, fetchImpl });

  const audit = (admin, request, operation, details) =>
    pool.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, null, $3, null, $4, $5::jsonb, 0, 0, $6, $7)`,
      [
        crypto.randomUUID(), admin.id, operation, "IPTV-Panel", JSON.stringify(details), request.ip || null,
        String(request.headers["user-agent"] || "").slice(0, 500) || null,
      ],
    );

  async function overview() {
    const settings = await readSettings(pool, jwtKey);
    const { live, error } = panel.current();
    return {
      settings: publicSettings(settings),
      live,
      error,
      history: settings.hasApiKey ? await panel.history() : { hours: [], peakTotal: null, peakApp: null },
    };
  }

  app.get("/admin-api/iptv-panel", async (request, reply) => {
    if (!(await authenticateAdmin(request))) return reply.code(401).send({ error: "Nicht autorisiert" });
    const settings = await readSettings(pool, jwtKey);
    // First visit after a restart: fetch once so the page is not empty until the next sample.
    if (settings.enabled && !panel.current().live) await panel.refresh();
    return overview();
  });

  app.post("/admin-api/iptv-panel/refresh", async (request, reply) => {
    if (!(await authenticateAdmin(request))) return reply.code(401).send({ error: "Nicht autorisiert" });
    const result = await panel.refresh();
    if (!result.configured) return reply.code(400).send({ error: "Das Panel ist noch nicht eingerichtet." });
    return overview();
  });

  app.put("/admin-api/iptv-panel/settings", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    if (!admin) return reply.code(401).send({ error: "Nicht autorisiert" });
    const body = request.body ?? {};
    const result = await saveSettings(pool, jwtKey, body);
    if (result.error) return reply.code(400).send({ error: result.error });
    panel.reset();
    await audit(admin, request, "catalog_iptv_panel_save", result.changed);
    if (result.changed.enabled) await panel.refresh({ force: true });
    return overview();
  });

  app.post("/admin-api/iptv-panel/clear", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    if (!admin) return reply.code(401).send({ error: "Nicht autorisiert" });
    await clearSettings(pool);
    panel.reset();
    await audit(admin, request, "catalog_iptv_panel_clear", {});
    return overview();
  });

  app.post("/admin-api/iptv-panel/test", async (request, reply) => {
    if (!(await authenticateAdmin(request))) return reply.code(401).send({ error: "Nicht autorisiert" });
    const credentials = resolveCredentials(await readSettings(pool, jwtKey), request.body ?? {});
    if (!credentials) return reply.code(400).send({ error: "Adresse, Zugangscode und API-Schlüssel werden gebraucht." });
    try {
      await testPanel(credentials, fetchImpl);
      return { ok: true };
    } catch (error) {
      return reply.code(200).send({ ok: false, error: error instanceof PanelError ? error.message : "Die Verbindung ist fehlgeschlagen." });
    }
  });

  return panel;
}
