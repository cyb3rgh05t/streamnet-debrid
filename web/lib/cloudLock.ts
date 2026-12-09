import type { CloudLiveStatus } from "./cloudSyncEvents";

// Same meaning as the cloud lock in the Android app: closed green = signed in and live, closed yellow = signed in and
// (re)connecting, open grey = no cloud account in use, open red = signed in but the live connection keeps failing.
export type CloudLockState = "connected" | "connecting" | "offline" | "none";

export function cloudLockState(
  signedIn: boolean,
  live: CloudLiveStatus,
): CloudLockState {
  if (!signedIn) return "none";
  if (live === "connected") return "connected";
  if (live === "failed") return "offline";
  return "connecting";
}
