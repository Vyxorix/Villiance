import { defineEventHandler, getRouterParam } from "h3";
import { allowLookup, clientRateLimitKey, fetchPublic, httpsUrl } from "../../../../../src/lib/chess/public-http";
import { preparePublicLookupResponse, publicLookupError } from "../../../../utils/public-lookup";

type LichessGame = {
  id?: string; variant?: string; speed?: string; status?: string; winner?: "white" | "black";
  createdAt?: number; lastMoveAt?: number;
  players?: {
    white?: { user?: { name?: string }; rating?: number };
    black?: { user?: { name?: string }; rating?: number };
  };
  pgn?: string;
};

function slim(game: LichessGame) {
  if (!game.pgn || !game.id || (game.variant && game.variant !== "standard")) return null;
  if (game.status === "aborted" || game.status === "noStart") return null;
  const result = game.winner === "white" ? "1-0" : game.winner === "black" ? "0-1" :
    game.status === "aborted" || game.status === "noStart" ? "—" : "½-½";
  return {
    id: game.id,
    white: game.players?.white?.user?.name || "White",
    black: game.players?.black?.user?.name || "Black",
    whiteRating: game.players?.white?.rating || 0,
    blackRating: game.players?.black?.rating || 0,
    result,
    timeClass: game.speed || "game",
    endTime: game.lastMoveAt || game.createdAt || 0,
    url: /^[a-zA-Z0-9]{8,12}$/.test(game.id) ? `https://lichess.org/${game.id}` : "",
    accuracy: null,
    pgn: game.pgn.length > 200_000 ? game.pgn.slice(0, 200_000) : game.pgn,
  };
}

export default defineEventHandler(async (event) => {
  preparePublicLookupResponse(event);
  const username = (getRouterParam(event, "username") ?? "").trim();
  if (!/^[a-z0-9][a-z0-9_-]{1,29}$/i.test(username)) {
    return publicLookupError("Enter a Lichess username.");
  }
  const clientKey = clientRateLimitKey(event.req.headers);
  if (!allowLookup(`ip:${clientKey}`, 40) || !allowLookup(`ip:${clientKey}:lichess:${username.toLowerCase()}`)) {
    return publicLookupError("Too many lookups. Wait a moment.");
  }
  const url = httpsUrl(
    `https://lichess.org/api/games/user/${encodeURIComponent(username)}?max=12&pgnInJson=true&clocks=false&evals=false&opening=true`,
    "lichess.org",
  );
  if (!url || !url.pathname.startsWith("/api/games/user/")) {
    return publicLookupError("Enter a Lichess username.");
  }
  try {
    const res = await fetchPublic(
      url.toString(), "lichess.org",
      { Accept: "application/x-ndjson", "User-Agent": "Villiance/1.0 (public game review)" },
      600_000,
    );
    if (!res) return publicLookupError("Lichess did not answer.");
    if (res.status === 404) return publicLookupError("No Lichess player with that username.");
    if (res.status !== 200) return publicLookupError("Lichess did not answer.");
    const games = res.body.split("\n").slice(0, 12).map((line) => line.trim()).filter(Boolean)
      .flatMap((line) => {
        try {
          const game = slim(JSON.parse(line) as LichessGame);
          return game ? [game] : [];
        } catch { return []; }
      });
    return { ok: true as const, username, games };
  } catch {
    return publicLookupError("Could not reach Lichess.");
  }
});
