// Maintenance for data nothing reads any more. Without --apply it only reports what it would remove: all steps
// run inside one transaction that is rolled back at the end, so the numbers of a dry run are the numbers of the
// real run. A step that fails is undone on its own and the others carry on.
// Prints counts and short id prefixes only, never emails or content.
//
//   docker compose exec streamnet-backend node scripts/db-cleanup.js            (dry run)
//   docker compose exec streamnet-backend node scripts/db-cleanup.js --apply
//
// Steps (default: all except "orphans" and "accounts"; pick some with --only=sessions,pairing,devices,superseded,events,orphans,accounts):
//   sessions  logins that were revoked or expired (a refresh token rotation leaves one behind every time)
//   pairing   expired TV pairing codes, Discord logins and password reset tokens
//   devices   devices not seen for --device-days (default 30) together with their app-start events
//   superseded devices replaced by a newer one of the same kind: silent for --superseded-days (default 3) while another device of the
//             same account, platform and type reported (a reinstall creates a new device id)
//   events    old app-start events: only the newest per device is kept (--event-days, default 7)
//   orphans   data of profiles deleted in the app at least --orphan-days ago (default 30), only when asked for explicitly;
//             data without a deletion marker is never touched
//   accounts  inactive accounts, only when asked for explicitly (--account-days, default 90)
//
// The same steps are available on the "Wartung" page of the admin panel (src/db-cleanup.js).
import pg from "pg";
import { config } from "../src/config.js";
import { cleanupDefaults, cleanupStepKeys, cleanupSteps, minAccountDays, parseCleanupDays, runCleanup } from "../src/db-cleanup.js";

const args = Object.fromEntries(
  process.argv.slice(2).map((arg) => {
    const [key, value] = arg.replace(/^--/, "").split("=");
    return [key, value ?? true];
  }),
);
const apply = args.apply === true;
const defaultOnly = cleanupSteps.filter((step) => step.defaultOn).map((step) => step.key).join(",");
const only = [...new Set(String(args.only ?? defaultOnly).split(",").map((name) => name.trim()))];
for (const name of only) if (!cleanupStepKeys.includes(name)) throw new Error(`Unbekannter Schritt: ${name}`);
const params = {
  sessionDays: parseCleanupDays(args["session-days"], cleanupDefaults.sessionDays, "--session-days"),
  deviceDays: parseCleanupDays(args["device-days"], cleanupDefaults.deviceDays, "--device-days"),
  supersededDays: parseCleanupDays(args["superseded-days"], cleanupDefaults.supersededDays, "--superseded-days"),
  eventDays: parseCleanupDays(args["event-days"], cleanupDefaults.eventDays, "--event-days"),
  orphanDays: parseCleanupDays(args["orphan-days"], cleanupDefaults.orphanDays, "--orphan-days"),
  accountDays: parseCleanupDays(args["account-days"], cleanupDefaults.accountDays, "--account-days", minAccountDays),
};

const pool = new pg.Pool({ connectionString: config.databaseUrl });
try {
  console.log(apply ? "AUSFÜHRUNG – Änderungen werden gespeichert." : "TROCKENLAUF – es wird nichts verändert.");
  const { results, failed } = await runCleanup(pool, { steps: only, params, apply });
  for (const result of results) {
    console.log(`\n${result.title}`);
    if (!result.ok) {
      console.log(`  FEHLER: ${result.error} (dieser Schritt wurde zurückgenommen)`);
      continue;
    }
    for (const fact of result.facts) console.log(`  ${fact.label}: ${fact.text}`);
    for (const note of result.notes) console.log(`  ${note}`);
    if (result.hint && !apply) console.log(`  Mit --apply --only=${result.key} werden sie samt allen Daten gelöscht.`);
  }
  if (failed) process.exitCode = 1;
  console.log(apply
    ? "\nFertig. Gelöschter Platz wird von PostgreSQL wiederverwendet; die Dateien schrumpfen erst nach VACUUM FULL."
    : "\nNichts verändert. Zum Ausführen denselben Befehl mit --apply wiederholen.");
} finally {
  await pool.end();
}
