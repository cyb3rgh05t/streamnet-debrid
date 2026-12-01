export const WEB_INSTALL_ID_KEY = "streamnet.web.presence.install-id";

// One id per browser profile, shared by the live status and the sync pushes (the backend uses it to tell
// which device a push came from).
export function getWebInstallId(): string | null {
  try {
    let installId = localStorage.getItem(WEB_INSTALL_ID_KEY);
    if (!installId) {
      installId = crypto.randomUUID();
      localStorage.setItem(WEB_INSTALL_ID_KEY, installId);
    }
    return installId;
  } catch {
    return null;
  }
}
