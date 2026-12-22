// Sign-up with email confirmation (see migrations/025_pending_signups.sql): the data of a sign-up waits in
// pending_signups until the link in the mail is opened. Without that table (migration not run yet) every function
// reports "not available" and the sign-up works as before, so a deploy never locks anybody out.
import { escapeHtml } from "./mail-layout.js";

export const confirmationHours = 72;
export const resendCooldownSeconds = 60;
// Where the page after the confirmation sends the new account to.
const webPlayerUrl = "https://web.streamnet.live/";
const androidAppUrl = "https://github.com/cyb3rgh05t/streamnet-debrid/releases/latest";
const missingTable = (error) => error?.code === "42P01";

/** Stores (or replaces) the pending sign-up of an address. Returns false when the table does not exist yet. */
export async function savePendingSignup(pool, { email, emailNormalized, passwordHash, tokenHash, hours = confirmationHours }) {
  try {
    await pool.query(
      `insert into pending_signups (email, email_normalized, password_hash, token_hash, expires_at)
       values ($1, $2, $3, $4, now() + make_interval(hours => $5))
       on conflict (email_normalized) do update
          set email = excluded.email, password_hash = excluded.password_hash, token_hash = excluded.token_hash,
              expires_at = excluded.expires_at, last_sent_at = now(), created_at = now()`,
      [email, emailNormalized, passwordHash, tokenHash, hours],
    );
    return true;
  } catch (error) {
    if (missingTable(error)) return false;
    throw error;
  }
}

export async function findPendingSignup(pool, emailNormalized) {
  try {
    return (await pool.query("select id, email, password_hash from pending_signups where email_normalized = $1", [emailNormalized])).rows[0] ?? null;
  } catch (error) {
    if (missingTable(error)) return null;
    throw error;
  }
}

export async function deletePendingSignup(pool, tokenHash) {
  await pool.query("delete from pending_signups where token_hash = $1", [tokenHash]).catch(() => {});
}

/** A new link for an existing pending sign-up. False while the last mail is younger than the cooldown. */
export async function renewPendingSignup(pool, id, tokenHash, { hours = confirmationHours, cooldown = resendCooldownSeconds } = {}) {
  const result = await pool.query(
    `update pending_signups
        set token_hash = $2, expires_at = now() + make_interval(hours => $3), last_sent_at = now()
      where id = $1 and last_sent_at < now() - make_interval(secs => $4)
      returning id`,
    [id, tokenHash, hours, cooldown],
  );
  return result.rowCount > 0;
}

/**
 * The click on the link: creates the account and removes the pending row in one statement. An account that exists
 * already is left alone (the link then still counts as confirmed). Returns "confirmed", "expired" or "invalid".
 */
export async function confirmPendingSignup(pool, tokenHash) {
  let counts;
  try {
    counts = (await pool.query(
      `with pending as (
         delete from pending_signups where token_hash = $1 and expires_at > now()
         returning email, email_normalized, password_hash
       ), created as (
         insert into accounts (email, email_normalized, password_hash, password_hash_scheme)
         select email, email_normalized, password_hash, 'scrypt_v1' from pending
         on conflict (email_normalized) do nothing
         returning id
       )
       select (select count(*) from pending)::int as pending, (select count(*) from created)::int as created`,
      [tokenHash],
    )).rows[0];
  } catch (error) {
    if (missingTable(error)) return "invalid";
    throw error;
  }
  if (counts?.pending > 0) return "confirmed";
  const expired = await pool.query("select 1 from pending_signups where token_hash = $1", [tokenHash]);
  return expired.rowCount > 0 ? "expired" : "invalid";
}

const pages = {
  confirmed: {
    status: 200,
    title: "E-Mail bestätigt",
    english: ["Email confirmed", "Your StreamNet Cloud account is ready. You can sign in with your email address and password now, in the app or in the web player."],
    german: ["E-Mail bestätigt", "Dein StreamNet-Cloud-Konto ist angelegt. Du kannst dich jetzt mit E-Mail-Adresse und Passwort anmelden, in der App oder im Web-Player."],
  },
  expired: {
    status: 400,
    title: "Link abgelaufen",
    english: ["Link expired", "This link is no longer valid. Sign in with your email address and password and we send you a new one, or sign up again."],
    german: ["Link abgelaufen", "Dieser Link ist nicht mehr gültig. Melde dich mit E-Mail-Adresse und Passwort an, dann schicken wir dir einen neuen, oder registriere dich erneut."],
  },
  invalid: {
    status: 400,
    title: "Link ungültig",
    english: ["Link not valid", "This link is invalid or has been used already. If you confirmed your address before, just sign in."],
    german: ["Link ungültig", "Dieser Link ist ungültig oder wurde schon benutzt. Wenn du deine Adresse schon bestätigt hast, melde dich einfach an."],
  },
};

export function confirmationPage(result) {
  const page = pages[result] ?? pages.invalid;
  const accent = result === "confirmed" ? "#68d89b" : "#e5a209";
  const block = ([heading, text]) =>
    `<h2 style="margin:0 0 8px;font-size:18px;color:#f5f0e8">${escapeHtml(heading)}</h2><p style="margin:0 0 20px;line-height:1.6;color:#d8cfc2">${escapeHtml(text)}</p>`;
  const button = (href, label, primary) =>
    `<a href="${href}" style="display:block;padding:13px 16px;border-radius:10px;text-align:center;text-decoration:none;font-weight:700;font-size:15px;${primary ? "background:#e5a209;color:#17120f;border:1px solid #e5a209" : "background:#2a2318;color:#f5f0e8;border:1px solid #5a4620"}">${label}</a>`;
  // Where the new account goes next. Only after a successful confirmation: an expired or invalid link has nothing to open yet.
  const next = (webPlayer, androidApp) =>
    result === "confirmed"
      ? `<div style="display:grid;gap:10px;margin:0 0 22px">${button(webPlayerUrl, webPlayer, true)}${button(androidAppUrl, androidApp, false)}</div>`
      : "";
  // The same switch as on the sign-in page (EN | DE). German is the default; the choice of the sign-in page
  // ("streamnet:lang") is picked up, and the switch stores it.
  const switchStyle = `.lang-switch{display:inline-flex;align-items:center;gap:4px;background:rgba(255,255,255,.03);border:1px solid rgba(255,255,255,.08);border-radius:999px;padding:4px}.lang-btn{border:0;background:transparent;color:#b4a798;min-height:34px;min-width:54px;border-radius:999px;font-family:inherit;font-size:12px;font-weight:700;letter-spacing:.06em;text-transform:uppercase;cursor:pointer;padding:0 12px;transition:color .2s ease,background .2s ease}.lang-btn[aria-pressed="true"]{color:#17120f;background:linear-gradient(135deg,#e5a209,#ce8017)}.lang-btn:hover{color:#f4efe7}.lang-btn[aria-pressed="true"]:hover{color:#17120f}`;
  const switchButton = (lang, label) => `<button class="lang-btn" type="button" data-set-lang="${lang}" aria-pressed="false">${label}</button>`;
  const script = `(function(){var l="de";try{if(localStorage.getItem("streamnet:lang")==="en")l="en"}catch(e){}
function set(v){l=v;document.documentElement.lang=v;
document.querySelectorAll("[data-lang]").forEach(function(n){n.hidden=n.getAttribute("data-lang")!==v});
document.querySelectorAll("[data-set-lang]").forEach(function(b){b.setAttribute("aria-pressed",String(b.getAttribute("data-set-lang")===v))})}
document.querySelectorAll("[data-set-lang]").forEach(function(b){b.addEventListener("click",function(){var v=b.getAttribute("data-set-lang");try{localStorage.setItem("streamnet:lang",v)}catch(e){}set(v)})});
set(l)})();`;
  const html = `<!doctype html>
<html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex,nofollow"><title>${escapeHtml(page.title)} · StreamNet Cloud</title><style>${switchStyle}</style><noscript><style>[data-lang]{display:block!important}[data-lang][hidden]{display:block!important}</style></noscript></head>
<body style="margin:0;background:#0e0d0c;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif">
  <main style="max-width:520px;margin:0 auto;padding:24px 16px 48px">
    <div style="display:flex;justify-content:flex-end;margin-bottom:20px"><div class="lang-switch" role="group" aria-label="Language switch">${switchButton("en", "EN")}${switchButton("de", "DE")}</div></div>
    <img src="/assets/streamnet-cloud-logo.svg" alt="StreamNet Cloud" style="display:block;width:min(280px,80%);height:auto;margin:0 auto 28px">
    <section style="background:#1c1916;border:1px solid #3a2f18;border-top:3px solid ${accent};border-radius:12px;padding:30px 28px 12px">
      <div data-lang="de" lang="de">${block(page.german)}${next("Web-Player öffnen", "Android-App herunterladen")}</div>
      <div data-lang="en" lang="en" hidden>${block(page.english)}${next("Open web player", "Download Android app")}</div>
    </section>
  </main>
  <script>${script}</script>
</body></html>`;
  return { status: page.status, html };
}
/** GET /verify-email?token=… : the link of the confirmation mail. Nothing of the request is echoed back. */
export function registerConfirmationRoute(app, { pool, hashToken }) {
  app.get("/verify-email", async (request, reply) => {
    const token = String(request.query?.token ?? "").trim();
    const result = token && token.length <= 200 ? await confirmPendingSignup(pool, hashToken(token)) : "invalid";
    const page = confirmationPage(result);
    return reply
      .code(page.status)
      .header("Cache-Control", "no-store")
      .header("Referrer-Policy", "no-referrer")
      .header("X-Robots-Tag", "noindex")
      .type("text/html; charset=utf-8")
      .send(page.html);
  });
}
