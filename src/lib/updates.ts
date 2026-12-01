/** Same release rules the Android app uses, for the site and for tests. */

export const RELEASE_API = "https://api.github.com/repos/Vyxorix/Villiance/releases/latest";
export const AUTO_INTERVAL_MS = 12 * 60 * 60 * 1000;
export const ERROR_COOLDOWN_MS = 15 * 60 * 1000;
export const MAX_APK_BYTES = 80 * 1024 * 1024;

export type UpdateAsset = {
  name: string;
  url: string;
  digest: string;
  size: number;
};

export type ParsedRelease = {
  version: string;
  tag: string;
  asset: UpdateAsset | null;
  problem: string;
};

export function parseVersion(raw: string | null | undefined): number[] | null {
  if (!raw) return null;
  let text = raw.trim();
  if (text.startsWith("v") || text.startsWith("V")) text = text.slice(1).trim();
  const start = text.search(/\d/);
  if (start < 0) return null;
  text = text.slice(start);
  const end = text.search(/[^\d.]/);
  text = (end < 0 ? text : text.slice(0, end)).trim();
  if (!text || text.startsWith(".") || text.endsWith(".") || text.includes("..")) return null;
  const parts = text.split(".");
  if (parts.length === 0 || parts.length > 8) return null;
  const out: number[] = [];
  for (const part of parts) {
    if (!part || part.length > 6 || !/^\d+$/.test(part)) return null;
    out.push(Number(part));
  }
  return out;
}

/** Positive when `candidate` is newer. Null when either side is not a version. */
export function compareVersions(installed: string, candidate: string): number | null {
  const left = parseVersion(installed);
  const right = parseVersion(candidate);
  if (!left || !right) return null;
  const n = Math.max(left.length, right.length);
  for (let i = 0; i < n; i++) {
    const a = left[i] ?? 0;
    const b = right[i] ?? 0;
    if (a !== b) return b - a;
  }
  return 0;
}

export function shouldAutoCheck(enabled: boolean, lastOk: number, lastError: number, now: number): boolean {
  if (!enabled) return false;
  if (lastOk > 0 && now >= lastOk && now - lastOk < AUTO_INTERVAL_MS) return false;
  if (lastError > 0 && now >= lastError && now - lastError < ERROR_COOLDOWN_MS) return false;
  return true;
}

export function allowedDownloadUrl(url: string | null | undefined): boolean {
  if (!url || url.length > 2000) return false;
  if (/[\u0000-\u0020\u007f]/.test(url)) return false;
  let parsed: URL;
  try {
    parsed = new URL(url);
  } catch {
    return false;
  }
  if (parsed.protocol !== "https:") return false;
  if (parsed.username || parsed.password) return false;
  if (parsed.port && parsed.port !== "443") return false;
  const host = parsed.hostname.toLowerCase().replace(/\.$/, "");
  if (host === "github.com") return true;
  if (host === "objects.githubusercontent.com") return true;
  if (host === "release-assets.githubusercontent.com") return true;
  return host.endsWith(".githubusercontent.com") && !host.includes("..");
}

export function parseRelease(body: unknown): ParsedRelease {
  const invalid = (problem: string): ParsedRelease => ({ version: "", tag: "", asset: null, problem });
  if (!body || typeof body !== "object") return invalid("The release information was not valid.");
  const doc = body as Record<string, unknown>;
  if (doc.draft === true || doc.prerelease === true) {
    return invalid("The latest release is not a finished version.");
  }
  const tag = typeof doc.tag_name === "string" ? doc.tag_name : "";
  const name = typeof doc.name === "string" ? doc.name : "";
  const version = parseVersion(tag) ? tag : name;
  if (!parseVersion(version)) return invalid("The latest release had no version.");
  if (!Array.isArray(doc.assets)) return invalid("The latest release did not include an Android app.");
  const assets: UpdateAsset[] = [];
  for (const item of doc.assets) {
    if (!item || typeof item !== "object") continue;
    const asset = item as Record<string, unknown>;
    assets.push({
      name: typeof asset.name === "string" ? asset.name : "",
      url: typeof asset.browser_download_url === "string" ? asset.browser_download_url : "",
      digest: typeof asset.digest === "string" ? asset.digest : "",
      size: typeof asset.size === "number" ? asset.size : -1,
    });
  }
  const picked = pickApk(assets);
  if (!picked) return invalid("The latest release did not include an Android app.");
  if (picked.digest && !/^sha256:[0-9a-f]{64}$/i.test(picked.digest.trim())) {
    return invalid("The release checksum is not one Villiance can check.");
  }
  return { version, tag, asset: picked, problem: "" };
}

export function pickApk(assets: UpdateAsset[]): UpdateAsset | null {
  let fallback: UpdateAsset | null = null;
  for (const asset of assets) {
    if (!asset.name.toLowerCase().endsWith(".apk")) continue;
    if (!allowedDownloadUrl(asset.url)) continue;
    if (asset.size <= 0 || asset.size > MAX_APK_BYTES) continue;
    if (asset.name === "Villiance.apk") return asset;
    if (!fallback) fallback = asset;
  }
  return fallback;
}

export function offer(installedVersion: string, release: ParsedRelease): number {
  if (!release.asset || release.problem) return -1;
  const cmp = compareVersions(installedVersion, release.version);
  if (cmp === null) return -1;
  return cmp;
}
