export const presenceTimeoutSeconds = 90;

// The activity row also records platform and device type (migration 017), so a device that is later removed from the
// device list still shows up correctly in the admin charts. Before the migration has run the old statement is used,
// so the live status keeps working while a new backend image is rolled out ahead of its migration.
const presenceSql = (activityColumns, activityValues, onActivityConflict) => `
  with presence as (insert into device_presence
     (account_id, install_id, profile_id, platform, device_type,
      app_version, app_version_code, distribution, last_seen)
   values ($1, $2, $3, $4, $5, $6, $7, $8, now())
   on conflict (account_id, install_id) do update set
     profile_id = excluded.profile_id, platform = excluded.platform,
     device_type = excluded.device_type, app_version = excluded.app_version,
     app_version_code = excluded.app_version_code,
     distribution = excluded.distribution, last_seen = now()
     returning account_id, install_id)
   insert into device_activity_daily (activity_date, account_id, install_id${activityColumns})
   select (now() at time zone 'UTC')::date, account_id, install_id${activityValues} from presence
   on conflict (activity_date, account_id, install_id) ${onActivityConflict}`;

const currentPresenceSql = presenceSql(
  ", platform, device_type",
  ", $4::text, $5::text",
  // Only writes when the type changed, so the regular 30-second heartbeat does not rewrite the row.
  `do update set platform = excluded.platform, device_type = excluded.device_type
     where device_activity_daily.platform is distinct from excluded.platform
        or device_activity_daily.device_type is distinct from excluded.device_type`,
);
const legacyPresenceSql = presenceSql("", "", "do nothing");

export function registerPresenceRoutes(app, { pool, authenticatedAccount }) {
  app.post("/device-presence", {
    bodyLimit: 4096,
    schema: {
      body: {
        type: "object",
        additionalProperties: false,
        required: ["install_id", "platform", "device_type"],
        properties: {
          install_id: { type: "string", minLength: 1, maxLength: 200, pattern: "^[a-zA-Z0-9_-]+$" },
          profile_id: { type: ["string", "null"], maxLength: 200 },
          platform: { type: "string", enum: ["android", "web"] },
          device_type: { type: "string", minLength: 1, maxLength: 40 },
          app_version: { type: "string", maxLength: 80 },
          app_version_code: { type: ["integer", "null"], minimum: 0 },
          distribution: { type: "string", maxLength: 40 },
        },
      },
    },
  }, async (request, reply) => {
    reply.header("Cache-Control", "no-store");
    const account = await authenticatedAccount(request);
    const body = request.body;
    const values = [account.id, body.install_id, body.profile_id || null, body.platform,
      body.device_type, body.app_version || null, body.app_version_code ?? null,
      body.distribution || null];
    try {
      await pool.query(currentPresenceSql, values);
    } catch (error) {
      if (error?.code !== "42703") throw error;
      await pool.query(legacyPresenceSql, values);
    }
    return { ok: true, expires_in: presenceTimeoutSeconds };
  });
}
