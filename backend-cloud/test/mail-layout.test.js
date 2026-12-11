import assert from "node:assert/strict";
import test from "node:test";
import { renderMail } from "../src/mail-layout.js";
import { outdatedAppMail, passwordResetMail, verificationMail } from "../src/mail-templates.js";

test("everything that is not markup is escaped, in the page and in links", () => {
  const { html, text } = renderMail({
    preheader: "<b>vorschau</b>",
    blocks: [{ heading: "<script>alert(1)</script>", paragraphs: ["a <img src=x onerror=1> & b"], button: { label: "Go\"", url: "https://x.test/?a=1&b=\"2\"" }, small: "<i>klein</i>" }],
    footer: "<u>fuss</u>",
  });
  assert.ok(!/<script|<img|<i>|<u>|<b>/.test(html), html);
  assert.match(html, /&lt;script&gt;/);
  assert.match(html, /href="https:\/\/x\.test\/\?a=1&amp;b=&quot;2&quot;"/);
  // the plain-text part carries the real text
  assert.match(text, /<script>alert\(1\)<\/script>/);
  assert.match(text, /https:\/\/x\.test\/\?a=1&b="2"/);
});

test("the mail has the wordmark as text, the amber button and a preview line, and works without images", () => {
  const { html } = renderMail({ preheader: "Vorschau", blocks: [{ heading: "H", paragraphs: ["P"], button: { label: "Los", url: "https://x.test/a" } }] });
  assert.match(html, /STREAM<span[^>]*>NET<\/span>/);
  assert.match(html, /#e5a209/);
  assert.match(html, /Vorschau<\/div>/);
  assert.ok(!/<img|url\(/.test(html), "no images and no external styles");
  assert.match(html, /bgcolor="#e5a209"/, "button also works where CSS backgrounds are dropped");
});

test("line breaks inside a paragraph stay, and several blocks are separated", () => {
  const { html, text } = renderMail({ blocks: [{ paragraphs: ["eins\nzwei"] }, { paragraphs: ["drei"] }] });
  assert.match(html, /eins<br>zwei/);
  assert.match(html, /border-top:1px solid/);
  assert.match(text, /eins\nzwei/);
  assert.match(text, /----/);
});

test("the password mail and the confirmation mail carry their link and period in both languages", () => {
  const reset = passwordResetMail({ resetUrl: "https://cloud.test/?mode=recovery&token=abc", minutes: 30 });
  assert.match(reset.subject, /Reset your password \/ Passwort zurücksetzen/);
  for (const part of [reset.html, reset.text]) {
    assert.match(part, /30 minutes/);
    assert.match(part, /30 Minuten/);
    assert.match(part, /token=abc/);
  }
  const verify = verificationMail({ verifyUrl: "https://cloud.test/verify-email?token=xyz", hours: 72 });
  for (const part of [verify.html, verify.text]) {
    assert.match(part, /verify-email\?token=xyz/);
    assert.match(part, /3 days/);
    assert.match(part, /3 Tage/);
    assert.match(part, /Confirm email address/);
    assert.match(part, /E-Mail-Adresse bestätigen/);
  }
  assert.match(verificationMail({ verifyUrl: "https://x.test/", hours: 24 }).text, /1 day\b/);
  assert.match(verificationMail({ verifyUrl: "https://x.test/", hours: 24 }).text, /1 Tag\b/);
});

test("the mail to old apps keeps the admin's text, split into paragraphs, with no reason line and a 2014-to-now copyright", () => {
  const mail = outdatedAppMail({
    subject: "[Test] StreamNet: Bitte aktualisieren",
    body: "Hallo,\n\nbitte installiere die neue Version:\n1. Downloader öffnen\n2. Code 123 eingeben",
  });
  assert.equal(mail.subject, "[Test] StreamNet: Bitte aktualisieren");
  assert.match(mail.html, /<h1[^>]*>StreamNet: Bitte aktualisieren<\/h1>/, "the test prefix is not part of the heading");
  assert.match(mail.html, /Downloader öffnen<br>2\. Code 123 eingeben/);
  assert.match(mail.text, /Hallo,\n\nbitte installiere/);
  assert.ok(!/weil zu deinem Account|App-Version unter/.test(mail.html + mail.text));
  const copyright = `© 2014 – ${new Date().getFullYear()}`;
  assert.ok(mail.html.includes(`>${copyright}</p>`));
  assert.ok(mail.text.trimEnd().endsWith(copyright));
});

test("with a base address the mail shows the PNG logos from the server's /assets, escaped, and the reset mail derives it from its link", () => {
  const { html } = renderMail({ baseUrl: "https://cloud.test/", blocks: [{ heading: "H" }] });
  assert.match(html, /<img src="https:\/\/cloud\.test\/assets\/streamnet-cloud-logo\.png"[^>]*alt="StreamNet Cloud"/);
  assert.match(html, /<img src="https:\/\/cloud\.test\/assets\/streamnet-club-logo\.png"/);
  assert.ok(!html.includes("cloud.test//assets"), "no double slash");
  assert.match(renderMail({ baseUrl: 'https://x.test/"><b>', blocks: [{ heading: "H" }] }).html, /&quot;&gt;&lt;b&gt;/);
  assert.match(passwordResetMail({ resetUrl: "https://cloud.test/?mode=recovery&token=t", minutes: 30 }).html, /https:\/\/cloud\.test\/assets\/streamnet-cloud-logo\.png/);
  assert.match(verificationMail({ verifyUrl: "https://cloud.test/verify-email?token=t", hours: 72 }).html, /https:\/\/cloud\.test\/assets\/streamnet-cloud-logo\.png/);
  assert.match(outdatedAppMail({ subject: "S", body: "B", baseUrl: "https://cloud.test" }).html, /streamnet-cloud-logo\.png/);
});