// Rows of the server table watch_history that belong to a profile the account no longer has. The cloud snapshot knows
// which profiles exist; the table does not, so a deleted profile leaves its Continue Watching rows behind.

/** Profile ids of a snapshot payload. */
function profileIdsOf(payload) {
  const profiles = Array.isArray(payload?.profiles) ? payload.profiles : [];
  return new Set(profiles.map((profile) => String(profile?.id || "")).filter(Boolean));
}

/**
 * [{ id, rows }] for profile ids in the table that are not in the snapshot. Without any profile in the snapshot the
 * list itself is suspect, so nothing counts as orphaned then; rows without a profile (or the legacy "default") are
 * never touched.
 */
export async function historyOrphans(executor, accountId, payload) {
  const known = profileIdsOf(payload);
  if (!known.size) return [];
  const result = await executor.query(
    `select profile_id, count(*)::int as rows
       from watch_history
      where account_id = $1 and profile_id is not null and profile_id <> '' and profile_id <> 'default'
      group by profile_id`,
    [accountId],
  );
  return result.rows
    .filter((row) => !known.has(row.profile_id))
    .map((row) => ({ id: row.profile_id, rows: Number(row.rows) }));
}

/** Deletes the rows of the given profiles; returns how many went. */
export async function deleteProfileHistory(executor, accountId, profileIds) {
  const ids = [...new Set(profileIds.map(String).filter(Boolean))];
  if (!ids.length) return 0;
  const result = await executor.query(
    "delete from watch_history where account_id = $1 and profile_id = any($2::text[])",
    [accountId, ids],
  );
  return Number(result.rowCount ?? 0);
}

/** The snapshot's orphan list plus the profiles that only the table still knows: [{ id, items, historyRows }]. */
export function mergeOrphanLists(snapshotOrphans, historyOrphanRows) {
  const merged = new Map((snapshotOrphans ?? []).map((orphan) => [orphan.id, { id: orphan.id, items: orphan.items, historyRows: 0 }]));
  for (const orphan of historyOrphanRows) {
    const entry = merged.get(orphan.id) ?? { id: orphan.id, items: 0, historyRows: 0 };
    entry.historyRows = orphan.rows;
    merged.set(orphan.id, entry);
  }
  return [...merged.values()];
}
