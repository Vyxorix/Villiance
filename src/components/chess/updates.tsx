import { Button } from "@/components/ui/button";
import {
  checkForUpdates,
  downloadUpdate,
  installUpdate,
  setUpdateAutoCheck,
  useUpdateStatus,
} from "@/lib/app-updates";
import { useGame } from "@/store/game";

function formatBytes(bytes: number) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export function UpdateSettings() {
  const autoUpdate = useGame((s) => s.autoUpdate);
  const status = useUpdateStatus();
  const busy = status.phase === "checking" || status.phase === "downloading";
  const percent = status.total > 0 ? Math.min(100, Math.round((status.bytes / status.total) * 100)) : 0;
  const installed = status.inApp ? status.installedVersion || "Unknown" : "This browser";
  const latest = status.latestVersion || "Not checked yet";

  return (
    <section className="rounded-[var(--radius-lg)] border border-border bg-surface p-4 sm:p-5">
      <h2 className="font-display text-xl leading-none">Updates</h2>
      <p className="mt-2 text-sm leading-relaxed text-muted">
        The Android app looks at GitHub releases. An update keeps your games and settings.
      </p>
      <dl className="mt-4 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
        <dt className="text-muted">Installed</dt>
        <dd className="font-mono text-xs tabular-nums">{installed}</dd>
        <dt className="text-muted">Latest</dt>
        <dd className="font-mono text-xs tabular-nums">{latest}</dd>
      </dl>
      <p className="mt-3 text-sm leading-relaxed">{status.message}</p>
      {status.phase === "downloading" && (
        <div className="mt-3">
          <div className="h-1.5 overflow-hidden rounded-full bg-surface-2">
            <div className="h-full bg-fg" style={{ width: `${percent}%` }} />
          </div>
          <p className="mt-1 font-mono text-xs text-muted tabular-nums">
            {formatBytes(status.bytes)}
            {status.total > 0 ? ` of ${formatBytes(status.total)}` : ""}
          </p>
        </div>
      )}
      <button
        type="button"
        onClick={() => setUpdateAutoCheck(!autoUpdate)}
        className="mt-4 flex h-12 w-full items-center justify-between rounded-[var(--radius-md)] border border-border bg-bg px-4 text-sm"
      >
        <span>Auto-check for updates</span>
        <span className={autoUpdate ? "font-medium" : "font-medium text-muted"}>{autoUpdate ? "On" : "Off"}</span>
      </button>
      <div className="mt-3 flex flex-wrap gap-2">
        <Button size="sm" variant="outline" disabled={busy} onClick={() => checkForUpdates(true)}>
          Check for updates
        </Button>
        {status.inApp && status.updateAvailable && status.phase !== "ready" && status.phase !== "installing" && (
          <Button size="sm" disabled={status.phase === "downloading"} onClick={() => downloadUpdate()}>
            {status.phase === "downloading" ? "Downloading" : status.phase === "error" ? "Try download again" : "Download"}
          </Button>
        )}
        {status.inApp && (status.phase === "ready" || status.phase === "installing") && (
          <Button size="sm" onClick={() => installUpdate()}>
            Install
          </Button>
        )}
      </div>
    </section>
  );
}
