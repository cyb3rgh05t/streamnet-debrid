// Admin routes for the settings that replace .env variables: TMDB key, Resend key and mail sender. The keys are
// write-only: no route returns them, and the audit log only records that they were changed.
import crypto from "node:crypto";
import { publicView, saveServerSettings, testKey } from "./runtime-settings.js";

export function registerServerSettingsRoutes(app, { pool, jwtKey, authenticateAdmin, runtime, fetchImpl = fetch }) {
  const audit = (admin, request, operation, details) =>
    pool.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, null, $3, null, $4, $5::jsonb, 0, 0, $6, $7)`,
      [
        crypto.randomUUID(), admin.id, operation, "Server-Einstellungen", JSON.stringify(details), request.ip || null,
        String(request.headers["user-agent"] || "").slice(0, 500) || null,
      ],
    );

  app.get("/admin-api/settings/server", async (request, reply) => {
    await authenticateAdmin(request);
    reply.header("Cache-Control", "no-store");
    return publicView(pool, jwtKey, runtime);
  });

  app.put("/admin-api/settings/server", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    const result = await saveServerSettings(pool, jwtKey, request.body ?? {}).catch((error) => {
      if (error?.code === "42P01") return { error: "Die Migration 020_server_settings.sql ist noch nicht gelaufen (npm run migrate)." };
      throw error;
    });
    if (result.error) return reply.code(400).send({ error: result.error });
    runtime.invalidate();
    if (Object.keys(result.changes).length) await audit(admin, request, "catalog_server_settings_save", result.changes);
    return publicView(pool, jwtKey, runtime);
  });

  app.post("/admin-api/settings/server/test", async (request, reply) => {
    await authenticateAdmin(request);
    const service = String(request.body?.service ?? "");
    if (!["tmdb", "resend"].includes(service)) return reply.code(400).send({ error: "Unbekannter Dienst" });
    const effective = await runtime.get();
    const typed = String(request.body?.apiKey ?? "").trim();
    const key = typed || effective[service === "tmdb" ? "tmdbApiKey" : "resendApiKey"].value;
    return testKey(service, key, fetchImpl);
  });
}
