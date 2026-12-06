import assert from "node:assert/strict";
import test from "node:test";
import { deleteProfileHistory, historyOrphans, mergeOrphanLists } from "../src/orphan-history.js";

const executor = (rows, log = []) => ({
  log,
  async query(sql, params) {
    log.push({ sql: sql.trim(), params });
    if (sql.includes("group by profile_id")) return { rows };
    if (sql.includes("delete from watch_history")) return { rowCount: 3 };
    return { rows: [] };
  },
});

const payload = { profiles: [{ id: "main" }] };

test("only profiles the snapshot does not know count as orphaned in the table", async () => {
  const db = executor([{ profile_id: "main", rows: 20 }, { profile_id: "gone", rows: 1 }]);
  assert.deepEqual(await historyOrphans(db, "acc", payload), [{ id: "gone", rows: 1 }]);
});

test("without any profile in the snapshot nothing is orphaned, and rows without a profile are never selected", async () => {
  const db = executor([{ profile_id: "gone", rows: 1 }]);
  assert.deepEqual(await historyOrphans(db, "acc", { profiles: [] }), []);
  assert.deepEqual(await historyOrphans(db, "acc", null), []);
  assert.equal(db.log.length, 0, "no query without a profile list");
  await historyOrphans(db, "acc", payload);
  assert.match(db.log[0].sql, /profile_id is not null and profile_id <> '' and profile_id <> 'default'/);
});

test("rows are deleted by account and profile, and nothing is asked for an empty list", async () => {
  const db = executor([]);
  assert.equal(await deleteProfileHistory(db, "acc", []), 0);
  assert.equal(db.log.length, 0);
  assert.equal(await deleteProfileHistory(db, "acc", ["a", "a", "b"]), 3);
  assert.deepEqual(db.log[0].params, ["acc", ["a", "b"]]);
});

test("the snapshot's leftovers and the table's leftovers form one list", () => {
  assert.deepEqual(
    mergeOrphanLists([{ id: "a", items: 4 }, { id: "b", items: 1 }], [{ id: "b", rows: 7 }, { id: "c", rows: 2 }]),
    [
      { id: "a", items: 4, historyRows: 0 },
      { id: "b", items: 1, historyRows: 7 },
      { id: "c", items: 0, historyRows: 2 },
    ],
  );
  assert.deepEqual(mergeOrphanLists(undefined, []), []);
});
