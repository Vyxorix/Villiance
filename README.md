# Villiance

A chess board for playing the engine, copying a game from another app, or reviewing a score. The engine runs in the browser. Move marks follow [Lichess winning chances](https://github.com/lichess-org/lila).

Play it at [villiance.vercel.app](https://villiance.vercel.app).

<img src="docs/screenshots/home.png" alt="Villiance home, with Vs engine, Suggest only, Review, and Studies" width="100%" />

## Play

**Vs engine.** You move. Villiance answers, from the opening book while the position is still theory. Suggestion arrows stay off. Strength is a rating, separate from how long it thinks. Add a clock, resign, or play on until the result.

**Suggest only.** You are playing someone somewhere else and copying the moves here. Villiance recommends a reply and never moves a piece for you. After each move it says what the engine wanted and what it cost. Two quieter arrows are the next choices, and an orange arrow is the threat if you do nothing. Paste a move, a game, or a position, or copy one and come back to the app.

**Review.** Paste moves, or look up a public Chess.com or Lichess account. Villiance walks the game, draws the evaluation, and marks only the moves that actually dropped. A blunder opens the position where it happened and shows the move to play instead. The review also says where you left the book. You can copy an annotated PGN or share the position.

**Studies.** Forcing patterns, plus any opening in the book. You pick a color and play that side. The other side answers from the line. A move that leaves the book is refused, and the book move is shown.

You can step backward and forward through the moves, flip the board, import a PGN or FEN, and copy the game back out. Pieces slide to their square instead of jumping.

<p>
  <img src="docs/screenshots/suggest.png" alt="Suggest only, with an evaluation bar and a recommended arrow on the Italian Game" width="49%" />
  <img src="docs/screenshots/review.png" alt="Review dialog with an evaluation graph, accuracy, and move marks" width="49%" />
</p>

## How a move is judged

The grade is the change in winning chances for the player who just moved, the same curve Lichess uses. A small drop is an inaccuracy. A larger one is a mistake. A collapse is a blunder. Book moves are named from the Lichess opening book, including transpositions. A move with nothing to mark is left unmarked.

A brilliant mark is extra. It is only offered on a sound sacrifice that holds the evaluation. It does not replace a Lichess error.

Accuracy on the review is the Lichess formula: each move is scored from the win percents before and after it, then the game is averaged with the same volatility weighting.

## Settings

Think time runs from a snap search to a serious one. Board colors are Sage, Walnut, Ocean, Meadow, Midnight, and Sand. The room behind the board can be Ink, Paper, Dusk, Grove, or a color you pick. Sound and coordinates can be turned off.

Support is [vyxorix@gmail.com](mailto:vyxorix@gmail.com). Games stay on the device.

<img src="docs/screenshots/settings.png" alt="Settings for think time, board themes, and background" width="100%" />

## Android

Version 1.3 keeps the board inside the app, so play and local engine analysis work with no connection. Public Chess.com and Lichess account lookup needs an internet connection and uses Villiance's HTTPS lookup service; the games are then reviewed locally by the bundled engine. Settings can check GitHub for a newer app, download it, and hand it to Android's installer. The screen stays on while the app is open, and the phone back button leaves a game for the menu.

[Download Villiance.apk](https://github.com/Vyxorix/Villiance/releases/tag/v1.3) from the `v1.3` release. Android 7 or newer. Allow installs from the browser if the phone asks. It is signed for sideloading, not listed on the Play Store. The Android project is in `android/`. The next app, 1.3.1, is published only when a version tag is pushed and the signing secret below is set.

Before the installer opens, the app checks:

- The download stays on HTTPS, and only on `github.com` or `*.githubusercontent.com`. Every redirect is checked. Plain HTTP, other hosts, and more than five redirects are refused.
- A resumed download is accepted only when `Content-Range` starts at the byte already saved and the total size matches the release.
- The file size matches the release, the ZIP is complete, and the SHA-256 matches when GitHub published one.
- The package is `app.villiance.chess`, the version code is higher, and the signing certificate matches this install.
- The previous download is replaced only after those checks pass. A failed download leaves it in place.

Nothing installs silently. Android asks first. There is no automatic rollback after Android has replaced the app.

## Public account lookup limits

Chess.com and Lichess account lookup is available on the website and Android app when online. The Android app calls the public HTTPS endpoints on the Villiance deployment; no login or API key is required. Game analysis itself still runs locally and remains available offline for imported or pasted PGNs. The server applies two in-memory limits to these requests:

- 40 lookup requests per client IP per minute, shared across both providers.
- 8 requests per provider and username per client IP per minute.

On Vercel, the client key comes from the platform-provided `x-real-ip` request header. The limiter deliberately does not trust an arbitrary `x-forwarded-for` value. If the trusted header is unavailable, requests share an `unknown` bucket rather than bypassing the limit. IP keys are held only in process memory; this code does not persist or log them.

**Deployment limitation:** these counters are bounded and protect each running server instance, but they are not shared between instances and reset when an instance restarts. They are a useful application-level guard, not a globally enforced abuse limit. A strict cross-instance limit needs a shared rate-limit store or an edge/platform rule. No external database, account, or paid service is added by this implementation.

## Tests

```bash
npm test
npm run typecheck
```

`npm test` includes the update rules. With the Android SDK installed, the same checks also run as a unit test:

```bash
cd android && gradle :app:testDebugUnitTest
```

## Build the Android app

```bash
npm run build
npm run preview:restart
node scripts/bundle-android-www.mjs
cd android && gradle :app:assembleDebug
```

The APK is `android/app/build/outputs/apk/debug/app-debug.apk`. A debug build is signed with the debug keystore on that machine. It can replace an installed Villiance only when that keystore is the one that signed the published app.

## Publish a release

Push a version tag such as `v1.3.1` to `main`'s history. GitHub Actions runs the tests and builds an unsigned debug APK on pull requests and pushes to `main`. A separate release job builds and signs the release APK only for a version tag, then creates a GitHub Release with `Villiance.apk` attached. Pull requests never receive signing secrets or publish releases.

The release step refuses to upload an APK unless these repository secrets are set, and unless the APK certificate is the one already on phones (`d2ea2acbebd0b7914cd15ae58eb2aa9968f896343c2b292e0ac2c83a935d60fa`):

| Secret | What it is |
|---|---|
| `VILLIANCE_KEYSTORE_BASE64` | Base64 of the keystore that signed 1.2 and 1.3. Required. |
| `VILLIANCE_KEYSTORE_PASSWORD` | Store password. Defaults to `android` when unset. |
| `VILLIANCE_KEY_ALIAS` | Key alias. Defaults to `androiddebugkey` when unset. |
| `VILLIANCE_KEY_PASSWORD` | Key password. Defaults to `android` when unset. |

A different certificate cannot update Villiance in place. The workflow does not print the keystore or the passwords.

## Run it yourself

```bash
npm install
npm run dev
```

Open [http://127.0.0.1:8080](http://127.0.0.1:8080).

The board is TypeScript. Positions use chess.js. Search is Stockfish compiled to WebAssembly. The deployed app is the same project on Vercel.


## License

VILLIANCE is licensed under the [GNU General Public License v3.0](LICENSE). Third-party components, fonts, chess artwork, and opening data retain their own licences; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
