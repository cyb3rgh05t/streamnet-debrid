// Admin routes for the minimum Android app version (Einstellungen). Saving is logged in the audit log.
import crypto from "node:crypto";
import { affectedBy, identifiesFromVersion, parseVersion, readPolicy, savePolicy, validatePolicyInput } from "./app-policy.js";

export function registerAppPolicyRoutes(app, { pool, authenticateAdmin, appPolicy }) {
  const view = async () => {
    const policy = await readPolicy(pool);
    return { ...policy, affected: await affectedBy(pool, policy.minVersion), identifiesFrom: identifiesFromVersion };
  };

  app.get("/admin-api/settings/app-policy", async (request, reply) => {
    await authenticateAdmin(request);
    reply.header("Cache-Control", "no-store");
    return view();
  });

  app.get("/admin-api/settings/app-policy/preview", async (request, reply) => {
    await authenticateAdmin(request);
    reply.header("Cache-Control", "no-store");
    const version = String(request.query?.version ?? "").trim();
    if (!parseVersion(version)) return { devices: 0, accounts: 0 };
    return affectedBy(pool, version);
  });

  app.put("/admin-api/settings/app-policy", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    const input = validatePolicyInput(request.body ?? {});
    if (input.error) return reply.code(400).send({ error: input.error });
    const before = await readPolicy(pool);
    if (before.missing) return reply.code(400).send({ error: "Die Migration 023_app_policy.sql ist noch nicht gelaufen (npm run migrate)." });
    await savePolicy(pool, input);
    appPolicy?.invalidate();
    await pool.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, null, $3, null, $4, $5::jsonb, 0, 0, $6, $7)`,
      [
        crypto.randomUUID(), admin.id, "catalog_app_policy_save", "Mindestversion",
        JSON.stringify({ from: before.minVersion, to: input.minVersion, messageChanged: (before.message || null) !== input.message }),
        request.ip || null, String(request.headers["user-agent"] || "").slice(0, 500) || null,
      ],
    );
    reply.header("Cache-Control", "no-store");
    return view();
  });
}
