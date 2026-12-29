import crypto from "node:crypto";

// A refresh revokes the login it was made with and issues the next one. If the answer never reaches the device
// (network cut, app killed, TV switched off), the device still holds the revoked token and the next refresh would sign
// it out. For a short time after a rotation the old token is therefore still accepted: it is answered with a further
// rotation of the login that replaced it. Logins revoked by an admin or a password reset have no replaced_by and are
// never accepted again.
export const defaultReuseGraceSeconds = 120;
const maxChainLength = 10;

/**
 * Rotates the login behind `tokenHash` inside the caller's transaction. Resolves to
 * { account, sessionId, clientType, deviceType, reused } or to { rejected: reason }, where reason is one of
 * "unknown", "expired", "revoked" (by an admin or a password reset) and "rotated" (replaced earlier than the grace).
 * `insertSession(id, { accountId, clientType, deviceType })` must insert the next login with that id.
 */
export async function rotateSession(client, { tokenHash, graceSeconds = defaultReuseGraceSeconds, insertSession }) {
  const accountColumns = "accounts.id, accounts.email, accounts.email_normalized";
  const sessionColumns = "s.id as session_id, s.client_type, s.device_type, s.revoked_at, s.replaced_by, s.expires_at > now() as alive";

  const found = (await client.query(
    `select ${accountColumns}, ${sessionColumns},
            s.revoked_at is not null and s.revoked_at > now() - make_interval(secs => $2) as in_grace
       from account_sessions s join accounts on accounts.id = s.account_id
      where s.refresh_token_hash = $1
        for update of s`,
    [tokenHash, graceSeconds],
  )).rows[0];
  if (!found) return { rejected: "unknown" };
  if (!found.alive) return { rejected: "expired" };

  let head = found;
  let reused = false;
  if (found.revoked_at) {
    if (!found.replaced_by) return { rejected: "revoked" };
    if (!found.in_grace) return { rejected: "rotated" };
    head = await currentHead(client, found.replaced_by);
    if (!head) return { rejected: "revoked" };
    reused = true;
  }

  const nextId = crypto.randomUUID();
  await insertSession(nextId, { accountId: found.id, clientType: found.client_type, deviceType: found.device_type });
  await client.query("update account_sessions set revoked_at = now(), replaced_by = $2 where id = $1", [head.session_id, nextId]);
  return {
    account: { id: found.id, email: found.email, email_normalized: found.email_normalized },
    sessionId: nextId,
    clientType: found.client_type,
    deviceType: found.device_type,
    reused,
  };
}

// Follows replaced_by to the login that is valid now. A chain that ends in a revoked or expired login (the
// device was signed out in between) leads nowhere.
async function currentHead(client, startId) {
  let id = startId;
  for (let hop = 0; hop < maxChainLength && id; hop += 1) {
    const row = (await client.query(
      `select id as session_id, revoked_at, replaced_by, expires_at > now() as alive
         from account_sessions where id = $1 for update`,
      [id],
    )).rows[0];
    if (!row || !row.alive) return null;
    if (!row.revoked_at) return row;
    id = row.replaced_by;
  }
  return null;
}
