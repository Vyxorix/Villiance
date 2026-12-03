import { useMemo } from "react";
import { Chess, DEFAULT_POSITION, type Square } from "chess.js";
import { create } from "zustand";
import { classifyFromLines, labelFromEvals, pickBrilliant } from "@/lib/chess/classify";
import { coachFromLines, planClipboard, refineCoach, type ThreatArrow } from "@/lib/chess/coach";
import { outcomeFromChess, type Outcome } from "@/lib/chess/play";
import type { AnalyzeResult } from "@/lib/chess/engine";
import { kingSquare, statusText, toUci, uciParts } from "@/lib/chess/helpers";
import { isBookMove, openingName, type OpeningLine } from "@/lib/chess/openings";
import { loadPersist, savePersist } from "@/lib/chess/persist";
import { playMoveSound, resumeAudio } from "@/lib/chess/sound";
import { STUDIES } from "@/lib/chess/studies";
import type { BoardThemeId, RoomId } from "@/lib/chess/appearance";
import type {
  BrilliantHint,
  Color,
  EngineLine,
  GameMode,
  PieceSymbol,
  Ply,
  PromotionPiece,
  Score,
  Square as Sq,
} from "@/lib/chess/types";

export type LineHint = { at: number; uci: string; san: string; pvSan: string[] };

export type Train = {
  name: string;
  sans: string[];
  color: Color;
  reveal: boolean;
  done: boolean;
  token: number;
};

export type PendingPromotion = { from: Sq; to: Sq };

export type Screen = "home" | "settings" | "board";

export function showSuggestions(s: {
  mode: GameMode;
  studyMiss: boolean;
  studySolved: boolean;
  trainLive?: boolean;
}): boolean {
  if (s.mode === "analyze") return true;
  if (s.mode === "study") {
    if (s.trainLive) return false;
    return s.studyMiss || s.studySolved;
  }
  return false;
}

type GameState = {
  startFen: string;
  plies: Ply[];
  cursor: number;
  orientation: Color;
  mode: GameMode;
  playerColor: Color;
  selected: Sq | null;
  dests: Sq[];
  pendingPromotion: PendingPromotion | null;
  engineOn: boolean;
  engineReady: boolean;
  thinking: boolean;
  lines: EngineLine[];
  evalScore: Score | null;
  brilliant: BrilliantHint | null;
  movetime: number;
  showCoords: boolean;
  sound: boolean;
  lastMove: { from: Sq; to: Sq } | null;
  opening: string | null;
  studyId: string | null;
  studySolved: boolean;
  studyMiss: boolean;
  importOpen: boolean;
  hoverDest: Sq | null;
  dragging: Sq | null;
  screen: Screen;
  settingsBack: "home" | "board";
  boardTheme: BoardThemeId;
  room: RoomId;
  customBg: string;
  startEval: Score | null;
  reviewOpen: boolean;
  reviewing: boolean;
  reviewProgress: number;
  reviewId: number;
  reportedAccuracy: { w: number; b: number } | null;
  advice: { fen: string; lines: EngineLine[] } | null;
  threat: ThreatArrow | null;
  lineHint: LineHint | null;
  strength: number;
  clockMs: number;
  autoUpdate: boolean;
  whiteMs: number;
  blackMs: number;
  outcome: Outcome | null;
  train: Train | null;
};

type GameActions = {
  hydrate: () => void;
  persistNow: () => void;
  chess: () => Chess;
  fen: () => string;
  turn: () => Color;
  newGame: (opts?: { color?: Color; mode?: GameMode; fen?: string }) => void;
  loadPgn: (pgn: string) => string | null;
  loadFen: (fen: string) => string | null;
  loadStudy: (id: string) => void;
  selectSquare: (sq: Sq) => void;
  tryMove: (from: Sq, to: Sq, promotion?: PieceSymbol) => boolean;
  choosePromotion: (piece: PromotionPiece) => void;
  cancelPromotion: () => void;
  goto: (cursor: number) => void;
  flip: () => void;
  takeback: () => void;
  playHint: () => void;
  setMode: (mode: GameMode) => void;
  setEngineOn: (on: boolean) => void;
  setMovetime: (ms: number) => void;
  setSound: (on: boolean) => void;
  setShowCoords: (on: boolean) => void;
  setEngineReady: (on: boolean) => void;
  applyAnalysis: (result: AnalyzeResult, fen: string) => void;
  setThinking: (on: boolean) => void;
  setImportOpen: (on: boolean) => void;
  setHoverDest: (sq: Sq | null) => void;
  setDragging: (sq: Sq | null) => void;
  setScreen: (screen: Screen) => void;
  openSettings: () => void;
  setBoardTheme: (theme: BoardThemeId) => void;
  setRoom: (room: RoomId) => void;
  setCustomBg: (hex: string) => void;
  setAutoUpdate: (on: boolean) => void;
  startVs: (color: Color | "random") => void;
  startSuggest: () => void;
  startStudies: () => void;
  startOpening: (line: OpeningLine, color: Color) => void;
  replyTrain: (token: number) => void;
  setReviewOpen: (open: boolean) => void;
  setThreat: (fen: string, threat: ThreatArrow | null) => void;
  applyClipboard: (text: string, replace: boolean) => string | null;
  revealLine: (plyIndex: number) => void;
  playSan: (san: string) => boolean;
  resign: () => void;
  tickClock: () => void;
  setStrength: (elo: number) => void;
  setClockMs: (ms: number) => void;
  canMove: (color: Color) => boolean;
  pgn: () => string;
};

function chessAt(startFen: string, plies: Ply[], cursor: number): Chess {
  const c = new Chess(startFen === DEFAULT_POSITION || !startFen ? undefined : startFen);
  for (let i = 0; i < cursor; i++) {
    const p = plies[i];
    c.move({ from: p.from, to: p.to, promotion: p.promotion });
  }
  return c;
}

function destsFor(chess: Chess, sq: Sq): Sq[] {
  return chess.moves({ square: sq, verbose: true }).map((m) => m.to);
}

function lastFromPlies(plies: Ply[], cursor: number) {
  if (cursor <= 0) return null;
  const p = plies[cursor - 1];
  return { from: p.from, to: p.to };
}

const initial: GameState = {
  startFen: DEFAULT_POSITION,
  plies: [],
  cursor: 0,
  orientation: "w",
  mode: "play",
  playerColor: "w",
  selected: null,
  dests: [],
  pendingPromotion: null,
  engineOn: true,
  engineReady: false,
  thinking: false,
  lines: [],
  evalScore: null,
  brilliant: null,
  movetime: 480,
  showCoords: true,
  sound: true,
  lastMove: null,
  opening: "Starting position",
  studyId: null,
  studySolved: false,
  studyMiss: false,
  importOpen: false,
  hoverDest: null,
  dragging: null,
  screen: "home",
  settingsBack: "home",
  boardTheme: "sage",
  room: "paper",
  customBg: "#1a1c28",
  autoUpdate: true,
  startEval: null,
  reviewOpen: false,
  reviewing: false,
  reviewProgress: 0,
  reviewId: 0,
  reportedAccuracy: null,
  advice: null,
  threat: null,
  lineHint: null,
  strength: 0,
  clockMs: 0,
  whiteMs: 0,
  blackMs: 0,
  outcome: null,
  train: null,
};

export const useGame = create<GameState & GameActions>((set, get) => ({
  ...initial,

  hydrate: () => {
    const saved = loadPersist();
    if (!saved.pgn && !saved.startFen) {
      set({
        movetime: saved.movetime,
        sound: saved.sound,
        showCoords: saved.showCoords,
        engineOn: saved.engineOn,
        boardTheme: saved.boardTheme,
        room: saved.room,
        customBg: saved.customBg,
        strength: saved.strength,
        clockMs: saved.clockMs,
        whiteMs: saved.clockMs,
        blackMs: saved.clockMs,
      });
      return;
    }
    try {
      const chess = new Chess(saved.startFen || undefined);
      if (saved.pgn) chess.loadPgn(saved.pgn);
      const verbose = chess.history({ verbose: true });
      const startFen = saved.startFen || DEFAULT_POSITION;
      const rebuilt = new Chess(startFen === DEFAULT_POSITION ? undefined : startFen);
      const plies: Ply[] = verbose.map((m) => {
        rebuilt.move({ from: m.from, to: m.to, promotion: m.promotion });
        return {
          san: m.san,
          from: m.from,
          to: m.to,
          promotion: m.promotion,
          uci: toUci(m.from, m.to, m.promotion),
          fenAfter: rebuilt.fen(),
        };
      });
      const coaches = saved.coaches ?? [];
      for (const savedCoach of coaches) {
        const ply = plies[savedCoach.i];
        if (ply && savedCoach.uci === ply.uci && savedCoach.note) ply.coach = savedCoach.note;
      }
      const cursor = Math.min(saved.cursor, plies.length);
      set({
        startFen,
        plies,
        cursor,
        orientation: saved.orientation,
        playerColor: saved.playerColor,
        mode: saved.mode,
        engineOn: saved.engineOn,
        movetime: saved.movetime,
        sound: saved.sound,
        showCoords: saved.showCoords,
        boardTheme: saved.boardTheme,
        room: saved.room,
        customBg: saved.customBg,
        lastMove: lastFromPlies(plies, cursor),
        opening: openingName(plies.slice(0, cursor).map((p) => p.san)),
        selected: null,
        dests: [],
        screen: saved.screen === "board" ? "board" : "home",
        advice: null,
        threat: null,
        strength: saved.strength,
        clockMs: saved.clockMs,
        autoUpdate: saved.autoUpdate,
        whiteMs: saved.clockMs,
        blackMs: saved.clockMs,
        outcome: null,
      });
    } catch {
      set({ movetime: saved.movetime, sound: saved.sound, showCoords: saved.showCoords, boardTheme: saved.boardTheme, room: saved.room, customBg: saved.customBg, autoUpdate: saved.autoUpdate });
    }
  },

  persistNow: () => {
    const s = get();
    savePersist({
      version: 2,
      pgn: s.pgn(),
      startFen: s.startFen === DEFAULT_POSITION ? "" : s.startFen,
      cursor: s.cursor,
      orientation: s.orientation,
      playerColor: s.playerColor,
      mode: s.mode,
      engineOn: s.engineOn,
      movetime: s.movetime,
      sound: s.sound,
      showCoords: s.showCoords,
      boardTheme: s.boardTheme,
      room: s.room,
      customBg: s.customBg,
      screen: s.screen === "board" || (s.screen === "settings" && s.settingsBack === "board") ? "board" : "home",
      coaches: s.plies.flatMap((ply, i) => (ply.coach ? [{ i, uci: ply.uci, note: ply.coach }] : [])),
      strength: s.strength,
      clockMs: s.clockMs,
      autoUpdate: s.autoUpdate,
    });
  },

  chess: () => chessAt(get().startFen, get().plies, get().cursor),
  fen: () => get().chess().fen(),
  turn: () => get().chess().turn(),
  pgn: () => {
    const s = get();
    const c = chessAt(s.startFen, s.plies, s.plies.length);
    return c.pgn();
  },

  canMove: (color) => {
    const s = get();
    const chess = s.chess();
    if (chess.isGameOver() || s.outcome) return false;
    if (chess.turn() !== color) return false;
    if (s.mode === "analyze" || s.mode === "study") return true;
    return color === s.playerColor;
  },

  newGame: (opts = {}) => {
    const color = opts.color ?? "w";
    const mode = opts.mode ?? "play";
    const fen = opts.fen || DEFAULT_POSITION;
    set({
      startFen: fen,
      plies: [],
      cursor: 0,
      orientation: color,
      playerColor: color,
      mode,
      selected: null,
      dests: [],
      pendingPromotion: null,
      lines: [],
      evalScore: null,
      brilliant: null,
      lastMove: null,
      opening: "Starting position",
      studyId: null,
      studySolved: false,
      studyMiss: false,
      train: null,
      hoverDest: null,
      dragging: null,
      startEval: null,
      reviewing: false,
      reviewProgress: 0,
      reviewId: get().reviewId + 1,
      reportedAccuracy: null,
      advice: null,
      threat: null,
      lineHint: null,
      whiteMs: get().clockMs,
      blackMs: get().clockMs,
      outcome: null,
    });
    get().persistNow();
  },

  loadPgn: (pgn) => {
    try {
      const chess = new Chess();
      chess.loadPgn(pgn);
      const verbose = chess.history({ verbose: true });
      const rebuilt = new Chess();
      const plies: Ply[] = verbose.map((m) => {
        rebuilt.move({ from: m.from, to: m.to, promotion: m.promotion });
        return {
          san: m.san,
          from: m.from,
          to: m.to,
          promotion: m.promotion,
          uci: toUci(m.from, m.to, m.promotion),
          fenAfter: rebuilt.fen(),
        };
      });
      set({
        startFen: DEFAULT_POSITION,
        plies,
        cursor: plies.length,
        mode: "analyze",
        selected: null,
        dests: [],
        pendingPromotion: null,
        lastMove: lastFromPlies(plies, plies.length),
        opening: openingName(plies.map((p) => p.san)),
        studyId: null,
        importOpen: false,
        screen: "board",
        startEval: null,
        reviewing: false,
        reviewProgress: 0,
        reviewId: get().reviewId + 1,
        reportedAccuracy: null,
        advice: null,
        threat: null,
        train: null,
      });
      get().persistNow();
      return null;
    } catch (err) {
      return err instanceof Error ? err.message : "Could not parse PGN";
    }
  },

  loadFen: (fen) => {
    try {
      const chess = new Chess(fen);
      set({
        startFen: chess.fen(),
        plies: [],
        cursor: 0,
        mode: "analyze",
        selected: null,
        dests: [],
        lastMove: null,
        opening: "Custom position",
        studyId: null,
        importOpen: false,
        screen: "board",
        startEval: null,
        reviewing: false,
        reviewProgress: 0,
        reviewId: get().reviewId + 1,
        reportedAccuracy: null,
        advice: null,
        threat: null,
        train: null,
      });
      get().persistNow();
      return null;
    } catch (err) {
      return err instanceof Error ? err.message : "Invalid FEN";
    }
  },

  loadStudy: (id) => {
    const study = STUDIES.find((s) => s.id === id);
    if (!study) return;
    const chess = new Chess(study.fen);
    set({
      startFen: chess.fen(),
      plies: [],
      cursor: 0,
      mode: "study",
      orientation: chess.turn(),
      playerColor: chess.turn(),
      selected: null,
      dests: [],
      lastMove: null,
      opening: study.title,
      studyId: id,
      studySolved: false,
      studyMiss: false,
      train: null,
      engineOn: true,
      startEval: null,
      reviewing: false,
      reviewProgress: 0,
      reviewId: get().reviewId + 1,
      reportedAccuracy: null,
    });
  },

  selectSquare: (sq) => {
    const s = get();
    const chess = s.chess();
    const piece = chess.get(sq);
    if (s.pendingPromotion) return;
    if (s.selected && s.dests.includes(sq)) {
      get().tryMove(s.selected, sq);
      return;
    }
    if (piece && get().canMove(piece.color) && piece.color === chess.turn()) {
      set({ selected: sq, dests: destsFor(chess, sq) });
      return;
    }
    set({ selected: null, dests: [] });
  },

  tryMove: (from, to, promotion) => {
    const s = get();
    const chess = s.chess();
    const piece = chess.get(from);
    if (!piece) return false;
    if (chess.isGameOver() || s.outcome) return false;
    if (s.train && !s.train.done && s.cursor === s.plies.length && chess.turn() !== s.train.color) return false;
    const legal = chess.moves({ square: from, verbose: true }).find((m) => m.to === to);
    if (!legal) {
      set({ selected: null, dests: [] });
      return false;
    }
    if (legal.promotion && !promotion) {
      const train = s.train;
      if (train && !train.done && s.cursor === s.plies.length && chess.turn() === train.color) {
        const expected = train.sans[s.cursor];
        const want = chess.moves({ verbose: true }).find((m) => m.san === expected);
        if (!want || want.from !== from || want.to !== to) {
          set({
            studyMiss: true,
            selected: null,
            dests: [],
            train: { ...train, reveal: true },
            lineHint: want
              ? { at: s.cursor, uci: toUci(want.from, want.to, want.promotion), san: expected ?? want.san, pvSan: [expected ?? want.san] }
              : null,
          });
          return false;
        }
      }
      set({ pendingPromotion: { from, to }, selected: from, dests: [to] });
      return true;
    }
    if (s.train && !s.train.done && s.cursor === s.plies.length && chess.turn() === s.train.color) {
      const expected = s.train.sans[s.cursor];
      const want = chess.moves({ verbose: true }).find((m) => m.san === expected);
      const same = want && want.from === from && want.to === to && (!want.promotion || want.promotion === promotion);
      if (!same) {
        set({
          studyMiss: true,
          selected: null,
          dests: [],
          pendingPromotion: null,
          train: { ...s.train, reveal: true },
          lineHint: want
            ? { at: s.cursor, uci: toUci(want.from, want.to, want.promotion), san: expected ?? want.san, pvSan: [expected ?? want.san] }
            : null,
        });
        return false;
      }
    }
    const beforeFen = chess.fen();
    let moved;
    try {
      moved = chess.move({ from, to, promotion });
    } catch {
      return false;
    }
    if (!moved) return false;

    const ply: Ply = {
      san: moved.san,
      from: moved.from,
      to: moved.to,
      promotion: moved.promotion,
      uci: toUci(moved.from, moved.to, moved.promotion),
      fenAfter: chess.fen(),
    };
    const sans = [...s.plies.slice(0, s.cursor).map((p) => p.san), ply.san];
    const known = s.advice?.fen === beforeFen ? s.advice.lines : [];
    const book = isBookMove(sans);
    if (known.length) ply.classification = classifyFromLines(beforeFen, ply.uci, known, book);
    else if (book) ply.classification = "book";
    if (s.mode === "analyze") ply.coach = coachFromLines(ply.san, ply.uci, known, book);

    let studySolved = s.studySolved;
    let studyMiss = s.studyMiss;
    if (s.mode === "study" && s.train && !s.train.done && s.cursor === s.plies.length) {
      studyMiss = false;
      studySolved = s.cursor + 1 >= s.train.sans.length;
      ply.classification = "book";
    } else if (s.mode === "study" && s.studyId && s.cursor === 0 && s.plies.length === 0) {
      const study = STUDIES.find((st) => st.id === s.studyId);
      if (study) {
        if (ply.uci === study.solution || ply.uci.startsWith(study.solution)) {
          studySolved = true;
          ply.classification = "brilliant";
        } else {
          studyMiss = true;
        }
      }
    }

    if (s.sound) {
      resumeAudio();
      const over = chess.isGameOver();
      const kind =
        ply.classification === "brilliant"
          ? "brilliant"
          : over
            ? "gameover"
            : chess.inCheck()
              ? "check"
              : moved.isCapture()
                ? "capture"
                : "move";
      playMoveSound(kind);
    }

    set({
      plies: [...s.plies.slice(0, s.cursor), ply],
      cursor: s.cursor + 1,
      selected: null,
      dests: [],
      pendingPromotion: null,
      lastMove: { from: moved.from, to: moved.to },
      opening: s.train ? s.train.name : openingName(sans),
      studySolved,
      studyMiss,
      train: s.train
        ? {
            ...s.train,
            reveal: false,
            done: s.train.done || (s.cursor === s.plies.length && s.cursor + 1 >= s.train.sans.length),
          }
        : s.train,
      lineHint: s.train ? null : s.lineHint,
      dragging: null,
      hoverDest: null,
      outcome: s.mode === "play" ? outcomeFromChess(chess, s.playerColor) : null,
    });
    get().persistNow();
    if (s.train && !s.train.done && s.cursor + 1 < s.train.sans.length) {
      const token = s.train.token;
      setTimeout(() => get().replyTrain(token), 280);
    }
    return true;
  },

  choosePromotion: (piece) => {
    const pending = get().pendingPromotion;
    if (!pending) return;
    get().tryMove(pending.from, pending.to, piece);
  },

  cancelPromotion: () => set({ pendingPromotion: null, selected: null, dests: [] }),

  goto: (cursor) => {
    const s = get();
    const next = Math.max(0, Math.min(cursor, s.plies.length));
    set({
      cursor: next,
      selected: null,
      dests: [],
      lastMove: lastFromPlies(s.plies, next),
      pendingPromotion: null,
      lineHint: null,
    });
    get().persistNow();
  },

  flip: () => set({ orientation: get().orientation === "w" ? "b" : "w" }),

  takeback: () => {
    const s = get();
    const n = s.mode === "play" ? 2 : 1;
    get().goto(Math.max(0, s.cursor - n));
  },

  playHint: () => {
    const hint = get().brilliant;
    if (!hint) return;
    const { from, to, promotion } = uciParts(hint.uci);
    get().tryMove(from, to, promotion);
  },

  setMode: (mode) => set({ mode }),
  setEngineOn: (engineOn) => {
    set({ engineOn });
    get().persistNow();
  },
  setMovetime: (movetime) => {
    set({ movetime });
    get().persistNow();
  },
  setSound: (sound) => {
    set({ sound });
    get().persistNow();
  },
  setShowCoords: (showCoords) => {
    set({ showCoords });
    get().persistNow();
  },
  setEngineReady: (engineReady) => set({ engineReady }),
  setThinking: (thinking) => set({ thinking }),
  setImportOpen: (importOpen) => set({ importOpen }),
  setHoverDest: (hoverDest) => set({ hoverDest }),
  setDragging: (dragging) => set({ dragging }),
  setScreen: (screen) => {
    set({ screen });
    if (screen === "home" || screen === "board") get().persistNow();
  },
  openSettings: () => {
    const from = get().screen === "board" ? "board" : "home";
    set({ screen: "settings", settingsBack: from });
  },
  setBoardTheme: (boardTheme) => {
    set({ boardTheme });
    get().persistNow();
  },
  setRoom: (room) => {
    set({ room });
    get().persistNow();
  },
  setCustomBg: (customBg) => {
    set({ customBg, room: "custom" });
    get().persistNow();
  },
  setAutoUpdate: (autoUpdate) => {
    set({ autoUpdate });
    get().persistNow();
  },
  startVs: (color) => {
    const picked = color === "random" ? (Math.random() < 0.5 ? "w" : "b") : color;
    get().newGame({ color: picked, mode: "play" });
    set({ screen: "board", engineOn: true });
    get().persistNow();
  },
  startSuggest: () => {
    get().newGame({ color: "w", mode: "analyze" });
    set({ screen: "board", engineOn: true });
    get().persistNow();
  },
  startStudies: () => {
    const id = STUDIES[0]?.id;
    if (id) get().loadStudy(id);
    set({ screen: "board", engineOn: true });
  },
  startOpening: (line, color) => {
    const token = (get().train?.token ?? 0) + 1;
    get().newGame({ color, mode: "study" });
    set({
      screen: "board",
      orientation: color,
      playerColor: color,
      mode: "study",
      studyId: null,
      opening: line.name,
      engineOn: true,
      studySolved: false,
      studyMiss: false,
      lineHint: null,
      train: { name: line.name, sans: line.sans, color, reveal: false, done: false, token },
    });
    setTimeout(() => get().replyTrain(token), 280);
  },
  replyTrain: (token) => {
    const s = get();
    const train = s.train;
    if (!train || train.done || train.token !== token) return;
    if (s.mode !== "study" || s.cursor !== s.plies.length) return;
    const chess = s.chess();
    if (chess.isGameOver() || chess.turn() === train.color) return;
    if (s.cursor >= train.sans.length) {
      set({ train: { ...train, done: true }, studySolved: true, studyMiss: false, lineHint: null });
      return;
    }
    const san = train.sans[s.cursor];
    let moved;
    try {
      moved = chess.move(san);
    } catch {
      moved = null;
    }
    if (!moved) {
      set({ train: { ...train, done: true }, studySolved: true });
      return;
    }
    const ply: Ply = {
      san: moved.san,
      from: moved.from,
      to: moved.to,
      promotion: moved.promotion,
      uci: toUci(moved.from, moved.to, moved.promotion),
      fenAfter: chess.fen(),
      classification: "book",
    };
    const done = s.cursor + 1 >= train.sans.length;
    if (s.sound) {
      resumeAudio();
      playMoveSound(chess.inCheck() ? "check" : moved.isCapture() ? "capture" : "move");
    }
    set({
      plies: [...s.plies, ply],
      cursor: s.cursor + 1,
      lastMove: { from: moved.from, to: moved.to },
      opening: train.name,
      selected: null,
      dests: [],
      pendingPromotion: null,
      studyMiss: false,
      studySolved: done,
      lineHint: null,
      train: { ...train, reveal: false, done },
    });
    if (!done && chess.turn() !== train.color) setTimeout(() => get().replyTrain(token), 280);
  },
  setReviewOpen: (reviewOpen) => set({ reviewOpen }),

  applyAnalysis: (result, fen) => {
    if (get().reviewing) return;
    if (get().fen() !== fen) return;
    const chess = get().chess();
    const turn = chess.turn();
    const lines = result.lines;
    const best = lines[0];
    const evalScore = best ? (turn === "w" ? best.score : { type: best.score.type, value: -best.score.value }) : null;
    const brilliant = pickBrilliant(fen, lines);
    const plies = get().plies.slice();
    const idx = get().cursor - 1;
    if (idx >= 0 && plies[idx] && evalScore) {
      const before = idx === 0 ? get().startEval : plies[idx - 1]?.evalAfter;
      const existing = plies[idx].classification;
      const mover = idx % 2 === 0 ? "w" : "b";
      plies[idx] = {
        ...plies[idx],
        evalAfter: evalScore,
        classification:
          before && existing !== "book"
            ? labelFromEvals({
                book: false,
                before,
                after: evalScore,
                mover,
                brilliant: existing === "brilliant",
                great: existing === "great",
              })
            : existing,
        coach: plies[idx].coach ? refineCoach(plies[idx].coach, before ?? null, evalScore, mover) : plies[idx].coach,
      };
    }
    set({
      lines,
      evalScore,
      brilliant,
      thinking: false,
      plies,
      advice: lines[0] ? { fen, lines } : null,
      startEval: idx < 0 && evalScore ? evalScore : get().startEval,
    });
    if (idx >= 0 && plies[idx]?.coach) get().persistNow();
  },

  setThreat: (fen, threat) => {
    if (get().fen() !== fen || get().mode !== "analyze") return;
    set({ threat });
  },

  applyClipboard: (text, replace) => {
    const s = get();
    if (s.mode !== "analyze" || s.pendingPromotion || s.reviewing) return null;
    const plan = planClipboard(
      text,
      {
        fen: s.fen(),
        startFen: s.startFen,
        plies: s.plies.map((ply) => ({ san: ply.san, uci: ply.uci })),
        cursor: s.cursor,
      },
      replace,
    );
    if (plan.type === "ignore") return null;
    if (plan.type === "already") return "Already on the board";
    if (plan.type === "fen") {
      const err = get().loadFen(plan.fen);
      if (err) return null;
      set({ orientation: new Chess(plan.fen).turn() });
      return "Loaded position";
    }
    if (plan.type === "reset") {
      get().newGame({ color: "w", mode: "analyze", fen: plan.fen });
      set({ screen: "board", orientation: new Chess(plan.fen).turn() === "b" ? "b" : "w" });
    } else if (plan.goto !== null) {
      get().goto(plan.goto);
    }
    let played = 0;
    let last = "";
    for (const move of plan.moves) {
      const ok = get().tryMove(move.from, move.to, move.promotion);
      if (!ok) break;
      played += 1;
      last = move.san;
    }
    if (!played) return plan.type === "reset" ? "Loaded position" : null;
    return played === 1 ? `Played ${last}` : `Played ${played} moves`;
  },

  revealLine: (plyIndex) => {
    const ply = get().plies[plyIndex];
    get().goto(plyIndex);
    const fromCoach =
      ply?.coach && ply.coach.bestUci && ply.coach.bestUci !== ply.uci
        ? { uci: ply.coach.bestUci, san: ply.coach.bestSan, pvSan: [ply.coach.bestSan] }
        : null;
    const better = ply?.better ?? fromCoach;
    set({
      reviewOpen: false,
      lineHint: better ? { at: plyIndex, uci: better.uci, san: better.san, pvSan: better.pvSan } : null,
    });
  },

  playSan: (san) => {
    const s = get();
    if (s.mode !== "play" || s.outcome || s.cursor !== s.plies.length) return false;
    const chess = s.chess();
    if (chess.isGameOver() || chess.turn() === s.playerColor) return false;
    let moved;
    try {
      moved = chess.move(san);
    } catch {
      return false;
    }
    if (!moved) return false;
    return get().tryMove(moved.from, moved.to, moved.promotion);
  },

  resign: () => {
    const s = get();
    if (s.mode !== "play" || s.outcome || s.chess().isGameOver()) return;
    const winner = s.playerColor === "w" ? "b" : "w";
    set({ outcome: { winner, reason: "You resigned" } });
  },

  tickClock: () => {
    const s = get();
    if (s.mode !== "play" || s.screen !== "board" || s.clockMs <= 0 || s.outcome) return;
    if (s.cursor !== s.plies.length) return;
    const chess = s.chess();
    if (chess.isGameOver()) return;
    const turn = chess.turn();
    const left = (turn === "w" ? s.whiteMs : s.blackMs) - 200;
    if (left <= 0) {
      const winner = turn === "w" ? "b" : "w";
      set({
        whiteMs: turn === "w" ? 0 : s.whiteMs,
        blackMs: turn === "b" ? 0 : s.blackMs,
        outcome: {
          winner,
          reason: winner === s.playerColor ? "You won on time" : "You lost on time",
        },
      });
      return;
    }
    set(turn === "w" ? { whiteMs: left } : { blackMs: left });
  },

  setStrength: (strength) => {
    set({ strength });
    get().persistNow();
  },

  setClockMs: (clockMs) => {
    const fresh = get().plies.length === 0;
    set(fresh ? { clockMs, whiteMs: clockMs, blackMs: clockMs } : { clockMs });
    get().persistNow();
  },
}));

export function usePosition(): Chess {
  const startFen = useGame((s) => s.startFen);
  const cursor = useGame((s) => s.cursor);
  const key = useGame((s) => s.plies.map((p) => p.uci).join(" "));
  return useMemo(() => chessAt(startFen, useGame.getState().plies, cursor), [startFen, cursor, key]);
}

export function currentKingInCheck(): Square | null {
  const chess = useGame.getState().chess();
  if (!chess.inCheck()) return null;
  return kingSquare(chess, chess.turn());
}

export function gameStatus(): string | null {
  return statusText(useGame.getState().chess());
}
