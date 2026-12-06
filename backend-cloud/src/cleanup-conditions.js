// What "dead" means for the rows the clean-up removes. The automatic run (maintenance.js), the maintenance page and
// scripts/db-cleanup.js (through db-cleanup.js) and the version/sync statistics all use these, so they always agree.

// One lock for everything that cleans up: the automatic run, db-cleanup.js and the maintenance page of the admin
// panel never overlap.
export const maintenanceLockKey = 7_203_041;

export const deadLoginGraceDays = 7;
// A refresh needs "not revoked and not expired", so a login that is revoked or expired can never be used again.
export const deadLoginCondition = `(revoked_at is not null or expires_at <= now())
  and coalesce(revoked_at, expires_at) < now() - make_interval(days => $1)`;
// TV pairing codes live ten minutes, Discord and password-reset tokens less than an hour; every reader asks for
// "expires_at > now()". The login a TV receives is a row of account_sessions, never of these tables.
export const expiredPairingCondition = `expires_at < now() - interval '1 day'`;

export const supersededDefaultDays = 3;
/**
 * A device entry that was replaced by a newer one: the device has been silent for `days` days although another
 * device of the same kind (account, platform, device type, distribution) reported within that time. That is what a
 * reinstall or deleted app data looks like, because the app then creates a new install id. The entry comes back on
 * the next start of the app, so nothing is lost by hiding or removing it. `alias` is the device_presence row in
 * question, `param` the placeholder holding the number of days.
 */
export function supersededDeviceCondition(alias, param) {
  const days = `make_interval(days => ${param})`;
  return `${alias}.last_seen < now() - ${days}
    and exists (
      select 1 from device_presence newer
       where newer.account_id = ${alias}.account_id
         and newer.platform = ${alias}.platform
         and newer.device_type = ${alias}.device_type
         and coalesce(newer.distribution, '') = coalesce(${alias}.distribution, '')
         and newer.last_seen > ${alias}.last_seen
         and newer.last_seen >= now() - ${days}
    )`;
}
