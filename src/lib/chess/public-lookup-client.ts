import { loadChessComGames as loadChessComServer, type ChessComLookup } from "./chesscom";
import { loadLichessGames as loadLichessServer, type LichessLookup } from "./lichess-games";

const PUBLIC_LOOKUP_ORIGIN = "https://villiance.vercel.app";

function isAndroidLoopbackApp(): boolean {
  if (typeof window === "undefined") return false;
  const port = Number(window.location.port);
  return window.location.hostname === "127.0.0.1" && port >= 17431 && port < 17461;
}

async function requestPublicLookup<T>(provider: "chesscom" | "lichess", username: string): Promise<T> {
  const response = await fetch(
    `${PUBLIC_LOOKUP_ORIGIN}/api/public/${provider}/${encodeURIComponent(username.trim())}`,
    { method: "GET", headers: { Accept: "application/json" }, cache: "no-store" },
  );
  if (!response.ok) throw new Error("The public lookup service did not answer.");
  return response.json() as Promise<T>;
}

export function loadChessComGames(input: { data: { username: string } }): Promise<ChessComLookup> {
  if (isAndroidLoopbackApp()) return requestPublicLookup<ChessComLookup>("chesscom", input.data.username);
  return loadChessComServer(input);
}

export function loadLichessGames(input: { data: { username: string } }): Promise<LichessLookup> {
  if (isAndroidLoopbackApp()) return requestPublicLookup<LichessLookup>("lichess", input.data.username);
  return loadLichessServer(input);
}
