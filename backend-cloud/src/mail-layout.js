// The look of every mail StreamNet Cloud sends: dark card, amber accent, the wordmark as text (mail programs do not
// show SVG logos), one block per language. Built from tables with inline styles because that is what mail programs
// (Outlook, Gmail, Apple Mail) render reliably. Everything that is not markup is escaped here, so callers pass plain
// text only. renderMail also returns the plain-text version of the same content.
const font = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif";
const colors = {
  page: "#0e0d0c",
  card: "#1c1916",
  line: "#3a2f18",
  text: "#f5f0e8",
  muted: "#9c8f7f",
  accent: "#e5a209",
  onAccent: "#17110a",
};

export function escapeHtml(value) {
  return String(value ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

// Line breaks inside a paragraph survive as <br> (Outlook ignores white-space: pre-line).
const paragraphHtml = (text) => escapeHtml(text).replace(/\r?\n/g, "<br>");

function wordmark(baseUrl) {
  if (baseUrl) {
    return `<img src="${escapeHtml(baseUrl)}/assets/streamnet-cloud-logo.png" width="280" alt="StreamNet Cloud" style="display:block;width:280px;max-width:100%;height:auto;border:0;font-family:${font};font-size:22px;font-weight:800;color:${colors.text}">`;
  }
  return `<span style="font-family:${font};font-size:26px;font-weight:800;letter-spacing:0.08em;color:${colors.text}">STREAM<span style="color:${colors.accent}">NET</span></span>
        <div style="font-family:${font};font-size:11px;font-weight:700;letter-spacing:0.32em;color:${colors.muted};margin-top:4px">CLOUD</div>`;
}

function clubLogo(baseUrl) {
  if (!baseUrl) return "";
  return `<img src="${escapeHtml(baseUrl)}/assets/streamnet-club-logo.png" width="150" alt="StreamNet Club" style="display:block;margin:0 auto 12px;width:150px;max-width:100%;height:auto;border:0;font-family:${font};font-size:13px;color:${colors.muted}">`;
}

function button({ label, url }, fallback = "") {
  return `<table role="presentation" cellpadding="0" cellspacing="0" border="0" style="margin:24px 0 8px">
          <tr><td bgcolor="${colors.accent}" style="background:${colors.accent};border-radius:8px">
            <a href="${escapeHtml(url)}" target="_blank" style="display:inline-block;padding:14px 28px;font-family:${font};font-size:15px;font-weight:700;color:${colors.onAccent};text-decoration:none;border-radius:8px">${escapeHtml(label)}</a>
          </td></tr>
        </table>
        <p style="margin:10px 0 0;font-family:${font};font-size:12px;line-height:1.6;color:${colors.muted}">${fallback ? `${escapeHtml(fallback)}<br>` : ""}<a href="${escapeHtml(url)}" target="_blank" style="color:${colors.accent};word-break:break-all">${escapeHtml(url)}</a></p>`;
}

function blockHtml(entry, index) {
  const divider = index > 0 ? `<div style="border-top:1px solid ${colors.line};margin:30px 0 28px"></div>` : "";
  const tag = entry.tag
    ? `<div style="font-family:${font};font-size:11px;font-weight:700;letter-spacing:0.18em;color:${colors.accent};margin:0 0 10px">${escapeHtml(entry.tag)}</div>`
    : "";
  const heading = entry.heading
    ? `<h1 style="margin:0 0 14px;font-family:${font};font-size:22px;line-height:1.3;font-weight:700;color:${colors.text}">${escapeHtml(entry.heading)}</h1>`
    : "";
  const paragraphs = (entry.paragraphs ?? [])
    .map((text) => `<p style="margin:0 0 14px;font-family:${font};font-size:15px;line-height:1.65;color:${colors.text}">${paragraphHtml(text)}</p>`)
    .join("\n        ");
  const action = entry.button ? button(entry.button, entry.fallback) : "";
  const small = entry.small
    ? `<p style="margin:16px 0 0;font-family:${font};font-size:13px;line-height:1.6;color:${colors.muted}">${paragraphHtml(entry.small)}</p>`
    : "";
  return `${divider}${tag}${heading}${paragraphs}${action}${small}`;
}

function blockText(entry) {
  const lines = [];
  if (entry.heading) lines.push(entry.heading, "");
  for (const text of entry.paragraphs ?? []) lines.push(text, "");
  if (entry.button) lines.push(`${entry.button.label}:`, entry.button.url, "");
  if (entry.small) lines.push(entry.small, "");
  return lines.join("\n").trimEnd();
}

/**
 * blocks: [{ tag?, heading?, paragraphs?: string[], button?: { label, url }, fallback?, small? }]
 * footer: a short line below the card (why the mail was sent). preheader: the preview text of the mail list.
 * Returns { html, text }.
 */
export function renderMail({ blocks, preheader = "", footer = "", lang = "en", baseUrl = "" }) {
  const base = String(baseUrl || "").replace(/\/+$/, "");
  const copyright = `© 2014 – ${new Date().getFullYear()}`;
  const body = blocks.map(blockHtml).join("\n        ");
  const footerHtml = footer
    ? `<p style="margin:0 0 6px;font-family:${font};font-size:12px;line-height:1.6;color:${colors.muted}">${paragraphHtml(footer)}</p>`
    : "";
  const html = `<!doctype html>
<html lang="${escapeHtml(lang)}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <meta name="color-scheme" content="dark light">
  <meta name="supported-color-schemes" content="dark light">
  <title>StreamNet Cloud</title>
</head>
<body style="margin:0;padding:0;background:${colors.page}">
  <div style="display:none;max-height:0;overflow:hidden;opacity:0;color:transparent;mso-hide:all">${escapeHtml(preheader)}</div>
  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" bgcolor="${colors.page}" style="background:${colors.page}">
    <tr><td align="center" style="padding:32px 12px">
      <table role="presentation" width="560" cellpadding="0" cellspacing="0" border="0" style="width:100%;max-width:560px">
        <tr><td align="center" style="padding:0 0 22px">
          ${wordmark(base)}
        </td></tr>
        <tr><td bgcolor="${colors.card}" style="background:${colors.card};border:1px solid ${colors.line};border-top:3px solid ${colors.accent};border-radius:12px;padding:32px 32px 30px">
        ${body}
        </td></tr>
        <tr><td align="center" style="padding:20px 12px 0">
          ${clubLogo(base)}${footerHtml}<p style="margin:0;font-family:${font};font-size:12px;line-height:1.6;color:${colors.muted}">${copyright}</p>
        </td></tr>
      </table>
    </td></tr>
  </table>
</body>
</html>`;
  const text = [
    blocks.map(blockText).join("\n\n----------------------------------------\n\n"),
    `\n-- \n${footer ? `${footer}\n` : ""}${copyright}`,
  ]
    .join("\n")
    .trimEnd();
  return { html, text };
}
