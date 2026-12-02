// Database backup for the maintenance page: runs pg_dump (custom format, the same as the documented manual backup)
// into a temporary file and hands that file back, so a failing dump is reported instead of ending as a silently
// truncated download.
import { spawn as nodeSpawn } from "node:child_process";
import { mkdtemp, rm, stat } from "node:fs/promises";
import os from "node:os";
import path from "node:path";

/** The libpq environment for a postgres:// URL. The password goes through the environment, not the command line. */
export function pgEnvironment(databaseUrl) {
  const url = new URL(databaseUrl);
  const env = {
    PGHOST: url.hostname,
    PGPORT: url.port || "5432",
    PGUSER: decodeURIComponent(url.username),
    PGPASSWORD: decodeURIComponent(url.password),
    PGDATABASE: decodeURIComponent(url.pathname.replace(/^\//, "")),
  };
  const sslmode = url.searchParams.get("sslmode");
  if (sslmode) env.PGSSLMODE = sslmode;
  return env;
}

function run(spawn, args, env, { timeoutMs }) {
  return new Promise((resolve, reject) => {
    let stderr = "";
    let stdout = "";
    let child;
    try {
      child = spawn("pg_dump", args, { env: { PATH: process.env.PATH, ...env }, stdio: ["ignore", "pipe", "pipe"] });
    } catch (error) {
      reject(error);
      return;
    }
    const timer = timeoutMs ? setTimeout(() => child.kill("SIGKILL"), timeoutMs) : null;
    child.stdout?.on("data", (chunk) => { stdout = (stdout + chunk).slice(-2000); });
    child.stderr?.on("data", (chunk) => { stderr = (stderr + chunk).slice(-2000); });
    child.on("error", (error) => {
      clearTimeout(timer);
      reject(error);
    });
    child.on("close", (code, signal) => {
      clearTimeout(timer);
      resolve({ code, signal, stdout, stderr });
    });
  });
}

/** "pg_dump (PostgreSQL) 16.4", or null when pg_dump is not installed. */
export async function pgDumpVersion({ spawn = nodeSpawn } = {}) {
  try {
    const { code, stdout } = await run(spawn, ["--version"], {}, { timeoutMs: 10_000 });
    return code === 0 ? stdout.trim() : null;
  } catch {
    return null;
  }
}

/**
 * Dumps the database into a temporary file. Resolves to { path, size, cleanup }; call cleanup() when the file has
 * been sent. Rejects with a readable message when pg_dump is missing or fails.
 */
export async function createBackup({ databaseUrl, spawn = nodeSpawn, timeoutMs = 10 * 60_000 } = {}) {
  const directory = await mkdtemp(path.join(os.tmpdir(), "streamnet-backup-"));
  const file = path.join(directory, "backup.dump");
  const cleanup = () => rm(directory, { recursive: true, force: true }).catch(() => {});
  let outcome;
  try {
    outcome = await run(spawn, ["--format=custom", "--no-password", "--file", file], pgEnvironment(databaseUrl), { timeoutMs });
  } catch (error) {
    await cleanup();
    throw new Error(
      error?.code === "ENOENT"
        ? "pg_dump ist in diesem Backend-Image nicht vorhanden. Bitte das Image aktualisieren oder das Backup per Befehl auf dem Server erstellen."
        : `pg_dump konnte nicht gestartet werden: ${error?.message || error}`,
    );
  }
  if (outcome.code !== 0) {
    await cleanup();
    const reason = outcome.signal
      ? "Zeitlimit überschritten"
      : outcome.stderr.trim().split("\n").filter(Boolean).slice(-1)[0] || `Exit-Code ${outcome.code}`;
    throw new Error(`pg_dump ist fehlgeschlagen: ${reason}`);
  }
  const { size } = await stat(file);
  return { path: file, size, cleanup };
}
