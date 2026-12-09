export async function deleteAccountData(client, account) {
  await client.query(
    "delete from tv_device_auth_sessions where account_id = $1",
    [account.id],
  );
  await client.query(
    "delete from app_usage_events where account_id = $1 or lower(email) = $2",
    [account.id, account.email_normalized],
  );
  // The mail history of this address (delivery reports, password-reset log) goes with the account. The tables exist
  // from migrations 026 and 027 on; asking first keeps a deletion working (and its transaction intact) before that.
  const history = (
    await client.query(
      "select to_regclass('public.mail_events') is not null as events, to_regclass('public.password_reset_log') is not null as resets",
    )
  ).rows[0];
  if (history?.events) {
    await client.query("delete from mail_events where recipient = $1", [account.email_normalized]);
  }
  if (history?.resets) {
    await client.query("delete from password_reset_log where email_normalized = $1", [account.email_normalized]);
  }
  const deletedAccount = await client.query(
    "delete from accounts where id = $1 returning id",
    [account.id],
  );
  if (!deletedAccount.rows[0])
    throw new Error("Account deletion did not remove the account");
}
