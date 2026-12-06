// Encrypts secrets that the admin panel stores in the database (IPTV panel key, TMDB key, mail key). The key is derived
// from JWT_SECRET, so the secrets are unreadable without it; if JWT_SECRET changes they have to be entered again.
import crypto from "node:crypto";

const secretKey = (jwtKey) =>
  crypto.createHash("sha256").update(Buffer.concat([Buffer.from("streamnet-iptv-panel:"), Buffer.from(jwtKey)])).digest();

export function encryptSecret(value, jwtKey) {
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv("aes-256-gcm", secretKey(jwtKey), iv);
  const body = Buffer.concat([cipher.update(String(value), "utf8"), cipher.final()]);
  return `v1:${Buffer.concat([iv, cipher.getAuthTag(), body]).toString("base64")}`;
}

/** The plain secret, or null when it is missing or was encrypted with another JWT_SECRET. */
export function decryptSecret(stored, jwtKey) {
  if (!stored || !String(stored).startsWith("v1:")) return null;
  try {
    const raw = Buffer.from(String(stored).slice(3), "base64");
    const decipher = crypto.createDecipheriv("aes-256-gcm", secretKey(jwtKey), raw.subarray(0, 12));
    decipher.setAuthTag(raw.subarray(12, 28));
    return Buffer.concat([decipher.update(raw.subarray(28)), decipher.final()]).toString("utf8");
  } catch {
    return null;
  }
}
