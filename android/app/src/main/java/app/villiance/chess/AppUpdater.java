package app.villiance.chess;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Checks GitHub releases, downloads the APK, and hands it to Android's installer.
 * Nothing is installed silently.
 */
public final class AppUpdater {
    private static final String PREFS = "villiance_updates";
    private static final Object DOWNLOAD_GATE = new Object();
    private static boolean downloadHeld;
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService jobs = Executors.newSingleThreadExecutor();
    private volatile boolean closed;
    private WebView webView;
    private String phase = "idle";
    private String message = "Villiance checks GitHub for a newer version.";
    private String latestVersion = "";
    private boolean updateAvailable;
    private long bytes;
    private long total;
    private boolean busy;

    public AppUpdater(Context context) {
        this.context = context.getApplicationContext();
        ReleasePolicy.recoverFinished(ApkProvider.updateFile(this.context));
    }

    public void attach(WebView view) {
        if (closed) return;
        webView = view;
    }

    public void detach() {
        webView = null;
    }

    /** Stop new work. An in-flight download is allowed to finish, then the executor exits. */
    public void close() {
        closed = true;
        detach();
        jobs.shutdown();
    }

    public synchronized String statusJson() {
        try {
            JSONObject json = new JSONObject();
            String shownLatest = latestVersion.isEmpty() ? prefs().getString("latestSeen", "") : latestVersion;
            json.put("phase", phase);
            json.put("installedVersion", installedVersion());
            json.put("latestVersion", shownLatest);
            json.put("updateAvailable", updateAvailable);
            json.put("autoCheck", autoCheck());
            json.put("bytes", bytes);
            json.put("total", total);
            json.put("message", message);
            json.put("inApp", true);
            return json.toString();
        } catch (Exception err) {
            return "{\"phase\":\"error\",\"message\":\"Could not read the update status.\",\"inApp\":true}";
        }
    }

    public void setAutoCheck(boolean enabled) {
        prefs().edit().putBoolean("auto", enabled).apply();
        publish();
    }

    public void maybeAutoCheck() {
        if (closed) return;
        SharedPreferences prefs = prefs();
        boolean enabled = prefs.getBoolean("auto", true);
        long lastOk = prefs.getLong("lastOk", 0);
        long lastError = prefs.getLong("lastError", 0);
        if (!ReleasePolicy.shouldAutoCheck(enabled, lastOk, lastError, System.currentTimeMillis())) {
            publish();
            return;
        }
        check(false);
    }

    public void checkNow() {
        check(true);
    }

    public void download() {
        submit(this::downloadOnWorker);
    }

    public void install() {
        if (closed) return;
        main.post(this::installOnMain);
    }

    public void pushStatus() {
        publish();
    }

    public void onHostResume() {
        if (closed) return;
        boolean changed = false;
        synchronized (this) {
            if ("installing".equals(phase)) {
                phase = "ready";
                message = "Ready to install. Android will ask before replacing Villiance. Your games stay on this device.";
                changed = true;
            }
        }
        if (changed) publish();
    }

    private void check(boolean manual) {
        submit(() -> checkOnWorker(manual));
    }

    private void submit(Runnable job) {
        if (closed) return;
        try {
            jobs.execute(job);
        } catch (RejectedExecutionException err) {
            // The activity is already gone.
        }
    }

    private void checkOnWorker(boolean manual) {
        if (!manual) {
            SharedPreferences prefs = prefs();
            boolean enabled = prefs.getBoolean("auto", true);
            if (!ReleasePolicy.shouldAutoCheck(enabled, prefs.getLong("lastOk", 0), prefs.getLong("lastError", 0), System.currentTimeMillis())) {
                publish();
                return;
            }
        }
        synchronized (this) {
            if (busy) return;
            if (!manual && "downloading".equals(phase)) return;
            busy = true;
            phase = "checking";
            message = "Checking GitHub for a newer version.";
            bytes = 0;
            total = 0;
        }
        publish();
        try {
            String body = httpGet(ReleasePolicy.API_URL, true, null, 1_000_000);
            ReleasePolicy.Release release = ReleasePolicy.parseRelease(body);
            if (!release.valid()) {
                remember(false);
                fail(release.problem.isEmpty() ? "The release information was not valid." : release.problem, false);
                return;
            }
            int offer = ReleasePolicy.offer(installedVersion(), release);
            remember(true);
            String prettyVersion = pretty(release.version);
            synchronized (this) {
                latestVersion = prettyVersion;
                SharedPreferences.Editor editor = prefs().edit().putString("latestSeen", prettyVersion);
                if (offer <= 0) {
                    updateAvailable = false;
                    phase = "current";
                    message = "You're on the latest version.";
                    editor.remove("assetUrl").remove("assetDigest").remove("assetSize").remove("assetVersion");
                } else {
                    updateAvailable = true;
                    phase = "available";
                    message = "Version " + prettyVersion + " is ready to download.";
                    editor.putString("assetUrl", release.asset.url)
                            .putString("assetDigest", release.asset.digest)
                            .putLong("assetSize", release.asset.size)
                            .putString("assetVersion", prettyVersion);
                }
                editor.apply();
                busy = false;
            }
            publish();
        } catch (Exception err) {
            remember(false);
            fail("Could not reach GitHub. Try again when you have a connection.", false);
        }
    }

    private void downloadOnWorker() {
        if (closed) return;
        synchronized (DOWNLOAD_GATE) {
            if (downloadHeld) return;
            downloadHeld = true;
        }
        try {
            downloadHeldWork();
        } finally {
            synchronized (DOWNLOAD_GATE) {
                downloadHeld = false;
            }
        }
    }

    private void downloadHeldWork() {
        SharedPreferences prefs = prefs();
        String url = prefs.getString("assetUrl", "");
        String digest = prefs.getString("assetDigest", "");
        long size = prefs.getLong("assetSize", -1);
        synchronized (this) {
            if (busy || !updateAvailable || !ReleasePolicy.allowedDownloadUrl(url)) return;
            if (size <= 0 || size > ReleasePolicy.MAX_APK_BYTES) return;
            if (!ReleasePolicy.digestSupported(digest)) {
                fail("The release checksum is not one Villiance can check.", true);
                return;
            }
            busy = true;
            phase = "downloading";
            message = "Downloading the update.";
            bytes = 0;
            total = size;
        }
        publish();
        File dir = new File(context.getFilesDir(), "updates");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            fail("Could not save the update on this device.", true);
            return;
        }
        File done = ApkProvider.updateFile(context);
        ReleasePolicy.recoverFinished(done);
        File partial = new File(dir, "villiance-update.apk.partial");
        File staging = ReleasePolicy.stagingApk(done);
        if (staging.exists()) staging.delete();
        try {
            if (partial.isFile() && partial.length() > size) partial.delete();
            long have = partial.isFile() ? partial.length() : 0;
            boolean append = have > 0 && have < size;
            HttpResult result = openDownload(url, append ? have : 0);
            if (append && result.code != 206) {
                partial.delete();
                have = 0;
                append = false;
                result.close();
                result = openDownload(url, 0);
            }
            if (result.code == 206) {
                if (!append || ReleasePolicy.acceptContentRange(result.contentRange, have, size) == null) {
                    result.close();
                    fail("The download resume did not match the saved file, so it was not added to it.", true);
                    return;
                }
            } else if (result.code == 200) {
                if (!ReleasePolicy.fullLengthMatches(result.contentLength, size)) {
                    result.close();
                    fail("GitHub sent a file that is not the published size.", true);
                    return;
                }
            } else {
                result.close();
                fail("GitHub did not send the update.", true);
                return;
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            if (append) digestFile(partial, md);
            boolean tooBig = false;
            try (FileOutputStream out = new FileOutputStream(partial, append); InputStream in = result.stream) {
                byte[] buf = new byte[8192];
                long got = have;
                int n;
                long lastUi = 0;
                while ((n = in.read(buf)) >= 0) {
                    out.write(buf, 0, n);
                    md.update(buf, 0, n);
                    got += n;
                    if (got > size) {
                        tooBig = true;
                        break;
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastUi > 150 || got == size) {
                        lastUi = now;
                        synchronized (this) {
                            bytes = got;
                            message = "Downloading the update.";
                        }
                        publish();
                    }
                }
                out.getFD().sync();
            } finally {
                result.close();
            }
            if (tooBig) {
                partial.delete();
                fail("The download was larger than the published file and was discarded.", true);
                return;
            }
            if (partial.length() != size) {
                fail("The download stopped before it finished. Try again.", true);
                return;
            }
            if (!fileLooksComplete(partial)) {
                partial.delete();
                fail("The download was incomplete and was discarded.", true);
                return;
            }
            if (!digest.isEmpty()) {
                String got = "sha256:" + hex(md.digest());
                if (!got.equalsIgnoreCase(digest.trim())) {
                    partial.delete();
                    fail("The file did not match the published checksum.", true);
                    return;
                }
            }
            if (staging.exists() && !staging.delete()) {
                fail("Could not save the update on this device.", true);
                return;
            }
            if (!partial.renameTo(staging)) {
                fail("Could not save the update on this device.", true);
                return;
            }
            String block = inspectInstalledPackage(staging);
            if (block != null) {
                staging.delete();
                fail(block, true);
                return;
            }
            if (!ReleasePolicy.promoteVerified(staging, done)) {
                staging.delete();
                fail("Could not save the update on this device.", true);
                return;
            }
            synchronized (this) {
                busy = false;
                phase = "ready";
                bytes = size;
                message = "Ready to install. Android will ask before replacing Villiance. Your games stay on this device.";
            }
            publish();
        } catch (Exception err) {
            fail("The download stopped before it finished. Try again.", true);
        }
    }

    private void installOnMain() {
        synchronized (this) {
            if (!"ready".equals(phase) && !"installing".equals(phase)) return;
        }
        File file = ApkProvider.updateFile(context);
        ReleasePolicy.recoverFinished(file);
        if (!file.isFile()) {
            fail("The update file is missing. Download it again.", true);
            return;
        }
        String block = inspectInstalledPackage(file);
        if (block != null) {
            file.delete();
            fail(block, true);
            return;
        }
        Context launch = webView != null ? webView.getContext() : context;
        if (Build.VERSION.SDK_INT >= 26 && !context.getPackageManager().canRequestPackageInstalls()) {
            synchronized (this) {
                phase = "ready";
                message = "Android needs permission to install updates from Villiance.";
            }
            publish();
            try {
                Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.getPackageName()));
                if (!(launch instanceof android.app.Activity)) settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                launch.startActivity(settings);
            } catch (ActivityNotFoundException err) {
                synchronized (this) {
                    phase = "ready";
                    message = "This device did not open the install permission screen.";
                }
                publish();
            }
            return;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(ApkProvider.uri(), "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (!(launch instanceof android.app.Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            synchronized (this) {
                phase = "installing";
                message = "Android is asking to update Villiance. Your games stay on this device.";
            }
            publish();
            launch.startActivity(intent);
        } catch (ActivityNotFoundException err) {
            synchronized (this) {
                phase = "ready";
                message = "This device did not open the installer. Tap Install to try again.";
            }
            publish();
        }
    }

    private String inspectInstalledPackage(File file) {
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo archive = pm.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        if (archive == null && Build.VERSION.SDK_INT >= 28) {
            archive = pm.getPackageArchiveInfo(file.getAbsolutePath(), PackageManager.GET_SIGNATURES);
        }
        if (archive == null) return "That file is not an Android app.";
        PackageInfo mine;
        try {
            mine = pm.getPackageInfo(context.getPackageName(), flags);
            if (certOf(mine) == null && Build.VERSION.SDK_INT >= 28) {
                mine = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
            }
        } catch (PackageManager.NameNotFoundException err) {
            return "Could not read this installation.";
        }
        String ours = certOf(mine);
        String theirs = certOf(archive);
        if (ours == null || theirs == null) return "Could not read the app signature, so the update was not installed.";
        long installedCode = codeOf(mine);
        long newCode = codeOf(archive);
        return ReleasePolicy.installBlock(context.getPackageName(), archive.packageName, installedCode, newCode, ours.equals(theirs));
    }

    private void fail(String text, boolean keepOffer) {
        synchronized (this) {
            busy = false;
            phase = "error";
            message = text;
            if (!keepOffer) updateAvailable = false;
        }
        publish();
    }

    private void remember(boolean ok) {
        SharedPreferences.Editor editor = prefs().edit();
        long now = System.currentTimeMillis();
        if (ok) editor.putLong("lastOk", now).putLong("lastError", 0);
        else editor.putLong("lastError", now);
        editor.apply();
    }

    private void publish() {
        if (closed) return;
        String json = statusJson();
        final WebView view = webView;
        if (view == null) return;
        final String script = "window.__villianceUpdate&&window.__villianceUpdate(" + JSONObject.quote(json) + ")";
        view.post(() -> {
            if (closed || webView != view) return;
            try {
                view.evaluateJavascript(script, null);
            } catch (RuntimeException ignored) {
                // The page is already gone.
            }
        });
    }

    private boolean autoCheck() {
        return prefs().getBoolean("auto", true);
    }

    private SharedPreferences prefs() {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private String installedVersion() {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (PackageManager.NameNotFoundException err) {
            return "";
        }
    }

    private static String pretty(String version) {
        int[] parts = ReleasePolicy.parseVersion(version);
        if (parts == null) return version;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) out.append('.');
            out.append(parts[i]);
        }
        return out.toString();
    }

    private static long codeOf(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= 28) return info.getLongVersionCode();
        return info.versionCode;
    }

    private static String certOf(PackageInfo info) {
        Signature[] signs = null;
        if (Build.VERSION.SDK_INT >= 28) {
            SigningInfo signing = info.signingInfo;
            if (signing != null) signs = signing.getApkContentsSigners();
        }
        if ((signs == null || signs.length == 0) && info.signatures != null) signs = info.signatures;
        if (signs == null || signs.length == 0) return null;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return hex(md.digest(signs[0].toByteArray()));
        } catch (Exception err) {
            return null;
        }
    }

    private static void digestFile(File file, MessageDigest md) throws Exception {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) md.update(buf, 0, n);
        }
    }

    private static boolean fileLooksComplete(File file) throws Exception {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            if (raf.length() < 22) return false;
            byte[] head = new byte[4];
            raf.readFully(head);
            if (head[0] != 'P' || head[1] != 'K' || head[2] != 3 || head[3] != 4) return false;
            int window = (int) Math.min(raf.length(), 22 + 65535);
            byte[] tail = new byte[window];
            raf.seek(raf.length() - window);
            raf.readFully(tail);
            return ReleasePolicy.zipTailValid(tail, raf.length());
        }
    }

    private static String hex(byte[] dig) {
        StringBuilder out = new StringBuilder(dig.length * 2);
        for (byte b : dig) {
            out.append(Character.forDigit((b >> 4) & 0xf, 16));
            out.append(Character.forDigit(b & 0xf, 16));
        }
        return out.toString();
    }

    private static String httpGet(String url, boolean api, String range, int maxBytes) throws Exception {
        HttpResult result = open(url, api, range, 0);
        try {
            if (result.code != 200) throw new java.io.IOException("status " + result.code);
            return readLimited(result.stream, maxBytes);
        } finally {
            result.close();
        }
    }

    private static HttpResult openDownload(String url, long resumeFrom) throws Exception {
        return open(url, false, resumeFrom > 0 ? "bytes=" + resumeFrom + "-" : null, 0);
    }

    private static HttpResult open(String url, boolean api, String range, int hops) throws Exception {
        if (hops > ReleasePolicy.MAX_REDIRECTS) throw new java.io.IOException("redirects");
        if (!ReleasePolicy.hopAllowed(url, api)) throw new java.io.IOException(api ? "api" : "url");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent", "Villiance");
        conn.setRequestProperty("Accept", api ? "application/vnd.github+json" : "application/octet-stream");
        if (range != null) conn.setRequestProperty("Range", range);
        int code = conn.getResponseCode();
        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
            String next = conn.getHeaderField("Location");
            conn.disconnect();
            ReleasePolicy.Redirect step = ReleasePolicy.nextRedirect(url, api, next, hops + 1);
            if (!step.ok()) throw new java.io.IOException(step.problem);
            return open(step.url, false, range, hops + 1);
        }
        InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        return new HttpResult(code, stream, conn, conn.getHeaderField("Content-Range"), conn.getHeaderField("Content-Length"));
    }

    private static String readLimited(InputStream in, int max) throws Exception {
        if (in == null) throw new java.io.IOException("empty");
        byte[] buf = new byte[4096];
        int total = 0;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int n;
        while ((n = in.read(buf)) >= 0) {
            total += n;
            if (total > max) throw new java.io.IOException("large");
            out.write(buf, 0, n);
        }
        return out.toString(java.nio.charset.StandardCharsets.UTF_8.name());
    }

    private static final class HttpResult {
        final int code;
        final InputStream stream;
        final HttpURLConnection conn;
        final String contentRange;
        final String contentLength;

        HttpResult(int code, InputStream stream, HttpURLConnection conn, String contentRange, String contentLength) {
            this.code = code;
            this.stream = stream;
            this.conn = conn;
            this.contentRange = contentRange;
            this.contentLength = contentLength;
        }

        void close() {
            try {
                if (stream != null) stream.close();
            } catch (Exception ignored) {
                // Already closed.
            }
            conn.disconnect();
        }
    }
}
