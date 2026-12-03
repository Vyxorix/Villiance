import { isBoardTheme, isRoom, type BoardThemeId, type RoomId } from "./appearance";
import { CLOCKS, STRENGTHS } from "./play";
import type { CoachNote } from "./types";

const KEY = "brilliance.v1";

export type PersistedCoach = { i: number; uci: string; note: CoachNote };

export type Persisted = {
  version: 2;
  pgn: string;
  startFen: string;
  cursor: number;
  orientation: "w" | "b";
  playerColor: "w" | "b";
  mode: "play" | "analyze" | "study";
  engineOn: boolean;
  movetime: number;
  sound: boolean;
  showCoords: boolean;
  boardTheme: BoardThemeId;
  room: RoomId;
  customBg: string;
  screen: "home" | "board";
  coaches: PersistedCoach[];
  strength: number;
  clockMs: number;
  autoUpdate: boolean;
};

export const persistDefaults: Persisted = {
  version: 2,
  pgn: "",
  startFen: "",
  cursor: 0,
  orientation: "w",
  playerColor: "w",
  mode: "play",
  engineOn: true,
  movetime: 480,
  sound: true,
  showCoords: true,
  boardTheme: "sage",
  room: "paper",
  customBg: "#1a1c28",
  screen: "home",
  coaches: [],
  strength: 0,
  clockMs: 0,
  autoUpdate: true,
};

export function loadPersist(): Persisted {
  if (typeof window === "undefined") return persistDefaults;
  try {
    const raw = localStorage.getItem(KEY);
    if (!raw) return persistDefaults;
    const parsed = JSON.parse(raw) as Partial<Omit<Persisted, "version">> & { version?: number };
    if (parsed.version !== 1 && parsed.version !== 2) return persistDefaults;
    const merged = { ...persistDefaults, ...parsed, version: 2 as const };
    if (!isBoardTheme(merged.boardTheme)) merged.boardTheme = "sage";
    if (!isRoom(merged.room)) merged.room = "ink";
    if (!/^#[0-9a-fA-F]{6}$/.test(merged.customBg)) merged.customBg = persistDefaults.customBg;
    if (merged.screen !== "board" && merged.screen !== "home") merged.screen = "home";
    if (!Array.isArray(merged.coaches)) merged.coaches = [];
    if (!STRENGTHS.some((item) => item.elo === merged.strength)) merged.strength = 0;
    if (!CLOCKS.some((item) => item.ms === merged.clockMs)) merged.clockMs = 0;
    if (typeof merged.autoUpdate !== "boolean") merged.autoUpdate = true;
    return merged;
  } catch {
    return persistDefaults;
  }
}

export function savePersist(data: Persisted) {
  if (typeof window === "undefined") return;
  try {
    localStorage.setItem(KEY, JSON.stringify(data));
  } catch {
    /* private mode / quota */
  }
}
