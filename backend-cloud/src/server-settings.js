// What the admin panel's settings page shows about the server configuration (.env): which variables are set, never
// the secrets, and where each one can be changed.

const secretMask = null;

/**
 * where: "ui" = already changeable in the admin panel (view names the page), "possible" = could be moved there,
 * "env" = has to stay in .env (needed before the database is reachable, or too dangerous to change in a browser).
 */
const entries = [
  { key: "PUBLIC_BASE_URL", group: "Server", label: "Öffentliche Adresse", where: "env", note: "Wird für Links in E-Mails gebraucht und beim Start geprüft." },
  { key: "PORT", group: "Server", label: "Port", where: "env", fallback: "3000", note: "Der Port, auf dem der Server startet; ohne Neustart nicht änderbar." },
  { key: "DATABASE_URL", group: "Server", label: "Datenbank-Adresse", secret: true, where: "env", note: "Enthält das Datenbank-Passwort und wird gebraucht, bevor es eine Datenbank gibt." },
  { key: "JWT_SECRET", group: "Sicherheit", label: "Geheimer Schlüssel für Logins", secret: true, where: "env", note: "Signiert alle Logins und verschlüsselt den IPTV-Zugang. Wer ihn kennt, kann sich als Admin ausgeben." },
  { key: "CORS_ALLOWED_ORIGINS", group: "Sicherheit", label: "Erlaubte Web-Adressen (CORS)", where: "ui", fallback: "https://web.streamnet.live, http://localhost:3000, http://localhost:3001", note: "Welche Webseiten die API aus dem Browser aufrufen dürfen (der Web-Player). Die Apps brauchen das nicht. Im Panel änderbar (Karte „Server-Werte“); ein dort gespeicherter Wert hat Vorrang vor diesem." },
  { key: "ACCESS_TOKEN_TTL_SECONDS", group: "Logins", label: "Laufzeit Zugangs-Token (Sekunden)", where: "ui", fallback: "900", note: "Im Panel änderbar (Karte „Server-Werte“); ein dort gespeicherter Wert hat Vorrang." },
  { key: "REFRESH_TOKEN_TTL_DAYS", group: "Logins", label: "Laufzeit Login-Sitzung (Tage)", where: "ui", fallback: "30", note: "Im Panel änderbar (Karte „Server-Werte“); ein dort gespeicherter Wert hat Vorrang." },
  { key: "PASSWORD_RESET_TTL_MINUTES", group: "E-Mail", label: "Gültigkeit Passwort-Link (Minuten)", where: "ui", fallback: "30", note: "Im Panel änderbar (Karte „Server-Werte“); ein dort gespeicherter Wert hat Vorrang." },
  { key: "RESEND_API_KEY", group: "E-Mail", label: "Resend-Schlüssel (Mailversand)", secret: true, where: "ui", note: "Ohne ihn werden keine Passwort-Mails verschickt. Ein im Panel gespeicherter Schlüssel hat Vorrang vor diesem Wert." },
  { key: "EMAIL_FROM", group: "E-Mail", label: "Absender der Mails", where: "ui", fallback: "StreamNet Cloud <noreply@example.com>", note: "Ein im Panel gespeicherter Absender hat Vorrang vor diesem Wert." },
  { key: "TMDB_API_KEY", group: "Dienste", label: "TMDB-Schlüssel (Titel und Poster)", secret: true, where: "ui", note: "Ohne ihn zeigen die Zuletzt-gesehen-Listen nur Zahlen. Ein im Panel gespeicherter Schlüssel hat Vorrang vor diesem Wert." },
  { key: "MAINTENANCE_ENABLED", group: "Wartung", label: "Automatische Wartung", where: "ui", view: "maintenance", fallback: "an", note: "Der Schalter auf der Wartungsseite hat Vorrang vor diesem Wert." },
  { key: "LOG_LEVEL", group: "Logs", label: "Log-Stufe", where: "ui", fallback: "info", note: "Im Panel änderbar (Karte „Server-Werte“), gilt sofort und ohne Neustart; ein dort gespeicherter Wert hat Vorrang." },
  { key: "LOG_FILE", group: "Logs", label: "Logdatei", where: "env", note: "Ein Pfad im Container; hängt am eingebundenen Log-Ordner." },
  { key: "LOG_FILE_FREQUENCY", group: "Logs", label: "Logdatei: Wechsel", where: "env", fallback: "daily" },
  { key: "LOG_FILE_MAX_SIZE", group: "Logs", label: "Logdatei: Maximalgröße", where: "env", fallback: "10m" },
  { key: "LOG_FILE_RETAINED_COUNT", group: "Logs", label: "Logdatei: aufbewahrte Dateien", where: "env", fallback: "14" },
];

export function describeEnvironment(env = process.env) {
  return entries.map((entry) => {
    const raw = String(env[entry.key] ?? "").trim();
    return {
      key: entry.key,
      group: entry.group,
      label: entry.label,
      secret: Boolean(entry.secret),
      isSet: raw !== "",
      // A secret never leaves the server, not even in part.
      value: entry.secret ? secretMask : raw === "" ? null : raw,
      fallback: entry.fallback ?? null,
      where: entry.where,
      view: entry.view ?? null,
      note: entry.note ?? null,
    };
  });
}
