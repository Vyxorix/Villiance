import { useSyncExternalStore } from "react";
import {
  RELEASE_API,
  offer,
  parseRelease,
  shouldAutoCheck,
  type ParsedRelease,
} from "@/lib/updates";
import { useGame } from "@/store/game";

export type UpdatePhase = "idle" | "checking" | "current" | "available" | "downloading" | "ready" | "installing" | "error";

export type UpdateStatus = {
  phase: UpdatePhase;
  installedVersion: string;
  latestVersion: string;
  updateAvailable: boolean;
  autoCheck: boolean;
  bytes: number;
  total: number;
  message: string;
  inApp: boolean;
};

type NativeBridge = {
  isApp: () => boolean;
  status: () => string;
  setAutoCheck: (on: boolean) => void;
  maybeAutoCheck: () => void;
  checkNow: () => void;
  download: () => void;
  install: () => void;
};

const WEB_META = "villiance.update.meta";

const webIdle: UpdateStatus = {
  phase: "idle",
  installedVersion: "",
  latestVersion: "",
  updateAvailable: false,
  autoCheck: true,
  bytes: 0,
  total: 0,
  message: "The Android app checks GitHub when it opens. You can look up the latest release here.",
  inApp: false,
};

let status: UpdateStatus = webIdle;
const listeners = new Set<() => void>();
let listening = false;

function nativeBridge(): NativeBridge | null {
  if (typeof window === "undefined") return null;
  const bridge = (window as Window & { VillianceNative?: NativeBridge }).VillianceNative;
  if (!bridge || typeof bridge.isApp !== "function" || !bridge.isApp()) return null;
  return bridge;
}

function emit(next: UpdateStatus) {
  status = next;
  listeners.forEach((listener) => listener());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function useUpdateStatus(): UpdateStatus {
  return useSyncExternalStore(subscribe, () => status, () => webIdle);
}

export function startUpdateChecks() {
  const bridge = nativeBridge();
  if (bridge) {
    if (!listening && typeof window !== "undefined") {
      listening = true;
      window.addEventListener("villiance-update", (event) => {
        const detail = (event as CustomEvent<UpdateStatus>).detail;
        if (detail && typeof detail === "object") emit({ ...webIdle, ...detail, inApp: true });
      });
    }
    bridge.setAutoCheck(useGame.getState().autoUpdate);
    try {
      emit({ ...webIdle, ...JSON.parse(bridge.status()), inApp: true });
    } catch {
      emit({ ...webIdle, inApp: true, message: "Villiance checks GitHub for a newer version." });
    }
    bridge.maybeAutoCheck();
    return;
  }
  const saved = meta();
  if (saved.lastVersion) {
    emit({
      ...webIdle,
      latestVersion: saved.lastVersion,
      message: `Latest release is ${saved.lastVersion}. The Android app can download and install it.`,
    });
  }
  if (useGame.getState().autoUpdate) void checkForUpdates(false);
}

export function setUpdateAutoCheck(enabled: boolean) {
  useGame.getState().setAutoUpdate(enabled);
  const bridge = nativeBridge();
  if (bridge) {
    bridge.setAutoCheck(enabled);
    if (enabled) bridge.maybeAutoCheck();
    return;
  }
  emit({ ...status, autoCheck: enabled });
  if (enabled) void checkForUpdates(false);
}

export function checkForUpdates(manual: boolean) {
  const bridge = nativeBridge();
  if (bridge) {
    bridge.checkNow();
    return;
  }
  return checkOnWeb(manual);
}

export function downloadUpdate() {
  nativeBridge()?.download();
}

export function installUpdate() {
  nativeBridge()?.install();
}

function meta(): { lastOk: number; lastError: number; lastVersion: string } {
  if (typeof localStorage === "undefined") return { lastOk: 0, lastError: 0, lastVersion: "" };
  try {
    const parsed = JSON.parse(localStorage.getItem(WEB_META) || "{}") as {
      lastOk?: number;
      lastError?: number;
      lastVersion?: string;
    };
    return { lastOk: parsed.lastOk || 0, lastError: parsed.lastError || 0, lastVersion: parsed.lastVersion || "" };
  } catch {
    return { lastOk: 0, lastError: 0, lastVersion: "" };
  }
}

function saveMeta(patch: { lastOk?: number; lastError?: number; lastVersion?: string }) {
  const next = { ...meta(), ...patch };
  try {
    localStorage.setItem(WEB_META, JSON.stringify(next));
  } catch {
    /* ignore quota */
  }
}

async function checkOnWeb(manual: boolean) {
  const saved = meta();
  if (!manual && !shouldAutoCheck(useGame.getState().autoUpdate, saved.lastOk, saved.lastError, Date.now())) return;
  emit({ ...status, inApp: false, phase: "checking", message: "Checking GitHub for a newer version." });
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 15000);
  try {
    const response = await fetch(RELEASE_API, {
      signal: controller.signal,
      headers: { Accept: "application/vnd.github+json" },
    });
    if (!response.ok) throw new Error(String(response.status));
    const release = parseRelease(await response.json());
    applyWebRelease(release);
    if (release.problem || !release.asset) saveMeta({ lastError: Date.now() });
    else saveMeta({ lastOk: Date.now(), lastError: 0, lastVersion: release.version.replace(/^v/i, "") });
  } catch {
    saveMeta({ lastError: Date.now() });
    emit({
      ...status,
      inApp: false,
      phase: "error",
      updateAvailable: false,
      message: "Could not reach GitHub. Try again when you have a connection.",
    });
  } finally {
    clearTimeout(timer);
  }
}

function applyWebRelease(release: ParsedRelease) {
  if (release.problem || !release.asset) {
    emit({
      ...status,
      inApp: false,
      phase: "error",
      updateAvailable: false,
      message: release.problem || "The release information was not valid.",
    });
    return;
  }
  const version = release.version.replace(/^v/i, "");
  const compared = offer("0.0.0", release);
  emit({
    ...status,
    inApp: false,
    phase: compared > 0 ? "available" : "current",
    latestVersion: version,
    updateAvailable: false,
    message: `Latest release is ${version}. The Android app can download and install it.`,
  });
}
