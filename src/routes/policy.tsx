import { createFileRoute } from "@tanstack/react-router";

export const Route = createFileRoute("/policy")({ component: PrivacyPolicy });

function PrivacyPolicy() {
  return (
    <main className="mx-auto flex w-full max-w-2xl flex-col gap-6 px-4 py-10 sm:px-6 sm:py-14">
      <header className="flex flex-col gap-2">
        <a href="/" className="text-sm text-muted underline decoration-border underline-offset-4">
          Back to Villiance
        </a>
        <h1 className="font-display text-4xl leading-tight tracking-tight">Privacy policy</h1>
        <p className="text-sm text-muted">Villiance · Last updated: 4 December 2026</p>
      </header>

      <p className="text-sm leading-relaxed text-muted">
        Villiance is maintained by Vyxorix. This page explains what the app handles and what leaves your device.
        Villiance does not require an account or registration.
      </p>

      <section className="flex flex-col gap-2">
        <h2 className="font-display text-2xl">On your device</h2>
        <p className="text-sm leading-relaxed text-muted">
          Chess analysis runs locally using the bundled Stockfish engine. Games, positions, coaching notes and
          preferences are saved in local browser or app storage on your device. Villiance does not send this
          saved game data to its lookup service for local analysis.
        </p>
      </section>

      <section className="flex flex-col gap-2">
        <h2 className="font-display text-2xl">Clipboard</h2>
        <p className="text-sm leading-relaxed text-muted">
          In Suggest only (Analyze) mode, Villiance checks for clipboard text when the app or browser window
          regains focus or becomes visible. It also handles text pasted into the app. This is used to recognise
          chess moves, PGNs or positions and process them on your device. The clipboard handling in Villiance
          does not send clipboard contents to our server.
        </p>
      </section>

      <section className="flex flex-col gap-2">
        <h2 className="font-display text-2xl">Online game lookup</h2>
        <p className="text-sm leading-relaxed text-muted">
          If you look up a public Chess.com or Lichess account, the selected provider and username are sent to
          Villiance's HTTPS lookup service. The service requests public game data from that provider and returns
          it to the app; game analysis then runs locally. The lookup service uses the request IP address for
          short-lived, in-memory rate limiting. The application code does not save those rate-limit keys to a
          database or log them. The hosting provider may separately process request metadata under its own
          policies.
        </p>
      </section>

      <section className="flex flex-col gap-2">
        <h2 className="font-display text-2xl">Updates and hosting</h2>
        <p className="text-sm leading-relaxed text-muted">
          Update checks contact GitHub to read Villiance release information. On Android, an update is downloaded
          only when requested and Android asks you to confirm installation. The website and lookup service are
          hosted by Vercel, which may process standard connection and request data to operate and secure its
          service.
        </p>
      </section>

      <section className="flex flex-col gap-2">
        <h2 className="font-display text-2xl">Your choices and contact</h2>
        <p className="text-sm leading-relaxed text-muted">
          You can avoid online lookup and disable automatic update checks in Settings. You can clear locally
          saved data through your browser's site-data controls or your Android device's app-storage settings.
          For privacy questions, contact{" "}
          <a className="underline decoration-border underline-offset-4" href="mailto:vyxorix@gmail.com">
            vyxorix@gmail.com
          </a>.
        </p>
      </section>

      <section className="flex flex-col gap-2">
        <h2 className="font-display text-2xl">Third-party services</h2>
        <p className="text-sm leading-relaxed text-muted">
          Online features rely on Vercel, GitHub, Chess.com and Lichess. Their services are governed by their
          own privacy information:
        </p>
        <ul className="list-disc space-y-1 pl-5 text-sm text-muted">
          <li><a className="underline decoration-border underline-offset-4" href="https://vercel.com/legal/privacy-notice">Vercel</a></li>
          <li><a className="underline decoration-border underline-offset-4" href="https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement">GitHub</a></li>
          <li><a className="underline decoration-border underline-offset-4" href="https://www.chess.com/legal/privacy">Chess.com</a></li>
          <li><a className="underline decoration-border underline-offset-4" href="https://lichess.org/privacy">Lichess</a></li>
        </ul>
      </section>

      <footer className="border-t border-border pt-4 text-xs leading-relaxed text-subtle">
        Vyxorix · Villiance
      </footer>
    </main>
  );
}
