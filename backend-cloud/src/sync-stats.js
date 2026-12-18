// Read-only measurement behind scripts/sync-stats.js and the "Messen" part of the admin panel's maintenance page:
// how big the per-account snapshots are, which sections make them big, what gzip would do to a push, how large the
// row tables are and how often accounts push. Sizes and counts only, never content. The script prints accounts as the
// first eight characters of their id; the admin panel (behind the admin login, like the dashboard) asks for names.
import { gzip } from "node:zlib";
import { promisify } from "node:util";
import { classifyPushRate } from "./sync-health.js";

const gzipAsync = promisify(gzip);

const pushLevelLabels = { ok: "normal", high: "hoch", flood: "sehr hoch" };

export const syncStatSections = [
  {
    key: "snapshots",
    label: "Snapshot-Größen",
    description: "Wie groß die Cloud-Snapshots der Accounts sind (Median, p90, p99, Maximum) und wie oft sie schon geschrieben wurden.",
  },
  {
    key: "sections",
    label: "Größte Abschnitte im Snapshot",
    description: "Welche Bereiche eines Snapshots (Profile, Add-ons, Playlists …) zusammen am meisten Platz brauchen.",
  },
  {
    key: "compression",
    label: "Kompression (gzip)",
    description: "Was gzip einem Push sparen würde. Rechnet jeden Snapshot einmal durch, am rechenintensivsten bei vielen Accounts.",
  },
  {
    key: "tables",
    label: "Zeilen-Tabellen",
    description: "Zeilen, Accounts und Größe von Wiedergabeverlauf, Gesehen-Markierungen, Geräteliste und App-Start-Ereignissen, dazu die Gesehen-Markierungen nach Typ.",
  },
  {
    key: "pushes",
    label: "Sync-Pushes",
    description: "Pushes der letzten 7 Tage (angenommen, ohne Änderung, Konflikte) und die Accounts mit den meisten Pushes der letzten 24 Stunden.",
  },
];
export const syncStatKeys = syncStatSections.map((section) => section.key);

const number = (value) => Number(value).toLocaleString("de-DE");
const kb = (bytes) => `${Number(bytes / 1024).toLocaleString("de-DE", { minimumFractionDigits: 1, maximumFractionDigits: 1 })} KB`;
const percentile = (sorted, p) => sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * p))] ?? 0;
const percent = (value) => `${(value * 100).toFixed(0)} %`;
const fact = (label, text) => ({ label, text: String(text) });

async function snapshots(pool) {
  const accounts = Number((await pool.query("select count(*) from accounts")).rows[0].count);
  const rows = (await pool.query("select octet_length(payload::text) as bytes, revision from account_sync_snapshots")).rows;
  const bytes = rows.map((row) => Number(row.bytes)).sort((a, b) => a - b);
  const facts = [fact("Accounts", number(accounts)), fact("Accounts mit Snapshot", number(bytes.length))];
  if (bytes.length) {
    facts.push(
      fact("Snapshot-Größe, Median", kb(percentile(bytes, 0.5))),
      fact("Snapshot-Größe, p90", kb(percentile(bytes, 0.9))),
      fact("Snapshot-Größe, p99", kb(percentile(bytes, 0.99))),
      fact("Snapshot-Größe, Maximum", `${kb(bytes.at(-1))} (Limit je Push: 2048 KB)`),
      fact("Snapshots über 1 MB", number(bytes.filter((value) => value > 1024 * 1024).length)),
    );
    const revisions = rows.map((row) => Number(row.revision)).sort((a, b) => a - b);
    facts.push(
      fact("Revisionen je Account, Median", number(percentile(revisions, 0.5))),
      fact("Revisionen je Account, Maximum", number(revisions.at(-1))),
    );
  }
  return { facts };
}

async function sections(pool) {
  const rows = (await pool.query(
    `select key, sum(octet_length(value::text)) as bytes, count(*) as accounts
       from account_sync_snapshots, jsonb_each(payload)
      group by key order by bytes desc limit 15`,
  )).rows;
  return {
    tables: [{
      title: "Summe über alle Accounts",
      columns: ["Abschnitt", "Größe", "Accounts"],
      rows: rows.map((row) => [row.key, kb(row.bytes), number(row.accounts)]),
    }],
  };
}

// Each stored snapshot is compressed the way an upload would be (compact JSON, default level). It decides whether
// compressing uploads is worth building. Async so a large database does not block the server meanwhile.
async function compression(pool) {
  const items = [];
  let rawTotal = 0;
  let gzipTotal = 0;
  for (const row of (await pool.query("select payload from account_sync_snapshots")).rows) {
    const body = Buffer.from(JSON.stringify(row.payload));
    const packed = (await gzipAsync(body)).length;
    items.push({ gz: packed, ratio: packed / body.length });
    rawTotal += body.length;
    gzipTotal += packed;
  }
  if (!items.length) return { facts: [], notes: ["Keine Snapshots vorhanden."] };
  const gzSizes = items.map((item) => item.gz).sort((a, b) => a - b);
  const ratios = items.map((item) => item.ratio).sort((a, b) => a - b);
  return {
    facts: [
      fact("Größe nach gzip, Median", kb(percentile(gzSizes, 0.5))),
      fact("Größe nach gzip, p90", kb(percentile(gzSizes, 0.9))),
      fact("Größe nach gzip, Maximum", kb(gzSizes.at(-1))),
      fact("Anteil der Originalgröße, Median", percent(percentile(ratios, 0.5))),
      fact("Anteil der Originalgröße, bester", percent(ratios[0])),
      fact("Anteil der Originalgröße, schlechtester", percent(ratios.at(-1))),
      fact("Gesamt", `${kb(rawTotal)} → ${kb(gzipTotal)} (${percent(gzipTotal / rawTotal)})`),
    ],
  };
}

async function tables(pool) {
  const rowTables = ["watch_history", "watch_state", "device_presence", "app_usage_events"];
  const rows = [];
  for (const table of rowTables) {
    try {
      const row = (await pool.query(
        `select count(*) as rows, count(distinct account_id) as accounts,
                pg_total_relation_size('${table}') as size from ${table}`,
      )).rows[0];
      rows.push([table, number(row.rows), number(row.accounts), kb(row.size)]);
    } catch (error) {
      rows.push([table, "nicht lesbar", error.code || error.message, ""]);
    }
  }
  const result = { tables: [{ title: "Zeilen-Tabellen", columns: ["Tabelle", "Zeilen", "Accounts", "Größe"], rows }] };
  const types = (await pool.query(
    "select state_type, count(*) as rows from watch_state group by state_type order by rows desc",
  ).catch(() => ({ rows: [] }))).rows;
  if (types.length) {
    result.tables.push({ title: "watch_state nach Typ", columns: ["Typ", "Zeilen"], rows: types.map((row) => [String(row.state_type), number(row.rows)]) });
  }
  return result;
}

// Needs migration 015; the log only fills from the deployment of that version on.
// withAccountNames: accounts by email plus a load level cell, as on the dashboard (cells become { text, level }).
async function pushes(pool, { withAccountNames = false } = {}) {
  const summary = await pool
    .query(
      `select count(*) filter (where outcome = 'accepted') as accepted,
              count(*) filter (where outcome = 'conflict') as conflicts,
              count(*) filter (where outcome = 'unchanged') as unchanged,
              count(distinct account_id) as accounts,
              coalesce(avg(payload_bytes) filter (where outcome <> 'conflict'), 0) as avg_bytes,
              coalesce(sum(payload_bytes), 0) as total_bytes,
              min(created_at) as since
         from sync_push_log where created_at > now() - interval '7 days'`,
    )
    .then((result) => result.rows[0])
    .catch((error) => (error.code === "42P01" ? null : Promise.reject(error)));
  if (!summary) return { facts: [], notes: ["Die Tabelle sync_push_log fehlt. Erst `npm run migrate` ausführen."] };
  const total = Number(summary.accepted) + Number(summary.conflicts) + Number(summary.unchanged);
  if (!total) return { facts: [], notes: ["Noch keine Daten (die Messung läuft ab dem Update mit Migration 015)."] };

  const result = {
    facts: [
      fact("Seit", new Date(summary.since).toISOString().replace("T", " ").slice(0, 16) + " UTC"),
      fact("Pushes", `${number(total)} von ${number(summary.accounts)} Accounts`),
      fact("Angenommen", number(summary.accepted)),
      fact("Ohne Änderung (keine neue Revision, ab Migration 016)", number(summary.unchanged)),
      fact("Konflikte (409)", `${number(summary.conflicts)} = ${((Number(summary.conflicts) / total) * 100).toFixed(1).replace(".", ",")} %`),
      fact("Ø Push-Größe", kb(summary.avg_bytes)),
      fact("Hochgeladen gesamt", kb(summary.total_bytes)),
    ],
    notes: [],
  };

  // Accounts that push far more often than the rest. The device column stays empty until migration 016 ran and
  // devices send their id.
  const top = (await pool.query(
    `with per_hour as (
       select account_id, date_trunc('hour', created_at) as hour, count(*)::int as pushes
         from sync_push_log where created_at > now() - interval '24 hours' group by 1, 2
     )
     select left(account_id::text, 8) as id,
            ${withAccountNames ? "(select email from accounts where accounts.id = sync_push_log.account_id) as email," : ""}
            count(*) as pushes,
            count(*) filter (where outcome = 'conflict') as conflicts,
            count(*) filter (where outcome = 'unchanged') as unchanged,
            count(distinct source_device_id) as devices,
            coalesce(sum(payload_bytes), 0) as bytes,
            min(created_at) as first_at,
            max(created_at) as last_at,
            (select max(pushes) from per_hour where per_hour.account_id = sync_push_log.account_id) as peak_hour,
            (select count(*) from per_hour where per_hour.account_id = sync_push_log.account_id and pushes >= 40) as busy_hours
       from sync_push_log
      where created_at > now() - interval '24 hours'
      group by account_id
      order by pushes desc
      limit 10`,
  ).catch((error) => (error.code === "42703" ? { rows: [] } : Promise.reject(error)))).rows;
  if (top.length) {
    const time = (value) => new Date(value).toISOString().slice(11, 16);
    const columns = ["ID", "Pushes", "Spitze/Std.", "409", "leer", "Geräte", "Upload", "Erster → letzter Push (UTC)"];
    const rows = top.map((row) => [
      row.id, number(row.pushes), number(row.peak_hour), number(row.conflicts), number(row.unchanged), number(row.devices),
      kb(row.bytes), `${time(row.first_at)} → ${time(row.last_at)}`,
    ]);
    if (withAccountNames) {
      columns[0] = "Account";
      columns.splice(1, 0, "Stufe");
      rows.forEach((cells, index) => {
        const level = classifyPushRate(Number(top[index].peak_hour), Number(top[index].busy_hours));
        cells[0] = top[index].email || top[index].id;
        cells.splice(1, 0, { text: pushLevelLabels[level], level });
      });
    }
    result.tables = [{ title: "Accounts mit den meisten Pushes, letzte 24 Stunden", columns, rows }];
  }
  return result;
}

const collectors = { snapshots, sections, compression, tables, pushes };

/**
 * Runs the chosen measurements. A section that fails does not stop the others: it comes back with an `error`.
 * Resolves to [{ key, title, facts, tables, notes, error }] in a fixed order.
 */
export async function collectSyncStats(pool, keys = syncStatKeys, options = {}) {
  const results = [];
  for (const section of syncStatSections.filter((entry) => keys.includes(entry.key))) {
    try {
      const outcome = await collectors[section.key](pool, options);
      results.push({ key: section.key, title: section.label, facts: outcome.facts ?? [], tables: outcome.tables ?? [], notes: outcome.notes ?? [] });
    } catch (error) {
      results.push({ key: section.key, title: section.label, facts: [], tables: [], notes: [], error: error.message });
    }
  }
  return results;
}
