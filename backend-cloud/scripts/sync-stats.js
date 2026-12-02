// Read-only measurement for the sync redesign: how big the per-account snapshots are, which sections make
// them big, what gzip would do, how large the row tables are and how often accounts push. Prints sizes and counts
// only, never content or emails.
//
//   docker compose exec streamnet-backend node scripts/sync-stats.js
//   docker compose exec streamnet-backend node scripts/sync-stats.js --only=pushes,tables
//
// Parts (default: all; pick some with --only=snapshots,sections,compression,tables,pushes):
//   snapshots    size of the snapshots (median, p90, p99, max) and how often they were written
//   sections     which sections of a snapshot are the biggest, summed over all accounts
//   compression  what gzip would do to a push body (the heaviest part with many accounts)
//   tables       rows, accounts and size of the row tables, watch_state by type
//   pushes       pushes of the last 7 days and the accounts with the most pushes in the last 24 hours
//
// The same measurements are on the "Wartung" page of the admin panel (src/sync-stats.js).
import pg from "pg";
import { config } from "../src/config.js";
import { collectSyncStats, syncStatKeys } from "../src/sync-stats.js";

const only = String(process.argv.find((arg) => arg.startsWith("--only="))?.slice(7) ?? syncStatKeys.join(","))
  .split(",")
  .map((name) => name.trim())
  .filter(Boolean);
for (const name of only) if (!syncStatKeys.includes(name)) throw new Error(`Unbekannter Teil: ${name} (möglich: ${syncStatKeys.join(", ")})`);

const pool = new pg.Pool({ connectionString: config.databaseUrl });
try {
  for (const result of await collectSyncStats(pool, only)) {
    console.log(`\n${result.title}`);
    if (result.error) {
      console.log(`  FEHLER: ${result.error}`);
      process.exitCode = 1;
      continue;
    }
    const width = Math.max(0, ...result.facts.map((entry) => entry.label.length));
    for (const entry of result.facts) console.log(`  ${entry.label.padEnd(width)}  ${entry.text}`);
    for (const note of result.notes) console.log(`  ${note}`);
    for (const table of result.tables) {
      console.log(`\n  ${table.title}:`);
      const widths = table.columns.map((column, index) => Math.max(column.length, ...table.rows.map((row) => String(row[index] ?? "").length)));
      const line = (cells) => `  ${cells.map((cell, index) => String(cell ?? "").padEnd(widths[index])).join("  ")}`.trimEnd();
      console.log(line(table.columns));
      for (const row of table.rows) console.log(line(row));
    }
  }
} finally {
  await pool.end();
}
