// Admin routes for the mail to accounts with an old app (Einstellungen). Every send is logged without addresses.
import crypto from "node:crypto";
import {
  clearDraft, defaultSubject, defaultText, mailReason, maxRecipients, outdatedRecipients, readDraft, saveDraft, sendMessages, summarize,
  validateMailInput,
} from "./outdated-mail.js";
import { outdatedAppMail } from "./mail-templates.js";

const cooldownMs = 60_000;
const testAddress = /^[^\s@<>"',;]+@[^\s@<>"',;]+\.[^\s@<>"',;]{2,}$/;

export function registerOutdatedMailRoutes(app, { pool, authenticateAdmin, runtime, baseUrl = "", fetchImpl = fetch, now = Date.now }) {
  let lastSendAt = 0;

  const audit = (admin, request, operation, details) =>
    pool.query(
      `insert into admin_audit_logs (
         id, admin_id, account_id, operation, profile_id, reason,
         details, revision_before, revision_after, request_ip, user_agent
       ) values ($1, $2, null, $3, null, $4, $5::jsonb, 0, 0, $6, $7)`,
      [
        crypto.randomUUID(), admin.id, operation, "Mail an alte Apps", JSON.stringify(details), request.ip || null,
        String(request.headers["user-agent"] || "").slice(0, 500) || null,
      ],
    );

  const mailSettings = async () => {
    const { resendApiKey, emailFrom } = await runtime.get();
    return resendApiKey.value && emailFrom.value ? { apiKey: resendApiKey.value, from: emailFrom.value } : null;
  };
  const notConfigured = { error: "Der Mailversand ist nicht eingerichtet (Resend-Schlüssel und Absender unter Einstellungen)." };

  app.get("/admin-api/mail/outdated/defaults", async (request, reply) => {
    await authenticateAdmin(request);
    reply.header("Cache-Control", "no-store");
    // What the admin wrote last (autosaved while typing) wins over the built-in text.
    const draft = await readDraft(pool);
    return {
      subject: draft?.subject || defaultSubject,
      text: draft?.text || defaultText,
      version: draft?.version ?? null,
      saved: Boolean(draft),
      maxRecipients,
      configured: Boolean(await mailSettings()),
    };
  });

  app.put("/admin-api/mail/outdated/draft", async (request, reply) => {
    await authenticateAdmin(request);
    const draft = await saveDraft(pool, request.body ?? {}).catch((error) => {
      if (error?.code === "42P01") return null;
      throw error;
    });
    if (!draft) return reply.code(400).send({ error: "Der Entwurf konnte nicht gespeichert werden (Tabelle catalog_config fehlt)." });
    return { saved: true };
  });

  app.delete("/admin-api/mail/outdated/draft", async (request) => {
    await authenticateAdmin(request);
    await clearDraft(pool);
    return { subject: defaultSubject, text: defaultText, version: null, saved: false };
  });

  app.get("/admin-api/mail/outdated/preview", async (request, reply) => {
    await authenticateAdmin(request);
    reply.header("Cache-Control", "no-store");
    const input = validateMailInput({ version: request.query?.version }, { requireText: false });
    if (input.error) return reply.code(400).send({ error: input.error });
    const recipients = await outdatedRecipients(pool, input.version);
    // The admin sees who would get the mail (the same list the send uses), so nothing goes out to a surprise address.
    return {
      ...summarize(recipients),
      recipients: recipients.map(({ email, devices, versions }) => ({ email, devices, versions })).sort((a, b) => a.email.localeCompare(b.email)),
    }
  });

  app.post("/admin-api/mail/outdated/test", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    const input = validateMailInput(request.body ?? {});
    if (input.error) return reply.code(400).send({ error: input.error });
    const to = String(request.body?.to ?? "").trim();
    if (!testAddress.test(to)) return reply.code(400).send({ error: "Bitte eine gültige Adresse für die Testmail eintragen." });
    const settings = await mailSettings();
    if (!settings) return reply.code(400).send(notConfigured);
    const result = await sendMessages({
      fetchImpl, apiKey: settings.apiKey, from: settings.from, log: app.log,
      messages: [{ to, ...outdatedAppMail({ subject: `[Test] ${input.subject}`, body: input.text, reason: mailReason(input.version), baseUrl }) }],
    });
    await audit(admin, request, "catalog_outdated_mail_test", { version: input.version, sent: result.sent, failed: result.failed });
    if (result.failed) return reply.code(502).send({ error: "Die Testmail konnte nicht gesendet werden (Resend hat sie abgelehnt)." });
    return { sent: result.sent };
  });

  app.post("/admin-api/mail/outdated/send", async (request, reply) => {
    const admin = await authenticateAdmin(request);
    const input = validateMailInput(request.body ?? {});
    if (input.error) return reply.code(400).send({ error: input.error });
    const settings = await mailSettings();
    if (!settings) return reply.code(400).send(notConfigured);
    if (now() - lastSendAt < cooldownMs) return reply.code(429).send({ error: "Es wurde gerade erst gesendet. Bitte eine Minute warten." });
    const recipients = await outdatedRecipients(pool, input.version);
    if (!recipients.length) return reply.code(400).send({ error: "Es gibt keine Accounts mit einer Version unter dieser." });
    if (recipients.length > maxRecipients) return reply.code(400).send({ error: `Es wären ${recipients.length} Empfänger, erlaubt sind ${maxRecipients}. Bitte die Version enger fassen.` });
    // The admin confirmed a number in the dialog; if the list changed since, ask again.
    if (request.body?.expectedAccounts !== recipients.length) {
      return reply.code(409).send({ error: `Die Empfängerzahl hat sich geändert (jetzt ${recipients.length}). Bitte die Vorschau prüfen und erneut senden.`, accounts: recipients.length });
    }
    lastSendAt = now();
    const mail = outdatedAppMail({ subject: input.subject, body: input.text, reason: mailReason(input.version), baseUrl });
    const result = await sendMessages({
      fetchImpl, apiKey: settings.apiKey, from: settings.from, log: app.log,
      messages: recipients.map((recipient) => ({ to: recipient.email, ...mail })),
    });
    await audit(admin, request, "catalog_outdated_mail_send", { version: input.version, recipients: recipients.length, sent: result.sent, failed: result.failed });
    return { total: recipients.length, sent: result.sent, failed: result.failed };
  });
}
