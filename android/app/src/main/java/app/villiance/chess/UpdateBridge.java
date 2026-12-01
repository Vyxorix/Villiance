package app.villiance.chess;

import android.webkit.JavascriptInterface;

/** The page can ask for an update. It cannot choose the download URL. */
public final class UpdateBridge {
    private final AppUpdater updater;

    public UpdateBridge(AppUpdater updater) {
        this.updater = updater;
    }

    @JavascriptInterface
    public boolean isApp() {
        return true;
    }

    @JavascriptInterface
    public String status() {
        return updater.statusJson();
    }

    @JavascriptInterface
    public void setAutoCheck(boolean enabled) {
        updater.setAutoCheck(enabled);
    }

    @JavascriptInterface
    public void maybeAutoCheck() {
        updater.maybeAutoCheck();
    }

    @JavascriptInterface
    public void checkNow() {
        updater.checkNow();
    }

    @JavascriptInterface
    public void download() {
        updater.download();
    }

    @JavascriptInterface
    public void install() {
        updater.install();
    }
}
