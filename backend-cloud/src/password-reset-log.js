// The log of password resets for the admin panel (E-Mails > Passwort-Resets). The server writes one row per request
// (best effort: a missing table or a database hiccup never stops a password reset), the panel lists them and clears
// them on request. Nothing here is removed automatically.
import crypto from "node:crypto";

const missingTable = (error) => error?.code === "42P01";

/** outcome: "sent" | "mail_failed" | "unknown_account". Never throws. */
export async function recordReset(pool, { accountId = null, email, outcome, tokenId = null, expiresAt = null, log = null }) {
  try {
    await pool.query(
      `insert into password_reset_log (account_id, email_normalized, outcome, token_id, expires_at)
       values ($1, $2, $3, $4, $5)`,
      [accountId, email, outcome, tokenId, expiresAt],
    );
  } catch (error) {
    if (!missingTable(error)) log?.warn?.({ err: error?.name }, "password reset could not be logged");
  }
}

/** The link was used and the password changed. Never throws. */
export async function markResetCompleted(pool, tokenId, log = null) {
  try {
    await pool.query("update password_reset_log set completed_at = now() where token_id = $1 and completed_at is null", [tokenId]);
  } catch (error) {
    if (!missingTable(error)) log?.warn?.({ err: error?.name }, "password reset completion could not be logged");
  }
}

const statusSql = `case
  when outcome = 'unknown_account' then 'unknown'
  when outcome = 'mail_failed' then 'mail_failed'
  when completed_at is not null then 'completed'
  when expires_at > now() then 'open'
  else 'expired' end`;

export async function readResetLog(pool, limit = 50) {
  const view = { missing: false, counts: {}, rows: [] };
  try {
    const counts = (
      await pool.query(
        `select count(*)::int as total,
                count(*) filter (where requested_at > now() - interval '24 hours')::int as last24h,
                count(*) filter (where requested_at > now() - interval '7 days')::int as last7d,
                count(*) filter (where requested_at > now() - interval '7 days' and ${statusSql} = 'completed')::int as completed,
                count(*) filter (where ${statusSql} = 'open')::int as open,
                count(*) filter (where requested_at > now() - interval '7 days' and ${statusSql} = 'expired')::int as expired,
                count(*) filter (where requested_at > now() - interval '7 days' and ${statusSql} = 'unknown')::int as unknown,
                count(*) filter (where requested_at > now() - interval '7 days' and ${statusSql} = 'mail_failed')::int as "mailFailed"
           from password_reset_log`,
      )
    ).rows[0];
    view.counts = counts;
    view.rows = (
      await pool.query(
        `select id, email_normalized as email, ${statusSql} as status, requested_at as "requestedAt", completed_at as "completedAt"
           from password_reset_log order by requested_at desc limit $1`,
        [limit],
      )
    ).rows;
  } catch (error) {
    if (!missingTable(error)) throw error;
    view.missing = true;
  }
  return view;
}

export function registerPasswordResetLogRoutes(app, { pool, authenticateAdmin }) {
  app.get("/admin-api/mail/password-resets", async (request, reply) => {
    await authenticateAdmin(request);
    reply.header("Cache-Control", "no-store");
    return readResetLog(pool);
  });

  app.delete("/admin-api/mail/password-resets", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    let removed;
    try {
      removed = (await pool.query("delete from password_reset_log")).rowCount;
    } catch (error) {
      if (missingTable(error)) return reply.code(400).send({ error: "Die Migration 027_password_reset_log.sql ist noch nicht gelaufen (npm run migrate)." });
      throw error;
    }
    await pool.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, null, $3, null, $4, $5::jsonb, 0, 0, $6, $7)`,
      [
        crypto.randomUUID(), admin.id, "catalog_password_reset_log_clear", "Passwort-Reset-Verlauf", JSON.stringify({ removed }), request.ip || null,
        String(request.headers["user-agent"] || "").slice(0, 500) || null,
      ],
    );
    return readResetLog(pool);
  });
}
