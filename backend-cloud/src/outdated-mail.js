// "Mail an Accounts mit alter App": the old apps (2.6.029/030) cannot update themselves and have no place to show a
// message from the server, so the admin writes to those accounts instead. Recipients are the accounts with an Android
// device below a chosen version that reported in the last 30 days (replaced devices do not count). The admin writes
// plain text; mail-templates.js puts it in the common layout. Goes out through Resend, one message per account
// (nobody sees another address).
import { supersededDefaultDays, supersededDeviceCondition } from "./cleanup-conditions.js";
import { compareVersions, parseVersion } from "./app-policy.js";

export const maxRecipients = 500;
export const maxSubjectLength = 150;
export const maxTextLength = 2000;
const batchSize = 50;
const placeholder = /\[(?:CODE|DOWNLOADER)[^\]]*\]/i;
const emailPattern = /^[^\s@<>"',;]+@[^\s@<>"',;]+\.[^\s@<>"',;]{2,}$/;
const missingTable = (error) => error?.code === "42P01";

export const defaultSubject = "StreamNet: Bitte die App aktualisieren";
export const defaultText = `Hallo,

deine StreamNet-App ist veraltet und kann sich nicht mehr selbst aktualisieren. Bitte installiere die neue Version einmal von Hand:

1. Die Downloader-App öffnen
2. Diesen Code eingeben: [CODE HIER EINTRAGEN]
3. Die neue Version laden und installieren

Danach aktualisiert sich die App wieder von selbst. Deine Daten bleiben erhalten.`;

export const mailReason = (version) =>
  `Diese Nachricht kommt von StreamNet Cloud, weil zu deinem Account eine App-Version unter ${version} angemeldet war.`;
export const mailFooter = (version) => `\n\n--\n${mailReason(version)}`;

// The admin's draft (version, subject, text) is kept in catalog_config, so no migration is needed and it survives a
// reload. Only the three fields are stored; nothing of it is sent anywhere before the admin presses a send button.
export const draftSettingId = "outdated-mail-draft";

export async function readDraft(pool) {
  try {
    const payload = (await pool.query("select payload from catalog_config where id = $1", [draftSettingId])).rows[0]?.payload;
    if (!payload) return null;
    return {
      version: parseVersion(payload.version) ? String(payload.version) : null,
      subject: typeof payload.subject === "string" ? payload.subject.slice(0, maxSubjectLength) : null,
      text: typeof payload.text === "string" ? payload.text.slice(0, maxTextLength) : null,
    };
  } catch {
    return null;
  }
}

/** Saves what is valid of the draft (a draft may still contain the code placeholder). Returns the stored draft. */
export async function saveDraft(pool, input) {
  const version = String(input?.version ?? "").trim();
  const draft = {
    version: parseVersion(version) ? version : null,
    subject: String(input?.subject ?? "").replace(/\s+/g, " ").trim().slice(0, maxSubjectLength),
    text: String(input?.text ?? "").replace(/\r\n?/g, "\n").slice(0, maxTextLength),
  };
  await pool.query(
    `insert into catalog_config (id, payload, revision, updated_at) values ($1, $2::jsonb, 1, now())
     on conflict (id) do update set payload = excluded.payload, revision = catalog_config.revision + 1, updated_at = now()`,
    [draftSettingId, JSON.stringify(draft)],
  );
  return draft;
}

export async function clearDraft(pool) {
  await pool.query("delete from catalog_config where id = $1", [draftSettingId]);
}

/** The cleaned input, or { error }. `version` is the first version that is fine; everything below it is written to. */
export function validateMailInput(input, { requireText = true } = {}) {
  const version = String(input?.version ?? "").trim();
  // eslint-disable-next-line no-control-regex
  const subject = String(input?.subject ?? "").replace(/[\u0000-\u001f\u007f]/g, " ").replace(/\s+/g, " ").trim();
  const text = String(input?.text ?? "").replace(/\r\n?/g, "\n").trim();
  if (!parseVersion(version)) return { error: "Die Version muss wie „2.6.031“ aussehen." };
  if (requireText) {
    if (!subject) return { error: "Bitte einen Betreff eintragen." };
    if (subject.length > maxSubjectLength) return { error: `Der Betreff darf höchstens ${maxSubjectLength} Zeichen haben.` };
    if (!text) return { error: "Bitte einen Text eintragen." };
    if (text.length > maxTextLength) return { error: `Der Text darf höchstens ${maxTextLength} Zeichen haben.` };
    // eslint-disable-next-line no-control-regex
    if (/[\u0000-\u0008\u000b-\u001f\u007f]/.test(text)) return { error: "Der Text enthält unzulässige Zeichen." };
    if (placeholder.test(text)) return { error: "Im Text steht noch der Platzhalter für den Downloader-Code. Bitte den Code eintragen." };
  }
  return { version, subject, text };
}

/** Accounts with a recently seen Android device below `version`: [{ accountId, email, devices, versions }]. */
export async function outdatedRecipients(pool, version) {
  const minimum = parseVersion(version);
  if (!minimum) return [];
  let rows;
  try {
    rows = (await pool.query(
      `select presence.account_id, accounts.email, presence.app_version
         from device_presence presence
         join accounts on accounts.id = presence.account_id
        where presence.platform = 'android' and presence.app_version is not null
          and presence.last_seen > now() - interval '30 days'
          and not (${supersededDeviceCondition("presence", "$1")})`,
      [supersededDefaultDays],
    )).rows;
  } catch (error) {
    if (missingTable(error)) return [];
    throw error;
  }
  const byAccount = new Map();
  for (const row of rows) {
    const shown = String(row.app_version).replace(/[-+].*$/, "");
    const parsed = parseVersion(shown);
    if (!parsed || compareVersions(parsed, minimum) >= 0) continue;
    const entry = byAccount.get(row.account_id) ?? { accountId: row.account_id, email: String(row.email || "").trim(), devices: 0, versions: new Set() };
    entry.devices += 1;
    entry.versions.add(shown);
    byAccount.set(row.account_id, entry);
  }
  return [...byAccount.values()]
    .filter((entry) => emailPattern.test(entry.email))
    .map((entry) => ({ ...entry, versions: [...entry.versions].sort() }));
}

export function summarize(recipients) {
  const versions = {};
  let devices = 0;
  for (const recipient of recipients) {
    devices += recipient.devices;
    for (const version of recipient.versions) versions[version] = (versions[version] ?? 0) + 1;
  }
  return { accounts: recipients.length, devices, versions };
}

/** Sends the messages in batches. Returns { sent, failed }; never includes anything of the provider's answer. */
export async function sendMessages({ fetchImpl = fetch, apiKey, from, messages, log = null }) {
  let sent = 0;
  let failed = 0;
  for (let start = 0; start < messages.length; start += batchSize) {
    const chunk = messages.slice(start, start + batchSize).map((message) => ({
      from, to: [message.to], subject: message.subject, text: message.text, ...(message.html ? { html: message.html } : {}),
    }));
    try {
      const response = await fetchImpl("https://api.resend.com/emails/batch", {
        method: "POST",
        headers: { Authorization: `Bearer ${apiKey}`, "Content-Type": "application/json" },
        body: JSON.stringify(chunk),
        redirect: "error",
        signal: AbortSignal.timeout(20_000),
      });
      if (response.ok) sent += chunk.length;
      else {
        failed += chunk.length;
        log?.warn?.({ status: response.status }, "mail batch was rejected");
      }
    } catch (error) {
      failed += chunk.length;
      log?.warn?.({ err: error?.name }, "mail batch failed");
    }
  }
  return { sent, failed };
}
