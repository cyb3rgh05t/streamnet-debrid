// Read-only overview of the server configuration (.env) for the settings page. Secrets are only reported as set or not.
import { describeEnvironment } from "./server-settings.js";

export function registerSettingsRoutes(app, { authenticateAdmin, env = process.env }) {
  app.get("/admin-api/settings/overview", async (request, reply) => {
    await authenticateAdmin(request);
    reply.header("Cache-Control", "no-store");
    return { environment: describeEnvironment(env) };
  });
}
