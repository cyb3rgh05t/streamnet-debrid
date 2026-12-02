// Maintenance for data nothing reads any more. Without --apply it only reports what it would remove: all steps
// run inside one transaction that is rolled back at the end, so the numbers of a dry run are the numbers of the
// real run. A step that fails is undone on its own and the others carry on.
// Prints counts and short id prefixes only, never emails or content.
//
//   docker compose exec streamnet-backend node scripts/db-cleanup.js            (dry run)
//   docker compose exec streamnet-backend node scripts/db-cleanup.js --apply
//
// Steps (default: all except "accounts"; pick some with --only=sessions,pairing,devices,events,orphans,accounts):
//   sessions  logins that were revoked or expired (a refresh token rotation leaves one behind every time)
//   pairing   expired TV pairing codes, Discord logins and password reset tokens
//   devices   devices not seen for --device-days (default 30) together with their app-start events
//   events    old app-start events: only the newest per device is kept (--event-days, default 7)
//   orphans   data of deleted profiles inside the cloud snapshots (what "Verwaiste Profildaten entfernen" does)
//   duplicates  valid logins that repeat the same client, browser id and IP of the same account; the newest stays
//               (what "Ereignisse & Logins bereinigen" does). Only when asked for explicitly: two devices of one
//               account that look identical to the server count as one, the older one has to log in again.
//   accounts  inactive accounts, only when asked for explicitly (--account-days, default 90)
import crypto from "node:crypto";
import pg from "pg";
import { config } from "../src/config.js";
import { deleteAccountData } from "../src/account-deletion.js";
import { applyAdminSnapshotMutation, orphanProfileData } from "../src/admin-snapshots.js";
import { deadLoginCondition, expiredPairingCondition } from "../src/maintenance.js";
import { payloadUpdatedAtMillis } from "../src/snapshots.js";

const args = Object.fromEntries(
  process.argv.slice(2).map((arg) => {
    const [key, value] = arg.replace(/^--/, "").split("=");
    return [key, value ?? true];
  }),
);
const apply = args.apply === true;
const only = new Set(String(args.only ?? "sessions,pairing,devices,events,orphans").split(",").map((name) => name.trim()));
const numberArg = (name, fallback) => {
  const value = Number(args[name] ?? fallback);
  if (!Number.isInteger(value) || value < 1) throw new Error(`--${name} muss eine ganze Zahl ab 1 sein`);
  return value;
};
const sessionDays = numberArg("session-days", 7);
const deviceDays = numberArg("device-days", 30);
const eventDays = numberArg("event-days", 7);
const accountDays = numberArg("account-days", 90);
const knownSteps = ["sessions", "pairing", "devices", "events", "orphans", "duplicates", "accounts"];
for (const name of only) if (!knownSteps.includes(name)) throw new Error(`Unbekannter Schritt: ${name}`);

const { Pool } = pg;
const pool = new Pool({ connectionString: config.databaseUrl });
const number = (value) => Number(value).toLocaleString("de-DE");
const kb = (bytes) => `${(Number(bytes) / 1024).toFixed(1)} KB`;

const client = await pool.connect();

// Every step runs behind a savepoint, so a failing one leaves no half-done changes and the later ones still see
// what the earlier ones removed.
async function step(title, work) {
  await client.query("savepoint step");
  try {
    const lines = await work(client);
    await client.query("release savepoint step");
    console.log(`\n${title}`);
    for (const line of lines) console.log(`  ${line}`);
  } catch (error) {
    await client.query("rollback to savepoint step");
    console.log(`\n${title}\n  FEHLER: ${error.message} (dieser Schritt wurde zurückgenommen)`);
    process.exitCode = 1;
  }
}

async function removed(client, label, sql, params = []) {
  const result = await client.query(sql, params);
  return `${label}: ${number(result.rowCount)}`;
}

async function firstAdminId(client) {
  const result = await client.query("select id from admin_accounts order by created_at limit 1");
  if (!result.rows[0]) throw new Error("Kein Admin-Konto vorhanden, für den Audit-Eintrag wird eines gebraucht");
  return result.rows[0].id;
}

async function cleanOrphans(client) {
  const candidates = (await client.query("select account_id, payload from account_sync_snapshots")).rows
    .filter((row) => orphanProfileData(row.payload).length > 0);
  if (!candidates.length) return ["Keine verwaisten Profildaten gefunden."];
  const adminId = await firstAdminId(client);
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
    const orphans = orphanProfileData(current.payload);
    if (!orphans.length) continue;
    let nextPayload;
    try {
      nextPayload = applyAdminSnapshotMutation(current.payload, { operation: "cleanup_orphan_profiles" });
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
    await client.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, $3, 'cleanup_orphan_profiles', null, $4, $5::jsonb, $6, $7, null, 'scripts/db-cleanup.js')`,
      [
        crypto.randomUUID(),
        adminId,
        accountId,
        "Wartungsskript: Daten gelöschter Profile entfernt",
        JSON.stringify({ orphanProfiles: orphans.length, entries: orphans.reduce((sum, orphan) => sum + orphan.items, 0) }),
        revision,
        revision + 1,
      ],
    );
    accounts += 1;
    for (const orphan of orphans) {
      profiles.add(`${accountId}:${orphan.id}`);
      entries += orphan.items;
    }
    savedBytes += Buffer.byteLength(JSON.stringify(current.payload)) - Buffer.byteLength(JSON.stringify(nextPayload));
  }
  const lines = [
    `Accounts mit verwaisten Profildaten: ${number(accounts)}`,
    `Verwaiste Profile: ${number(profiles.size)} (${number(entries)} Einträge)`,
    `Snapshots schrumpfen um zusammen ${kb(savedBytes)}`,
  ];
  if (skipped.length) lines.push(`Übersprungen: ${skipped.join(", ")}`);
  return lines;
}

// Same rule as the account page's "Ereignisse & Logins bereinigen", for every account at once. The logins are
// revoked, not deleted; the "sessions" step (or the automatic maintenance) removes them after the grace period.
async function cleanDuplicateLogins(client) {
  const result = await client.query(
    `with ranked as (
       select id, account_id,
              row_number() over (
                partition by account_id, coalesce(client_type, ''), coalesce(device_type, ''),
                             coalesce(user_agent, ''), coalesce(request_ip, '')
                order by created_at desc, id desc
              ) as rank
         from account_sessions
        where revoked_at is null and expires_at > now()
     )
     update account_sessions s set revoked_at = now()
       from ranked r
      where s.id = r.id and r.rank > 1
     returning s.account_id`,
  );
  const accounts = new Set(result.rows.map((row) => row.account_id));
  const lines = [`Logins abgemeldet: ${number(result.rowCount)}`, `Betroffene Accounts: ${number(accounts.size)}`];
  if (result.rowCount) lines.push("Diese Geräte müssen sich einmal neu anmelden, falls sie wirklich eigene Geräte sind.");
  return lines;
}

async function cleanAccounts(client) {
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
    [accountDays],
  )).rows;
  if (!rows.length) return [`Keine Accounts, die seit ${accountDays} Tagen ohne Gerät, Login, Sync und Wiedergabe sind.`];
  const lines = [`Accounts ohne jede Aktivität seit ${accountDays} Tagen: ${number(rows.length)}`];
  for (const row of rows.slice(0, 20)) {
    lines.push(`  ${String(row.id).slice(0, 8)}  angelegt ${row.created_at.toISOString().slice(0, 10)}  letzter Sync ${row.last_sync ? row.last_sync.toISOString().slice(0, 10) : "nie"}`);
  }
  if (!apply) return [...lines, "Mit --apply --only=accounts werden sie samt allen Daten gelöscht."];
  const adminId = await firstAdminId(client);
  for (const row of rows) {
    await deleteAccountData(client, row);
    await client.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, null, 'delete_account', null, $3, $4::jsonb, $5, $5, null, 'scripts/db-cleanup.js')`,
      [
        crypto.randomUUID(),
        adminId,
        `Wartungsskript: seit ${accountDays} Tagen inaktiv`,
        JSON.stringify({ accountId: row.id, email: row.email }),
        Number(row.revision || 0),
      ],
    );
  }
  return [...lines, `Gelöscht: ${number(rows.length)}`];
}

try {
  await client.query("begin");
  console.log(apply ? "AUSFÜHRUNG – Änderungen werden gespeichert." : "TROCKENLAUF – es wird nichts verändert.");

  if (only.has("sessions")) {
    await step(`Logins (widerrufen oder abgelaufen, seit mehr als ${sessionDays} Tagen)`, async (client) => [
      await removed(
        client,
        "Zeilen",
        `delete from account_sessions where ${deadLoginCondition}`,
        [sessionDays],
      ),
    ]);
  }

  if (only.has("pairing")) {
    await step("Abgelaufene Kopplungen und Tokens (seit mehr als 1 Tag)", async (client) => [
      await removed(client, "TV-Kopplungen", `delete from tv_device_auth_sessions where ${expiredPairingCondition}`),
      await removed(client, "Discord-Logins", `delete from discord_auth_sessions where ${expiredPairingCondition}`),
      await removed(client, "Passwort-Reset-Tokens", `delete from password_reset_tokens where ${expiredPairingCondition}`),
    ]);
  }

  if (only.has("devices")) {
    await step(`Geräte, die seit ${deviceDays} Tagen nicht gemeldet haben`, async (client) => [
      await removed(
        client,
        "App-Start-Ereignisse dieser Geräte",
        `delete from app_usage_events e using device_presence p
          where p.account_id = e.account_id and p.install_id = e.install_id
            and p.last_seen < now() - make_interval(days => $1)`,
        [deviceDays],
      ),
      await removed(client, "Geräteeinträge (Live-Status)", "delete from device_presence where last_seen < now() - make_interval(days => $1)", [deviceDays]),
      await removed(
        client,
        "Ereignisse von Geräten ohne Live-Status, zuletzt vor mehr als der Frist gesehen",
        `with newest as (
           select install_id, max(created_at) as last_event
             from app_usage_events where coalesce(install_id, '') <> '' group by install_id
         )
         delete from app_usage_events e using newest n
          where e.install_id = n.install_id and n.last_event < now() - make_interval(days => $1)
            and not exists (select 1 from device_presence p where p.install_id = e.install_id)`,
        [deviceDays],
      ),
    ]);
  }

  if (only.has("events")) {
    await step(`Alte App-Start-Ereignisse (älter als ${eventDays} Tage, je Gerät bleibt das neueste)`, async (client) => [
      await removed(
        client,
        "Zeilen",
        `with ranked as (
           select id, created_at, row_number() over (partition by install_id order by created_at desc, id desc) as rank
             from app_usage_events where coalesce(install_id, '') <> ''
         )
         delete from app_usage_events e using ranked r
          where e.id = r.id and r.rank > 1 and r.created_at < now() - make_interval(days => $1)`,
        [eventDays],
      ),
    ]);
  }

  if (only.has("orphans")) await step("Verwaiste Profildaten in den Cloud-Snapshots", cleanOrphans);
  if (only.has("duplicates")) await step("Doppelte gültige Logins (der neueste je Client, Browser-Kennung und IP bleibt)", cleanDuplicateLogins);
  if (only.has("accounts")) await step(`Inaktive Accounts (seit ${accountDays} Tagen)`, cleanAccounts);

  await client.query(apply ? "commit" : "rollback");
  console.log(apply
    ? "\nFertig. Gelöschter Platz wird von PostgreSQL wiederverwendet; die Dateien schrumpfen erst nach VACUUM FULL."
    : "\nNichts verändert. Zum Ausführen denselben Befehl mit --apply wiederholen.");
} catch (error) {
  await client.query("rollback");
  throw error;
} finally {
  client.release();
  await pool.end();
}
