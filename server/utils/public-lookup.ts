import { setResponseHeader, type H3Event } from "h3";

export function preparePublicLookupResponse(event: H3Event): void {
  // These endpoints return only public chess games and accept no credentials.
  // The Android WebView runs on a loopback origin, so allow cross-origin GETs.
  setResponseHeader(event, "access-control-allow-origin", "*");
  setResponseHeader(event, "cache-control", "no-store");
  setResponseHeader(event, "content-type", "application/json; charset=utf-8");
}

export function publicLookupError(error: string) {
  return { ok: false as const, error };
}
