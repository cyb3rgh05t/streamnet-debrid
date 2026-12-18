import assert from "node:assert/strict";
import test from "node:test";
import { collectSyncStats, syncStatKeys } from "../src/sync-stats.js";

function mockPool(handlers = {}) {
  const statements = [];
  return {
    statements,
    async query(sql) {
      const text = sql.trim().replace(/\s+/g, " ");
      statements.push(text);
      for (const [needle, answer] of Object.entries(handlers)) {
        if (text.includes(needle)) {
          if (answer instanceof Error) throw answer;
          return typeof answer === "function" ? answer(text) : answer;
        }
      }
      return { rows: [], rowCount: 0 };
    },
  };
}

const payload = (size) => ({ profiles: [{ id: "p", pad: "x".repeat(size) }] });

test("every measurement is read-only and only the chosen ones run, in a fixed order", async () => {
  const pool = mockPool({ "select count(*) from accounts": { rows: [{ count: "3" }] } });
  const results = await collectSyncStats(pool, ["pushes", "snapshots"]);
  assert.deepEqual(results.map((result) => result.key), ["snapshots", "pushes"]);
  assert.ok(pool.statements.every((sql) => /^(select|with)\b/i.test(sql)), pool.statements.join("\n"));
  assert.deepEqual(syncStatKeys, ["snapshots", "sections", "compression", "tables", "pushes"]);
});

test("snapshot sizes and revisions are summarised with percentiles", async () => {
  const pool = mockPool({
    "select count(*) from accounts": { rows: [{ count: "5" }] },
    "from account_sync_snapshots": { rows: [1024, 2048, 3072, 4096, 5 * 1024 * 1024].map((bytes, index) => ({ bytes, revision: index * 10 })) },
  });
  const [snapshots] = await collectSyncStats(pool, ["snapshots"]);
  const text = Object.fromEntries(snapshots.facts.map((entry) => [entry.label, entry.text]));
  assert.equal(text["Accounts"], "5");
  assert.equal(text["Accounts mit Snapshot"], "5");
  assert.equal(text["Snapshot-Größe, Median"], "3,0 KB");
  assert.match(text["Snapshot-Größe, Maximum"], /^5\.120,0 KB \(Limit je Push: 2048 KB\)$/);
  assert.equal(text["Snapshots über 1 MB"], "1");
  assert.equal(text["Revisionen je Account, Maximum"], "40");
});

test("compression compares each snapshot with its gzip size, and says so without snapshots", async () => {
  const some = mockPool({ "select payload from account_sync_snapshots": { rows: [{ payload: payload(5000) }, { payload: payload(20000) }] } });
  const [result] = await collectSyncStats(some, ["compression"]);
  const total = result.facts.find((entry) => entry.label === "Gesamt").text;
  assert.match(total, /KB → .* KB \(\d+ %\)/);
  assert.ok(Number(/\((\d+) %\)/.exec(total)[1]) < 20);

  const [none] = await collectSyncStats(mockPool(), ["compression"]);
  assert.deepEqual(none.notes, ["Keine Snapshots vorhanden."]);
});

test("the row tables survive one unreadable table and list the watch_state types", async () => {
  const pool = mockPool({
    "from watch_history": { rows: [{ rows: "684", accounts: "35", size: "1400832" }] },
    "from watch_state group by state_type": { rows: [{ state_type: "episode", rows: "10" }] },
    "from watch_state": Object.assign(new Error("denied"), { code: "42501" }),
  });
  const [result] = await collectSyncStats(pool, ["tables"]);
  const rows = Object.fromEntries(result.tables[0].rows.map((row) => [row[0], row]));
  assert.deepEqual(rows.watch_history, ["watch_history", "684", "35", "1.368,0 KB"]);
  assert.deepEqual(rows.watch_state.slice(1, 3), ["nicht lesbar", "42501"]);
  assert.deepEqual(result.tables[1].rows, [["episode", "10"]]);
});

test("push numbers need migration 015 and say so, and they list the busiest accounts without emails", async () => {
  const missing = mockPool({ "from sync_push_log where created_at > now() - interval '7 days'": Object.assign(new Error("no table"), { code: "42P01" }) });
  const [absent] = await collectSyncStats(missing, ["pushes"]);
  assert.match(absent.notes[0], /npm run migrate/);

  const empty = mockPool({ "from sync_push_log where created_at > now() - interval '7 days'": { rows: [{ accepted: "0", conflicts: "0", unchanged: "0" }] } });
  assert.match((await collectSyncStats(empty, ["pushes"]))[0].notes[0], /Noch keine Daten/);

  const since = new Date("2026-11-25T07:00:00Z");
  const busy = mockPool({
    "from sync_push_log where created_at > now() - interval '7 days'": { rows: [{ accepted: "90", conflicts: "5", unchanged: "5", accounts: "3", avg_bytes: "2048", total_bytes: "204800", since }] },
    "left(account_id::text, 8)": { rows: [{ id: "c13f4770", pushes: "80", conflicts: "1", unchanged: "2", devices: "3", bytes: "102400", first_at: since, last_at: new Date("2026-11-25T09:30:00Z"), peak_hour: "40" }] },
  });
  const [result] = await collectSyncStats(busy, ["pushes"]);
  const text = Object.fromEntries(result.facts.map((entry) => [entry.label, entry.text]));
  assert.equal(text["Pushes"], "100 von 3 Accounts");
  assert.equal(text["Konflikte (409)"], "5 = 5,0 %");
  assert.deepEqual(result.tables[0].rows[0], ["c13f4770", "80", "40", "1", "2", "3", "100,0 KB", "07:00 → 09:30"]);
  assert.ok(!busy.statements.some((sql) => /email/i.test(sql)));
});

test("the admin panel asks for account names and a load level, the script keeps the short ids", async () => {
  const since = new Date("2026-11-25T07:00:00Z");
  const rows = [
    { id: "aaaaaaaa", email: "max@example.com", pushes: "300", conflicts: "0", unchanged: "1", devices: "1", bytes: "1024", first_at: since, last_at: since, peak_hour: "172" },
    { id: "bbbbbbbb", email: "lena@example.com", pushes: "80", conflicts: "0", unchanged: "1", devices: "1", bytes: "1024", first_at: since, last_at: since, peak_hour: "40", busy_hours: "2" },
    { id: "cccccccc", email: null, pushes: "5", conflicts: "0", unchanged: "0", devices: "1", bytes: "1024", first_at: since, last_at: since, peak_hour: "3" },
  ];
  const handlers = {
    "from sync_push_log where created_at > now() - interval '7 days'": { rows: [{ accepted: "385", conflicts: "0", unchanged: "2", accounts: "3", avg_bytes: "1024", total_bytes: "3072", since }] },
    "left(account_id::text, 8)": { rows },
  };
  const named = mockPool(handlers);
  const [result] = await collectSyncStats(named, ["pushes"], { withAccountNames: true });
  const [table] = result.tables;
  assert.deepEqual(table.columns.slice(0, 3), ["Account", "Stufe", "Pushes"]);
  assert.deepEqual(table.rows.map((row) => row[0]), ["max@example.com", "lena@example.com", "cccccccc"]);
  assert.deepEqual(table.rows.map((row) => row[1]), [
    { text: "sehr hoch", level: "flood" },
    { text: "hoch", level: "high" },
    { text: "normal", level: "ok" },
  ]);
  assert.equal(table.rows[0].length, table.columns.length);

  const plain = mockPool(handlers);
  const [short] = await collectSyncStats(plain, ["pushes"]);
  assert.equal(short.tables[0].columns[0], "ID");
  assert.ok(!plain.statements.some((sql) => /email/i.test(sql)));
});

test("a failing measurement is reported on its own while the others still run", async () => {
  const pool = mockPool({
    "select count(*) from accounts": new Error("database unavailable"),
    "jsonb_each": { rows: [{ key: "profiles", bytes: "2048", accounts: "2" }] },
  });
  const results = await collectSyncStats(pool, ["snapshots", "sections"]);
  assert.equal(results[0].error, "database unavailable");
  assert.deepEqual(results[1].tables[0].rows, [["profiles", "2,0 KB", "2"]]);
});
