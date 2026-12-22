// The clean-up steps behind scripts/db-cleanup.js and the maintenance page of the admin panel. Both call
// runCleanup(), so they always agree on what a step does. A dry run (apply = false) executes every step inside one
// transaction that is rolled back at the end, which makes its numbers exactly those of the real run.
import crypto from "node:crypto";
import { deleteAccountData } from "./account-deletion.js";
import { applyAdminSnapshotMutation, orphanProfileData } from "./admin-snapshots.js";
import { deleteProfileHistory } from "./orphan-history.js";
import {
  deadLoginCondition,
  expiredPairingCondition,
  maintenanceLockKey,
  supersededDefaultDays,
  supersededDeviceCondition,
} from "./cleanup-conditions.js";
import { payloadUpdatedAtMillis } from "./snapshots.js";

export const cleanupDefaults = { sessionDays: 7, deviceDays: 30, supersededDays: supersededDefaultDays, eventDays: 7, orphanDays: 30, accountDays: 90 };
export const maxCleanupDays = 3650;
// Deleting an account cannot be undone, so the inactivity period has a floor: a mistyped 1 or 10 must not remove people
// who merely paused for a week or two.
export const minAccountDays = 30;

// `danger` steps never run by default and need an explicit typed confirmation in the admin panel.
export const cleanupSteps = [
  {
    key: "sessions",
    label: "Tote Logins",
    description: "Logins, die widerrufen oder abgelaufen sind. Jede Erneuerung eines Logins hinterlässt eine solche Zeile.",
    param: "sessionDays",
    paramLabel: "Tage tot",
    defaultOn: true,
    danger: false,
  },
  {
    key: "pairing",
    label: "Abgelaufene Einmal-Codes",
    description:
      "TV-Kopplungscodes (10 Minuten gültig), Discord-Logins und Passwort-Reset-Tokens, die seit mehr als einem Tag abgelaufen sind. Das ist nicht die Anmeldung eines Fernsehers: die steht bei den Logins und bleibt unberührt.",
    param: null,
    defaultOn: true,
    danger: false,
  },
  {
    key: "devices",
    label: "Lange stille Geräte",
    description: "Geräte, die sich lange nicht gemeldet haben, samt Live-Status und App-Start-Ereignissen. Sie erscheinen beim nächsten Start der App neu.",
    param: "deviceDays",
    paramLabel: "Tage still",
    defaultOn: true,
    danger: false,
  },
  {
    key: "superseded",
    label: "Ersetzte Geräte",
    description:
      "Geräte, die sich seit der Frist nicht gemeldet haben, obwohl ein neueres Gerät derselben Art (Account, Plattform, Gerätetyp) aktiv ist. Typisch nach einer Neuinstallation oder gelöschten App-Daten, weil die App dann eine neue Geräte-Id anlegt. Sie erscheinen beim nächsten Start der App neu.",
    param: "supersededDays",
    paramLabel: "Tage still",
    defaultOn: true,
    danger: false,
  },
  {
    key: "events",
    label: "Alte App-Start-Ereignisse",
    description: "Ereignisse, die älter als die Frist sind. Je Gerät bleibt das neueste.",
    param: "eventDays",
    paramLabel: "Tage alt",
    defaultOn: true,
    danger: false,
  },
  {
    key: "orphans",
    label: "Verwaiste Profildaten",
    description:
      "Daten von Profilen, die in der App gelöscht wurden (Löschmarkierung vorhanden) und seit der Frist unberührt sind. Daten ohne Löschmarkierung bleiben immer. Jeder betroffene Account bekommt eine neue Revision und einen Audit-Eintrag.",
    param: "orphanDays",
    paramLabel: "Tage gelöscht",
    defaultOn: false,
    danger: false,
  },
  {
    key: "accounts",
    label: "Inaktive Accounts löschen",
    description:
      "Accounts ohne Gerätemeldung, Login, Sync und Wiedergabe in der Frist werden samt allen Daten endgültig gelöscht (Frist mindestens 30 Tage). Der Probelauf listet jeden betroffenen Account mit E-Mail-Adresse. Das lässt sich nicht rückgängig machen.",
    param: "accountDays",
    paramLabel: "Tage inaktiv",
    minDays: minAccountDays,
    defaultOn: false,
    danger: true,
    confirmation: "ACCOUNTS LÖSCHEN",
  },
];
export const cleanupStepKeys = cleanupSteps.map((step) => step.key);

function requestError(message, statusCode = 400) {
  return Object.assign(new Error(message), { statusCode });
}

/** A whole number of days from `min` (default 1) to maxCleanupDays; `label` names the option in the error message. */
export function parseCleanupDays(value, fallback, label, min = 1) {
  if (value === undefined || value === null || value === "") return fallback;
  const days = Number(value);
  if (!Number.isInteger(days) || days < min || days > maxCleanupDays) {
    throw requestError(`${label} muss eine ganze Zahl von ${min} bis ${maxCleanupDays} sein`);
  }
  return days;
}

/** The text that has to be typed before the given steps may be applied, or null if no step needs it. */
export function requiredConfirmation(steps) {
  const dangerous = cleanupSteps.filter((step) => step.danger && steps.includes(step.key));
  // Deleting accounts is the stronger of the two, so its text covers a run that also logs devices out.
  return dangerous.find((step) => step.key === "accounts")?.confirmation ?? dangerous[0]?.confirmation ?? null;
}

const number = (value) => Number(value).toLocaleString("de-DE");
const kb = (bytes) => `${(Number(bytes) / 1024).toFixed(1)} KB`;

async function count(client, sql, params = []) {
  return (await client.query(sql, params)).rowCount;
}

async function firstAdminId(client) {
  const result = await client.query("select id from admin_accounts order by created_at limit 1");
  if (!result.rows[0]) throw new Error("Kein Admin-Konto vorhanden, für den Audit-Eintrag wird eines gebraucht");
  return result.rows[0].id;
}

function auditInsert(client, { adminId, accountId, operation, reason, details, revisionBefore, revisionAfter, actor }) {
  return client.query(
    `insert into admin_audit_logs (
       id, admin_id, account_id, operation, profile_id, reason,
       details, revision_before, revision_after, request_ip, user_agent
     ) values ($1, $2, $3, $4, null, $5, $6::jsonb, $7, $8, $9, $10)`,
    [
      crypto.randomUUID(), adminId, accountId, operation, reason, JSON.stringify(details),
      revisionBefore, revisionAfter, actor.requestIp ?? null, actor.userAgent,
    ],
  );
}

async function cleanOrphans(client, { actor, params }) {
  const rows = (await client.query("select account_id, payload from account_sync_snapshots")).rows;
  const options = { minAgeDays: params.orphanDays, now: Date.now() };
  const candidates = rows.filter((row) => orphanProfileData(row.payload, options).length > 0);
  const kept = rows.reduce((sum, row) => sum + orphanProfileData(row.payload).length - orphanProfileData(row.payload, options).length, 0);
  const keptNote = kept ? [`${number(kept)} ${kept === 1 ? "Profil bleibt" : "Profile bleiben"} unberührt: nicht ${params.orphanDays} Tage gelöscht oder ohne Löschmarkierung.`] : [];
  if (!candidates.length) return { facts: [], notes: ["Keine verwaisten Profildaten, die alt genug sind.", ...keptNote] };
  const adminId = actor.adminId ?? (await firstAdminId(client));
  const profiles = new Set();
  let entries = 0;
  let savedBytes = 0;
  let accounts = 0;
  const skipped = [];
  for (const { account_id: accountId } of candidates) {
    // Re-read under a row lock so a device push in between cannot be overwritten.
    const current = (await client.query(
      "select payload, revision from account_sync_snapshots where account_id = $1 for update",
      [accountId],
    )).rows[0];
    const orphans = orphanProfileData(current.payload, options);
    if (!orphans.length) continue;
    let nextPayload;
    try {
      nextPayload = applyAdminSnapshotMutation(current.payload, { operation: "cleanup_orphan_profiles", minAgeDays: params.orphanDays }, options.now);
    } catch (error) {
      skipped.push(`${String(accountId).slice(0, 8)} (${error.message})`);
      continue;
    }
    const revision = Number(current.revision);
    await client.query(
      `update account_sync_snapshots
          set payload = $2::jsonb, revision = $3,
              payload_updated_at = to_timestamp($4::double precision / 1000.0),
              source = 'admin', updated_at = now()
        where account_id = $1`,
      [accountId, JSON.stringify(nextPayload), revision + 1, payloadUpdatedAtMillis(nextPayload)],
    );
    await auditInsert(client, {
      adminId,
      accountId,
      operation: "cleanup_orphan_profiles",
      reason: "Wartung: Daten gelöschter Profile entfernt",
      details: { orphanProfiles: orphans.length, entries: orphans.reduce((sum, orphan) => sum + orphan.items, 0) },
      revisionBefore: revision,
      revisionAfter: revision + 1,
      actor,
    });
    // The Continue Watching rows of the deleted profiles go with them.
    await deleteProfileHistory(client, accountId, orphans.map((orphan) => orphan.id));
    accounts += 1;
    for (const orphan of orphans) {
      profiles.add(`${accountId}:${orphan.id}`);
      entries += orphan.items;
    }
    savedBytes += Buffer.byteLength(JSON.stringify(current.payload)) - Buffer.byteLength(JSON.stringify(nextPayload));
  }
  return {
    facts: [
      { key: "accounts", label: "Accounts mit verwaisten Profildaten", value: accounts },
      { key: "profiles", label: "Verwaiste Profile", value: profiles.size, text: `${number(profiles.size)} (${number(entries)} Einträge)` },
      { key: "savedBytes", label: "Snapshots schrumpfen um zusammen", value: savedBytes, text: kb(savedBytes) },
    ],
    notes: [...keptNote, ...(skipped.length ? [`Übersprungen: ${skipped.join(", ")}`] : [])],
  };
}

async function cleanAccounts(client, { params, apply, actor }) {
  const days = params.accountDays;
  if (!Number.isInteger(days) || days < minAccountDays) {
    throw requestError(`Inaktive Accounts werden erst ab ${minAccountDays} Tagen Inaktivität gelöscht.`);
  }
  const inactive = `
    from accounts a
   where a.created_at < now() - make_interval(days => $1)
     and not exists (select 1 from device_presence p where p.account_id = a.id and p.last_seen >= now() - make_interval(days => $1))
     and not exists (select 1 from account_sessions s where s.account_id = a.id
                      and (s.created_at >= now() - make_interval(days => $1) or (s.revoked_at is null and s.expires_at > now())))
     and not exists (select 1 from account_sync_snapshots n where n.account_id = a.id and n.updated_at >= now() - make_interval(days => $1))
     and not exists (select 1 from watch_history w where w.account_id = a.id and w.updated_at >= now() - make_interval(days => $1))`;
  const rows = (await client.query(
    `select a.id, a.email, a.email_normalized, a.created_at,
            (select revision from account_sync_snapshots n where n.account_id = a.id) as revision,
            (select max(updated_at) from account_sync_snapshots n where n.account_id = a.id) as last_sync
       ${inactive} order by a.created_at`,
    [days],
  )).rows;
  if (!rows.length) {
    return { facts: [], notes: [`Keine Accounts, die seit ${days} Tagen ohne Gerät, Login, Sync und Wiedergabe sind.`] };
  }
  // The preview names every account that would go, so a wrong number of days is noticed before it is applied.
  const listed = 100;
  const notes = rows.slice(0, listed).map(
    (row) => `${row.email}  angelegt ${row.created_at.toISOString().slice(0, 10)}  letzter Sync ${row.last_sync ? row.last_sync.toISOString().slice(0, 10) : "nie"}`,
  );
  if (rows.length > listed) notes.push(`… und ${rows.length - listed} weitere`);
  const facts = [{ key: "inactive", label: `Accounts ohne jede Aktivität seit ${days} Tagen`, value: rows.length }];
  if (!apply) return { facts, notes, hint: "Beim Ausführen werden sie samt allen Daten gelöscht." };
  const adminId = actor.adminId ?? (await firstAdminId(client));
  for (const row of rows) {
    await deleteAccountData(client, row);
    await auditInsert(client, {
      adminId,
      accountId: null,
      operation: "delete_account",
      reason: `Wartung: seit ${days} Tagen inaktiv`,
      details: { accountId: row.id, email: row.email },
      revisionBefore: Number(row.revision || 0),
      revisionAfter: Number(row.revision || 0),
      actor,
    });
  }
  facts.push({ key: "deleted", label: "Gelöscht", value: rows.length });
  return { facts, notes };
}

const stepRunners = {
  sessions: {
    title: ({ sessionDays }) => `Logins (widerrufen oder abgelaufen, seit mehr als ${sessionDays} Tagen)`,
    run: async (client, { params }) => ({
      facts: [{
        key: "rows",
        label: "Zeilen",
        value: await count(client, `delete from account_sessions where ${deadLoginCondition}`, [params.sessionDays]),
      }],
    }),
  },
  pairing: {
    title: () => "Abgelaufene Einmal-Codes (seit mehr als 1 Tag)",
    run: async (client) => ({
      facts: [
        { key: "tvPairings", label: "TV-Kopplungscodes (Einmal-Codes)", value: await count(client, `delete from tv_device_auth_sessions where ${expiredPairingCondition}`) },
        { key: "discordLogins", label: "Discord-Logins", value: await count(client, `delete from discord_auth_sessions where ${expiredPairingCondition}`) },
        { key: "passwordResets", label: "Passwort-Reset-Tokens", value: await count(client, `delete from password_reset_tokens where ${expiredPairingCondition}`) },
      ],
    }),
  },
  devices: {
    title: ({ deviceDays }) => `Geräte, die seit ${deviceDays} Tagen nicht gemeldet haben`,
    run: async (client, { params }) => ({
      facts: [
        {
          key: "events",
          label: "App-Start-Ereignisse dieser Geräte",
          value: await count(
            client,
            `delete from app_usage_events e using device_presence p
              where p.account_id = e.account_id and p.install_id = e.install_id
                and p.last_seen < now() - make_interval(days => $1)`,
            [params.deviceDays],
          ),
        },
        {
          key: "presence",
          label: "Geräteeinträge (Live-Status)",
          value: await count(client, "delete from device_presence where last_seen < now() - make_interval(days => $1)", [params.deviceDays]),
        },
        {
          key: "orphanEvents",
          label: "Ereignisse von Geräten ohne Live-Status, zuletzt vor mehr als der Frist gesehen",
          value: await count(
            client,
            `with newest as (
               select install_id, max(created_at) as last_event
                 from app_usage_events where coalesce(install_id, '') <> '' group by install_id
             )
             delete from app_usage_events e using newest n
              where e.install_id = n.install_id and n.last_event < now() - make_interval(days => $1)
                and not exists (select 1 from device_presence p where p.install_id = e.install_id)`,
            [params.deviceDays],
          ),
        },
      ],
    }),
  },
  superseded: {
    title: ({ supersededDays }) => `Ersetzte Geräte (seit ${supersededDays} Tagen still, neueres Gerät derselben Art aktiv)`,
    run: async (client, { params }) => ({
      facts: [
        {
          key: "events",
          label: "App-Start-Ereignisse dieser Geräte",
          value: await count(
            client,
            `delete from app_usage_events e using device_presence d
              where d.account_id = e.account_id and d.install_id = e.install_id
                and ${supersededDeviceCondition("d", "$1")}`,
            [params.supersededDays],
          ),
        },
        {
          key: "presence",
          label: "Geräteeinträge (Live-Status)",
          value: await count(client, `delete from device_presence d where ${supersededDeviceCondition("d", "$1")}`, [params.supersededDays]),
        },
      ],
    }),
  },
  events: {
    title: ({ eventDays }) => `Alte App-Start-Ereignisse (älter als ${eventDays} Tage, je Gerät bleibt das neueste)`,
    run: async (client, { params }) => ({
      facts: [{
        key: "rows",
        label: "Zeilen",
        value: await count(
          client,
          `with ranked as (
             select id, created_at, row_number() over (partition by install_id order by created_at desc, id desc) as rank
               from app_usage_events where coalesce(install_id, '') <> ''
           )
           delete from app_usage_events e using ranked r
            where e.id = r.id and r.rank > 1 and r.created_at < now() - make_interval(days => $1)`,
          [params.eventDays],
        ),
      }],
    }),
  },
  orphans: { title: ({ orphanDays }) => `Daten gelöschter Profile (seit ${orphanDays} Tagen gelöscht)`, run: cleanOrphans },
  accounts: { title: ({ accountDays }) => `Inaktive Accounts (seit ${accountDays} Tagen)`, run: cleanAccounts },
};

/**
 * Runs the chosen steps in one transaction. Every step sits behind a savepoint, so a failing one leaves no
 * half-done changes, the others carry on, and later steps see what earlier ones removed.
 *
 * `actor` is { adminId, userAgent, requestIp }: with an adminId (the admin panel) the whole run is also written to
 * the audit log; without one (the script) the first admin account is used where a step needs to log something.
 * Resolves to { apply, results: [{ key, title, ok, facts, notes, counts, error }], failed }.
 */
export async function runCleanup(pool, { steps, params = {}, apply = false, actor = {}, reason = null }) {
  const full = { ...cleanupDefaults, ...params };
  const chosen = cleanupStepKeys.filter((key) => steps.includes(key));
  const context = { params: full, apply, actor: { userAgent: "scripts/db-cleanup.js", ...actor } };
  const client = await pool.connect();
  try {
    await client.query("begin");
    const lock = await client.query("select pg_try_advisory_xact_lock($1) as locked", [maintenanceLockKey]);
    if (lock.rows[0]?.locked !== true) {
      throw requestError("Gerade läuft schon eine andere Wartung. Bitte gleich noch einmal versuchen.", 409);
    }
    const results = [];
    for (const key of chosen) {
      const runner = stepRunners[key];
      const title = runner.title(full);
      await client.query("savepoint step");
      try {
        const outcome = await runner.run(client, context);
        await client.query("release savepoint step");
        const facts = outcome.facts ?? [];
        results.push({
          key,
          title,
          ok: true,
          facts: facts.map(({ key: factKey, label, value, text }) => ({ key: factKey, label, value, text: text ?? number(value) })),
          notes: outcome.notes ?? [],
          hint: outcome.hint ?? null,
          counts: Object.fromEntries(facts.map((fact) => [fact.key, fact.value])),
        });
      } catch (error) {
        await client.query("rollback to savepoint step");
        results.push({ key, title, ok: false, facts: [], notes: [], hint: null, counts: {}, error: error.message });
      }
    }
    const failed = results.some((result) => !result.ok);
    if (apply && context.actor.adminId) {
      await auditInsert(client, {
        adminId: context.actor.adminId,
        accountId: null,
        operation: "maintenance_run",
        reason: reason || "Wartungsseite",
        details: {
          steps: chosen,
          params: Object.fromEntries(cleanupSteps.filter((s) => s.param && chosen.includes(s.key)).map((s) => [s.param, full[s.param]])),
          results: Object.fromEntries(results.map((result) => [result.key, result.ok ? result.counts : { error: result.error }])),
        },
        revisionBefore: 0,
        revisionAfter: 0,
        actor: context.actor,
      });
    }
    await client.query(apply ? "commit" : "rollback");
    return { apply, results, failed };
  } catch (error) {
    await client.query("rollback").catch(() => {});
    throw error;
  } finally {
    client.release();
  }
}
