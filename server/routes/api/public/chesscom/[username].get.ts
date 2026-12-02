import { defineEventHandler, getRouterParam } from "h3";
import { allowLookup, chessComArchive, clientRateLimitKey, fetchPublic } from "../../../../../src/lib/chess/public-http";
import { preparePublicLookupResponse, publicLookupError } from "../../../../utils/public-lookup";

type Side = { username?: string; rating?: number; result?: string };
type RawGame = {
  uuid?: string; url?: string; pgn?: string; rules?: string; time_class?: string;
  end_time?: number; white?: Side; black?: Side;
  accuracies?: { white?: number; black?: number };
};

function scoreOf(white?: string, black?: string): string {
  if (white === "win") return "1-0";
  if (black === "win") return "0-1";
  if (["agreed", "repetition", "stalemate", "insufficient", "50move", "timevsinsufficient"].includes(white ?? "")) return "½-½";
  return "—";
}

function slim(game: RawGame) {
  if (!game.pgn || (game.rules && game.rules !== "chess")) return null;
  const accuracy =
    typeof game.accuracies?.white === "number" && typeof game.accuracies?.black === "number"
      ? { w: game.accuracies.white, b: game.accuracies.black }
      : null;
  return {
    id: game.uuid || game.url || game.pgn.slice(0, 40),
    white: game.white?.username || "White",
    black: game.black?.username || "Black",
    whiteRating: game.white?.rating || 0,
    blackRating: game.black?.rating || 0,
    result: scoreOf(game.white?.result, game.black?.result),
    timeClass: game.time_class || "game",
    endTime: game.end_time || 0,
    url: game.url?.startsWith("https://www.chess.com/") ? game.url : "",
    accuracy,
    pgn: game.pgn.length > 200_000 ? game.pgn.slice(0, 200_000) : game.pgn,
  };
}

export default defineEventHandler(async (event) => {
  preparePublicLookupResponse(event);
  const username = (getRouterParam(event, "username") ?? "").trim();
  if (!/^[a-z0-9][a-z0-9_-]{1,24}$/i.test(username)) {
    return publicLookupError("Enter a Chess.com username.");
  }
  const clientKey = clientRateLimitKey(event.req.headers);
  if (!allowLookup(`ip:${clientKey}`, 40) || !allowLookup(`ip:${clientKey}:chesscom:${username.toLowerCase()}`)) {
    return publicLookupError("Too many lookups. Wait a moment.");
  }

  const pub = (url: string) => fetchPublic(
    url,
    "api.chess.com",
    { Accept: "application/json", "User-Agent": "Villiance/1.0 (public game review)" },
    1_500_000,
  );

  try {
    const listed = await pub(`https://api.chess.com/pub/player/${encodeURIComponent(username)}/games/archives`);
    if (!listed) return publicLookupError("Chess.com did not answer.");
    if (listed.status === 404) return publicLookupError("No Chess.com player with that username.");
    if (listed.status !== 200) return publicLookupError("Chess.com did not answer.");
    const body = JSON.parse(listed.body) as { archives?: unknown };
    const months = (Array.isArray(body.archives) ? body.archives : [])
      .filter((item): item is string => typeof item === "string")
      .map((item) => chessComArchive(username, item))
      .filter((item): item is string => item !== null)
      .slice(-2).reverse();
    const games: NonNullable<ReturnType<typeof slim>>[] = [];
    for (const url of months) {
      const res = await pub(url);
      if (!res || res.status !== 200) continue;
      const month = JSON.parse(res.body) as { games?: RawGame[] };
      const rows = (month.games ?? []).map(slim)
        .filter((game): game is NonNullable<ReturnType<typeof slim>> => game !== null)
        .sort((a, b) => b.endTime - a.endTime);
      for (const game of rows) {
        if (games.length >= 12) break;
        games.push(game);
      }
      if (games.length >= 12) break;
    }
    return { ok: true as const, username, games };
  } catch {
    return publicLookupError("Could not reach Chess.com.");
  }
});
