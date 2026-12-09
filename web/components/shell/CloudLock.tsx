"use client";

import { Lock, LockOpen } from "lucide-react";
import { useApp } from "@/lib/store";
import { cloudLockState, type CloudLockState } from "@/lib/cloudLock";
import { localize } from "@/lib/i18n";

const texts: Record<CloudLockState, { de: string; en: string }> = {
  connected: {
    de: "Cloud verbunden: angemeldet, die Live-Verbindung steht.",
    en: "Cloud connected: signed in and the live connection is up.",
  },
  connecting: {
    de: "Cloud: die Verbindung wird gerade aufgebaut.",
    en: "Cloud: connecting.",
  },
  offline: {
    de: "Cloud nicht erreichbar: du bist angemeldet, aber die Live-Verbindung steht nicht.",
    en: "Cloud unreachable: you are signed in, but the live connection is down.",
  },
  none: {
    de: "Kein Cloud-Konto im Gebrauch.",
    en: "No cloud account in use.",
  },
};

export function CloudLock({ className = "" }: { className?: string }) {
  const { auth, cloudLive, settings, setToast } = useApp();
  const state = cloudLockState(Boolean(auth), cloudLive);
  const label = localize(
    settings.uiLanguage,
    texts[state].de,
    texts[state].en,
  );
  const Icon = state === "connected" || state === "connecting" ? Lock : LockOpen;
  return (
    <button
      type="button"
      className={`cloud-lock is-${state} ${className}`.trim()}
      aria-label={label}
      title={label}
      onClick={() => setToast(label)}
    >
      <Icon size={18} />
    </button>
  );
}
