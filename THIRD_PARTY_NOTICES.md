# Third-party software, data and artwork notices

VILLIANCE includes or uses the following third-party components. Their authors retain
their respective copyrights. This file records the components identified in the
repository and its current `package-lock.json`; it is not a substitute for each
component's own licence text.

## Distributed engine

### Stockfish.js 10.0.2

- Location: `public/engine/stockfish.js`, `public/engine/stockfish.wasm.js`,
  and `public/engine/stockfish.wasm`
- Licence: GNU General Public License v3.0 (GPL-3.0)
- Upstream: https://github.com/niklasf/stockfish.js
- Engine: https://github.com/official-stockfish/Stockfish
- The bundled JavaScript identifies Stockfish's authors, multi-variant contributions,
  and Niklas Fiekas as the Emscripten/WebAssembly compiler. Preserve the upstream
  copyright and licence notices in the engine files.

## Distributed chess artwork

### cburnett chess pieces

- Location: `public/pieces/*.svg`
- Artist: Colin M. L. Burnett
- Source: https://github.com/lichess-org/lila/tree/master/public/piece/cburnett
- Licence: GNU General Public License v2.0 or later (GPL-2.0-or-later).
  This project uses the compatible GPL version 3 terms for this distribution.
- The SVG artwork is third-party material; it is not claimed as original VILLIANCE art.

## Distributed data

### Lichess chess-openings dataset

- Locations: `src/lib/chess/eco.json` and `src/lib/chess/lines.json`
- Source: https://github.com/lichess-org/chess-openings
- Licence: CC0 1.0 / public domain dedication.
- The upstream project describes the opening names and ECO dataset as a collection
  of facts and dedicates the curated dataset to the public domain.

## Libraries and fonts

The exact resolved package versions are recorded in `package-lock.json`. Notable
direct dependencies (runtime unless marked development) include:

| Component | Resolved version | Licence |
|---|---:|---|
| `stockfish.js` | 10.0.2 | GPL-3.0 |
| `chess.js` | 1.4.0 | BSD-2-Clause |
| `@fontsource-variable/fraunces` | 5.3.0 | SIL Open Font License 1.1 |
| `@fontsource/ibm-plex-mono` | 5.3.0 | SIL Open Font License 1.1 |
| `@fontsource/outfit` | 5.3.0 | SIL Open Font License 1.1 |
| `lightningcss` | 1.33.0 | MPL-2.0 |
| `lucide-react` | 0.510.0 | ISC |
| `@electric-sql/pglite` | 0.5.8 | Apache-2.0 |
| `class-variance-authority` | 0.7.1 | Apache-2.0 |
| `typescript` | 5.9.3 | Apache-2.0 |
| `playwright` (development) | 1.63.0 | Apache-2.0 |

Most other direct dependencies in the lockfile use MIT. The current lockfile contains 461 resolved package entries, including transitive
and development dependencies. Notable additional licence metadata includes:

| Package | Resolved version | Licence | Notes |
|---|---:|---|---|
| `@isaacs/nonrecursive-glob-match` | 1.1.0 | BlueOak-1.0.0 | Transitive |
| `minimatch` (nested under typescript-eslint) | 11.0.9 | BlueOak-1.0.0 | Development tool |
| `lru-cache` (nested under Nitro) | 11.5.3 | BlueOak-1.0.0 | Transitive |
| `argparse` | 2.0.1 | Python-2.0 | Transitive |
| `caniuse-lite` | 1.0.30001814 | CC-BY-4.0 | Browser-compatibility data |
| `isbot` | 5.2.2 | Unlicense | Transitive |
| `victory-vendor` | 36.9.2 | MIT AND ISC | Transitive |
| `lightningcss` platform packages | 1.32.0 / 1.33.0 | MPL-2.0 | Build tooling |

The lockfile also records MIT, ISC, Apache-2.0, BSD-2-Clause, BSD-3-Clause and
0BSD packages. Some entries are build/test tools or platform-specific binaries
that may not be included in the shipped app. This is a repository-level first-pass
inventory, not a generated bill of materials for the final web bundle or APK.
Recheck the package's own licence file and regenerate this inventory whenever
dependencies change.

Font files are distributed under the SIL Open Font License; retain the font
copyright and OFL notices supplied by the respective font packages.

## Lichess services and published formulas

VILLIANCE requests public game data from the Lichess API; it does not bundle the
Lichess server or API implementation. Lichess API documentation:
https://lichess-org.github.io/api/

The implementation in `src/lib/chess/lichess.ts` independently implements the
publicly documented Lichess win-chance, move-judgement and accuracy formulas.
The formulas and explanations are documented at:
https://lichess.org/page/accuracy

The opening dataset above is separate from the Lichess API service. VILLIANCE does
not claim affiliation with or endorsement by Lichess or Chess.com.

## Project licence

Original VILLIANCE code is licensed under GNU GPL version 3 only; see [LICENSE](LICENSE).
Third-party components remain subject to their own licences and notices.
