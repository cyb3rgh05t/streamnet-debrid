// The maintenance page of the admin panel: database size, automatic runs, the clean-up steps of
// scripts/db-cleanup.js, VACUUM FULL per table and a database backup. Everything is admin-only and everything that
// changes data or hands out a dump is written to the audit log.
import crypto from "node:crypto";
import { createReadStream } from "node:fs";
import {
  cleanupDefaults,
  cleanupSteps,
  cleanupStepKeys,
  minAccountDays,
  parseCleanupDays,
  requiredConfirmation,
  runCleanup,
} from "./db-cleanup.js";
import {
  automaticSteps,
  getMaintenanceStatus,
  maintenanceLockKey,
  normalizeAutomaticSteps,
  saveMaintenanceSettings,
  setAutomaticSteps,
  setMaintenanceEnabled,
  validateAutomaticSteps,
} from "./maintenance.js";
import { collectSyncStats, syncStatKeys, syncStatSections } from "./sync-stats.js";
import { createBackup as defaultCreateBackup, pgDumpVersion as defaultPgDumpVersion } from "./pg-backup.js";

const maintenanceOperations = ["maintenance_run", "maintenance_vacuum", "maintenance_backup", "maintenance_automatic"];

const quoteIdentifier = (name) => `"${String(name).replaceAll('"', '""')}"`;

function backupFileName(now = new Date()) {
  const pad = (value) => String(value).padStart(2, "0");
  const stamp = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`;
  return `streamnet-${stamp}.dump`;
}

export function registerMaintenanceRoutes(
  app,
  {
    pool,
    authenticateAdmin,
    databaseUrl = "",
    createBackup = defaultCreateBackup,
    pgDumpVersion = defaultPgDumpVersion,
  },
) {
  let backupRunning = false;
  let versionLookup = null;
  const dumpVersion = () => (versionLookup ??= pgDumpVersion());

  const audit = (executor, admin, request, operation, reason, details) =>
    executor.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, null, $3, null, $4, $5::jsonb, 0, 0, $6, $7)`,
      [
        crypto.randomUUID(), admin.id, operation, String(reason || "").trim().slice(0, 500) || "Wartungsseite",
        JSON.stringify(details), request.ip || null,
        String(request.headers["user-agent"] || "").slice(0, 500) || null,
      ],
    );

  async function userTables() {
    const result = await pool.query(
      `select relname as name, pg_total_relation_size(relid)::bigint as size_bytes, n_live_tup::bigint as rows
         from pg_stat_user_tables
        where schemaname = current_schema()
        order by pg_total_relation_size(relid) desc, relname`,
    );
    return result.rows.map((row) => ({ name: row.name, sizeBytes: Number(row.size_bytes), rows: Number(row.rows) }));
  }

  // What the automatic run does (settings per kind, with texts for the panel) and when it ran.
  const automaticOverview = () => ({
    ...getMaintenanceStatus(),
    kinds: automaticSteps.map(({ key, label, description, param, paramLabel }) => ({ key, label, description, param, paramLabel })),
  });

  app.get("/admin-api/maintenance", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticateAdmin(request);
    const [size, tables, runs, version] = await Promise.all([
      pool.query("select pg_database_size(current_database())::bigint as size_bytes"),
      userTables(),
      pool.query(
        `select audit.id, audit.operation, audit.reason, audit.details, audit.created_at, admins.email as admin_email
           from admin_audit_logs audit
           join admin_accounts admins on admins.id = audit.admin_id
          where audit.operation = any($1::text[])
          order by audit.created_at desc
          limit 15`,
        [maintenanceOperations],
      ),
      dumpVersion(),
    ]);
    return {
      database: { sizeBytes: Number(size.rows[0].size_bytes), tables },
      automatic: automaticOverview(),
      steps: cleanupSteps.map(({ key, label, description, param, paramLabel, minDays, defaultOn, danger, confirmation }) => ({
        key, label, description, param: param ?? null, paramLabel: paramLabel ?? null, minDays: minDays ?? 1, defaultOn, danger,
        confirmation: confirmation ?? null,
      })),
      defaults: cleanupDefaults,
      measurements: syncStatSections,
      runs: runs.rows,
      backup: { available: Boolean(version), version: version || null },
    };
  });

  // The settings of the automatic runs: the main switch and, per kind of row, a switch and a period. Anything not sent
  // stays as it is. Saved, so it also holds after a restart.
  app.post("/admin-api/maintenance/automatic", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticateAdmin(request);
    const body = request.body && typeof request.body === "object" ? request.body : {};
    if (body.enabled === undefined && body.steps === undefined) {
      return reply.code(400).send({ error: "enabled muss true oder false sein" });
    }
    if (body.enabled !== undefined && typeof body.enabled !== "boolean") {
      return reply.code(400).send({ error: "enabled muss true oder false sein" });
    }
    if (body.steps !== undefined) {
      try {
        validateAutomaticSteps(body.steps);
      } catch (error) {
        return reply.code(400).send({ error: error.message });
      }
    }
    const before = getMaintenanceStatus();
    const enabled = body.enabled ?? before.enabled;
    const steps = body.steps === undefined ? before.steps : normalizeAutomaticSteps(body.steps, before.steps);
    await saveMaintenanceSettings(pool, { enabled, steps });
    setMaintenanceEnabled(enabled);
    setAutomaticSteps(steps);
    const switchedOnOff = body.enabled !== undefined && body.enabled !== before.enabled;
    const reason = switchedOnOff
      ? (enabled ? "Automatische Wartung eingeschaltet" : "Automatische Wartung ausgeschaltet")
      : "Automatische Wartung: Auswahl geändert";
    await audit(pool, admin, request, "maintenance_automatic", reason, { enabled, steps });
    return { automatic: automaticOverview() };
  });
  app.post("/admin-api/maintenance/run", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticateAdmin(request);
    const body = request.body && typeof request.body === "object" ? request.body : {};
    const steps = Array.isArray(body.steps) ? [...new Set(body.steps)] : [];
    if (!steps.length) return reply.code(400).send({ error: "Bitte mindestens einen Schritt wählen." });
    const unknown = steps.find((key) => !cleanupStepKeys.includes(key));
    if (unknown !== undefined) return reply.code(400).send({ error: `Unbekannter Schritt: ${String(unknown).slice(0, 40)}` });
    const apply = body.apply === true;

    let params;
    try {
      const given = body.params && typeof body.params === "object" ? body.params : {};
      params = {
        sessionDays: parseCleanupDays(given.sessionDays, cleanupDefaults.sessionDays, "Tage für tote Logins"),
        deviceDays: parseCleanupDays(given.deviceDays, cleanupDefaults.deviceDays, "Tage für stille Geräte"),
        eventDays: parseCleanupDays(given.eventDays, cleanupDefaults.eventDays, "Tage für alte Ereignisse"),
        supersededDays: parseCleanupDays(given.supersededDays, cleanupDefaults.supersededDays, "Tage für ersetzte Geräte"),
        orphanDays: parseCleanupDays(given.orphanDays, cleanupDefaults.orphanDays, "Tage für gelöschte Profile"),
        accountDays: parseCleanupDays(given.accountDays, cleanupDefaults.accountDays, "Tage für inaktive Accounts", minAccountDays),
      };
    } catch (error) {
      return reply.code(400).send({ error: error.message });
    }

    const needed = requiredConfirmation(steps);
    if (apply && needed && body.confirmation !== needed) {
      return reply.code(400).send({ error: `Zur Bestätigung bitte „${needed}“ eintippen.` });
    }

    try {
      const outcome = await runCleanup(pool, {
        steps,
        params,
        apply,
        reason: typeof body.reason === "string" ? body.reason : null,
        actor: {
          adminId: admin.id,
          userAgent: "admin-panel",
          requestIp: request.ip || null,
        },
      });
      return { ...outcome, steps: cleanupStepKeys.filter((key) => steps.includes(key)), params };
    } catch (error) {
      if (error.statusCode === 409) return reply.code(409).send({ error: error.message });
      throw error;
    }
  });

  // Read-only: sizes and counts for the sync measurement (what scripts/sync-stats.js prints).
  let measuring = false;
  app.post("/admin-api/maintenance/measure", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    await authenticateAdmin(request);
    const requested = request.body?.sections;
    const keys = Array.isArray(requested) ? [...new Set(requested)] : [];
    if (!keys.length) return reply.code(400).send({ error: "Bitte mindestens eine Messung wählen." });
    const unknown = keys.find((key) => !syncStatKeys.includes(key));
    if (unknown !== undefined) return reply.code(400).send({ error: `Unbekannte Messung: ${String(unknown).slice(0, 40)}` });
    if (measuring) return reply.code(409).send({ error: "Es läuft gerade schon eine Messung." });
    measuring = true;
    try {
      return { generatedAt: new Date().toISOString(), results: await collectSyncStats(pool, keys, { withAccountNames: true }) };
    } finally {
      measuring = false;
    }
  });

  // Without a table the whole database is vacuumed. mode "full" rewrites the tables and locks each one while it is
  // processed; mode "plain" (VACUUM ANALYZE) locks nothing and only makes the freed space reusable.
  app.post("/admin-api/maintenance/vacuum", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticateAdmin(request);
    const body = request.body && typeof request.body === "object" ? request.body : {};
    const mode = body.mode === undefined ? "full" : body.mode;
    if (mode !== "full" && mode !== "plain") return reply.code(400).send({ error: "Unbekannter Modus" });
    const table = body.table === undefined || body.table === null ? null : String(body.table);
    const databaseSize = async () => Number((await pool.query("select pg_database_size(current_database())::bigint as size_bytes")).rows[0].size_bytes);
    const known = table === null ? null : (await userTables()).find((entry) => entry.name === table);
    if (table !== null && !known) return reply.code(400).send({ error: "Unbekannte Tabelle" });
    const sizeBefore = table === null ? await databaseSize() : known.sizeBytes;

    const client = await pool.connect();
    let locked = false;
    try {
      locked = (await client.query("select pg_try_advisory_lock($1) as locked", [maintenanceLockKey])).rows[0]?.locked === true;
      if (!locked) return reply.code(409).send({ error: "Gerade läuft schon eine andere Wartung. Bitte gleich noch einmal versuchen." });
      // VACUUM cannot run inside a transaction block, so this is a plain statement on its own connection.
      const command = mode === "full" ? "vacuum full" : "vacuum (analyze)";
      await client.query(table === null ? command : `${command} ${quoteIdentifier(table)}`);
      const sizeAfter = table === null ? await databaseSize() : (await userTables()).find((entry) => entry.name === table)?.sizeBytes ?? null;
      const details = { table, mode, sizeBefore, sizeAfter };
      await audit(client, admin, request, "maintenance_vacuum", `${command.toUpperCase()} ${table ?? "(ganze Datenbank)"}`, details);
      return { accepted: true, ...details };
    } finally {
      if (locked) await client.query("select pg_advisory_unlock($1)", [maintenanceLockKey]).catch(() => {});
      client.release();
    }
  });
  app.post("/admin-api/maintenance/backup", async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const admin = await authenticateAdmin(request);
    if (!(await dumpVersion())) {
      return reply.code(501).send({
        error: "pg_dump ist in diesem Backend-Image nicht vorhanden. Bitte das Image aktualisieren oder das Backup per Befehl auf dem Server erstellen.",
      });
    }
    if (backupRunning) return reply.code(409).send({ error: "Es wird gerade schon ein Backup erstellt." });
    backupRunning = true;
    let backup;
    try {
      backup = await createBackup({ databaseUrl });
    } catch (error) {
      backupRunning = false;
      return reply.code(500).send({ error: error.message });
    }
    try {
      await audit(pool, admin, request, "maintenance_backup", "Datenbank-Backup heruntergeladen", { sizeBytes: backup.size });
    } catch (error) {
      backupRunning = false;
      await backup.cleanup();
      throw error;
    }
    const stream = createReadStream(backup.path);
    const finish = () => {
      backupRunning = false;
      void backup.cleanup();
    };
    stream.once("close", finish);
    reply
      .header("Content-Type", "application/octet-stream")
      .header("Content-Length", backup.size)
      .header("Content-Disposition", `attachment; filename="${backupFileName()}"`);
    return reply.send(stream);
  });
}
