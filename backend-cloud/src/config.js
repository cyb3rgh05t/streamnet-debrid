function required(name) {
  const value = process.env[name]?.trim();
  if (!value) throw new Error(`${name} is required`);
  return value;
}

export const config = {
  databaseUrl: required("DATABASE_URL"),
  jwtSecret: required("JWT_SECRET"),
  publicBaseUrl: required("PUBLIC_BASE_URL").replace(/\/+$/, ""),
  port: Number(process.env.PORT || 3000),
  accessTokenTtlSeconds: Number(process.env.ACCESS_TOKEN_TTL_SECONDS || 900),
  refreshTokenTtlDays: Number(process.env.REFRESH_TOKEN_TTL_DAYS || 30),
  // How long a refresh token that was just replaced still works, for a device that never received the new one.
  refreshReuseGraceSeconds: Number(process.env.REFRESH_REUSE_GRACE_SECONDS || 120),
  resendApiKey: process.env.RESEND_API_KEY?.trim() || "",
  emailFrom:
    process.env.EMAIL_FROM?.trim() || "StreamNet Cloud <noreply@example.com>",
  passwordResetTtlMinutes: Number(process.env.PASSWORD_RESET_TTL_MINUTES || 30),
  // Optional: titles and posters for the admin panel's "recently watched" lists. Without it only the counts show.
  tmdbApiKey: process.env.TMDB_API_KEY?.trim() || "",
  // Removes dead logins and expired pairing codes in the background (see src/maintenance.js). On unless set to "false".
  maintenanceEnabled: process.env.MAINTENANCE_ENABLED?.trim().toLowerCase() !== "false",
};
