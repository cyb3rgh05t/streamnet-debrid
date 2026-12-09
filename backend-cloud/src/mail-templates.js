// The mails of StreamNet Cloud, each as { subject, text, html }. English first, German below, like the password mail
// always was. The words live here, the look in mail-layout.js.
import { renderMail } from "./mail-layout.js";

// The mail's pictures come from the server's own /assets (baseUrl); without one the wordmark is plain text.
const originOf = (url) => {
  try {
    return new URL(url).origin;
  } catch {
    return "";
  }
};

export function passwordResetMail({ resetUrl, minutes }) {
  const { html, text } = renderMail({
    baseUrl: originOf(resetUrl),
    preheader: `Reset your StreamNet Cloud password / Passwort zurücksetzen. ${minutes} min.`,
    blocks: [
      {
        tag: "ENGLISH",
        heading: "Reset your password",
        paragraphs: [
          "Someone asked to reset the password of your StreamNet Cloud account. If that was you, choose a new password with the button below.",
        ],
        button: { label: "Choose a new password", url: resetUrl },
        fallback: "Button not working? Copy this link into your browser:",
        small: `This link is valid for ${minutes} minutes and can be used once. If you did not request this, you can ignore this email: your password stays as it is.`,
      },
      {
        tag: "DEUTSCH",
        heading: "Passwort zurücksetzen",
        paragraphs: [
          "Jemand hat angefordert, das Passwort deines StreamNet-Cloud-Kontos zurückzusetzen. Warst du das, wähle unten ein neues Passwort.",
        ],
        button: { label: "Neues Passwort wählen", url: resetUrl },
        fallback: "Der Knopf funktioniert nicht? Kopiere diesen Link in deinen Browser:",
        small: `Dieser Link ist ${minutes} Minuten gültig und kann nur einmal verwendet werden. Wenn du das nicht angefordert hast, kannst du diese E-Mail ignorieren: Dein Passwort bleibt unverändert.`,
      },
    ],
    footer: "Du bekommst diese Mail, weil für diese Adresse ein neues Passwort angefordert wurde.",
  });
  return { subject: "StreamNet Cloud: Reset your password / Passwort zurücksetzen", text, html };
}

export function verificationMail({ verifyUrl, hours }) {
  const days = hours % 24 === 0 ? hours / 24 : null;
  const english = days ? `${days} day${days === 1 ? "" : "s"}` : `${hours} hours`;
  const german = days ? (days === 1 ? "1 Tag" : `${days} Tage`) : `${hours} Stunden`;
  const { html, text } = renderMail({
    baseUrl: originOf(verifyUrl),
    preheader: "Confirm your email address to finish creating your StreamNet Cloud account. / Bestätige deine E-Mail-Adresse.",
    blocks: [
      {
        tag: "ENGLISH",
        heading: "Confirm your email address",
        paragraphs: [
          "Welcome to StreamNet Cloud! One last step: confirm that this address is yours, and your account is created.",
        ],
        button: { label: "Confirm email address", url: verifyUrl },
        fallback: "Button not working? Copy this link into your browser:",
        small: `This link is valid for ${english}. After that, sign in with your email address and password. If you did not sign up, ignore this email: nothing is created without your click.`,
      },
      {
        tag: "DEUTSCH",
        heading: "E-Mail-Adresse bestätigen",
        paragraphs: [
          "Willkommen bei StreamNet Cloud! Ein letzter Schritt: Bestätige, dass diese Adresse dir gehört, dann wird dein Konto angelegt.",
        ],
        button: { label: "E-Mail-Adresse bestätigen", url: verifyUrl },
        fallback: "Der Knopf funktioniert nicht? Kopiere diesen Link in deinen Browser:",
        small: `Der Link ist ${german} gültig. Danach meldest du dich in der App mit deiner E-Mail-Adresse und deinem Passwort an. Wenn du dich nicht registriert hast, ignoriere diese Mail: Ohne deinen Klick wird nichts angelegt.`,
      },
    ],
    footer: "Du bekommst diese Mail, weil sich jemand mit dieser Adresse bei StreamNet Cloud registriert hat.",
  });
  return { subject: "StreamNet Cloud: Confirm your email / E-Mail bestätigen", text, html };
}

/** The mail to accounts with an old app: the admin's text in the common layout, split into paragraphs at blank lines. */
export function outdatedAppMail({ subject, body, reason, baseUrl = "" }) {
  const paragraphs = String(body).split(/\n{2,}/).map((part) => part.trim()).filter(Boolean);
  const { html, text } = renderMail({
    baseUrl,
    preheader: String(paragraphs[0] ?? "").replace(/\s+/g, " ").slice(0, 110),
    blocks: [{ heading: subject.replace(/^\[Test\]\s*/i, ""), paragraphs }],
    footer: reason,
    lang: "de",
  });
  return { subject, text, html };
}
