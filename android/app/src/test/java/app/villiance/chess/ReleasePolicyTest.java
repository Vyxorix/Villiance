package app.villiance.chess;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ReleasePolicyTest {
    private static int failed;

    public static void main(String[] args) {
        try {
            runAll();
        } catch (IllegalStateException err) {
            System.err.println(err.getMessage());
            System.exit(1);
        }
    }

    public static void runAll() {
        failed = 0;
        versions();
        autoCheck();
        urls();
        digestAndZip();
        releaseJson();
        install();
        redirects();
        ranges();
        files();
        if (failed > 0) throw new IllegalStateException(failed + " update policy checks failed");
        System.out.println("update policy ok");
    }

    private static void versions() {
        eq(0, ReleasePolicy.compareVersions("1.2.0", "v1.2"), "1.2.0 is the same release as v1.2");
        eq(0, ReleasePolicy.compareVersions("1.2", "1.2.0"), "missing patch is zero");
        check(ReleasePolicy.compareVersions("1.2.0", "1.3.0") > 0, "1.3 is newer");
        check(ReleasePolicy.compareVersions("1.10.0", "1.9.0") < 0, "1.9 is older than 1.10");
        check(ReleasePolicy.compareVersions("nope", "1.0") == Integer.MIN_VALUE, "junk is not a version");
        check(ReleasePolicy.parseVersion("Villiance 1.4.1") != null, "version can sit in a title");
    }

    private static void autoCheck() {
        long now = 1_000_000_000L;
        check(!ReleasePolicy.shouldAutoCheck(false, 0, 0, now), "off means no automatic check");
        check(ReleasePolicy.shouldAutoCheck(true, 0, 0, now), "first launch checks");
        check(!ReleasePolicy.shouldAutoCheck(true, now - 1000, 0, now), "a recent success waits");
        check(ReleasePolicy.shouldAutoCheck(true, now - ReleasePolicy.AUTO_INTERVAL_MS, 0, now), "interval elapsed");
        check(!ReleasePolicy.shouldAutoCheck(true, 0, now - 1000, now), "a recent failure waits");
        check(ReleasePolicy.shouldAutoCheck(true, 0, now - ReleasePolicy.ERROR_COOLDOWN_MS, now), "error cooldown elapsed");
    }

    private static void urls() {
        check(ReleasePolicy.allowedApiUrl(ReleasePolicy.API_URL), "api url");
        check(!ReleasePolicy.allowedApiUrl(ReleasePolicy.API_URL + "?x=1"), "api url is exact");
        String ok = "https://github.com/Vyxorix/Villiance/releases/download/v1.2/Villiance.apk";
        check(ReleasePolicy.allowedDownloadUrl(ok), "github release asset");
        check(ReleasePolicy.allowedDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/x"), "objects host");
        check(ReleasePolicy.allowedDownloadUrl("https://release-assets.githubusercontent.com/github-production-release-asset/x"), "release assets host");
        check(!ReleasePolicy.allowedDownloadUrl("http://github.com/Vyxorix/Villiance/releases/download/v1.2/Villiance.apk"), "http rejected");
        check(!ReleasePolicy.allowedDownloadUrl("https://github.com.evil.example/apk"), "suffix host rejected");
        check(!ReleasePolicy.allowedDownloadUrl("https://evilgithub.com/Vyxorix/Villiance/releases/download/v1/Villiance.apk"), "lookalike rejected");
        check(!ReleasePolicy.allowedDownloadUrl("https://user@github.com/a.apk"), "userinfo rejected");
        check(!ReleasePolicy.allowedDownloadUrl("https://github.com:444/a.apk"), "odd port rejected");
        check(!ReleasePolicy.allowedDownloadUrl("https://api.github.com/repos/Vyxorix/Villiance/releases/latest"), "api host is not a download");
    }

    private static void digestAndZip() throws RuntimeException {
        byte[] body = "villiance".getBytes(StandardCharsets.UTF_8);
        String digest = "sha256:" + ReleasePolicy.sha256Hex(body);
        check(ReleasePolicy.digestSupported(digest), "sha256 digest shape");
        check(ReleasePolicy.sha256Matches(body, digest), "matching checksum");
        check(!ReleasePolicy.sha256Matches(body, digest.substring(0, digest.length() - 1) + "0"), "mismatch rejected");
        check(!ReleasePolicy.digestSupported("md5:abcd"), "other algorithms rejected");
        check(ReleasePolicy.digestSupported(""), "missing checksum is allowed");
        byte[] zip = zipBytes();
        check(ReleasePolicy.zipComplete(zip), "full zip accepted");
        byte[] cut = new byte[zip.length - 8];
        System.arraycopy(zip, 0, cut, 0, cut.length);
        check(!ReleasePolicy.zipComplete(cut), "truncated zip rejected");
        check(!ReleasePolicy.zipComplete(new byte[] {'P', 'K', 3, 4}), "header alone rejected");
    }

    private static void releaseJson() {
        String json = "{"
                + "\"tag_name\":\"v1.4.0\","
                + "\"name\":\"Villiance 1.4.0\","
                + "\"draft\":false,"
                + "\"prerelease\":false,"
                + "\"assets\":["
                + "{\"name\":\"notes.txt\",\"browser_download_url\":\"https://github.com/Vyxorix/Villiance/releases/download/v1.4.0/notes.txt\",\"size\":12},"
                + "{\"name\":\"Villiance.apk\",\"browser_download_url\":\"https://github.com/Vyxorix/Villiance/releases/download/v1.4.0/Villiance.apk\",\"size\":1600000,\"digest\":\"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"}"
                + "]}";
        ReleasePolicy.Release release = ReleasePolicy.parseRelease(json);
        check(release.valid(), "release parsed");
        check(ReleasePolicy.offer("1.3.0", release) > 0, "1.4 is offered over 1.3");
        check(ReleasePolicy.offer("1.4.0", release) == 0, "same version is not an update");
        check(ReleasePolicy.offer("9.0.0", release) < 0, "older release is not offered");
        ReleasePolicy.Release broken = ReleasePolicy.parseRelease("{");
        check(!broken.valid(), "broken json is invalid");
        ReleasePolicy.Release pre = ReleasePolicy.parseRelease("{\"tag_name\":\"v9.0.0\",\"prerelease\":true,\"assets\":[]}");
        check(!pre.valid(), "prerelease ignored");
        String evil = "{\"tag_name\":\"v9.0.0\",\"assets\":[{\"name\":\"Villiance.apk\",\"browser_download_url\":\"https://evil.example/Villiance.apk\",\"size\":1000}]}";
        check(!ReleasePolicy.parseRelease(evil).valid(), "foreign download url dropped");
    }

    private static void install() {
        eq(null, ReleasePolicy.installBlock("app.villiance.chess", "app.villiance.chess", 3, 4, true), "same app, newer code, same cert");
        check(ReleasePolicy.installBlock("app.villiance.chess", "other.app", 3, 4, true) != null, "other package blocked");
        check(ReleasePolicy.installBlock("app.villiance.chess", "app.villiance.chess", 4, 4, true) != null, "same code blocked");
        check(ReleasePolicy.installBlock("app.villiance.chess", "app.villiance.chess", 5, 4, true) != null, "downgrade blocked");
        check(ReleasePolicy.installBlock("app.villiance.chess", "app.villiance.chess", 3, 4, false) != null, "different cert blocked");
    }

    private static void redirects() {
        String start = "https://github.com/Vyxorix/Villiance/releases/download/v1.3/Villiance.apk";
        String assets = "https://release-assets.githubusercontent.com/github-production-release-asset/a";
        String objects = "https://objects.githubusercontent.com/github-production-release-asset/b";
        ReleasePolicy.Redirect chain = walk(start, false, new String[] {assets, objects});
        check(chain.ok() && objects.equals(chain.url), "two download redirects");
        check(!walk(start, false, new String[] {"http://objects.githubusercontent.com/a"}).ok(), "http redirect rejected");
        check(!walk(start, false, new String[] {"https://evil.example/Villiance.apk"}).ok(), "foreign redirect rejected");
        check(!walk(start, false, new String[] {"https://user@github.com/a.apk"}).ok(), "userinfo redirect rejected");
        check(!walk(start, false, new String[] {"https://github.com:444/a.apk"}).ok(), "odd port redirect rejected");
        check(!walk(start, false, new String[] {" https://github.com/a.apk"}).ok(), "whitespace location rejected");
        check(!ReleasePolicy.nextRedirect(start, false, null, 1).ok(), "missing location rejected");
        ReleasePolicy.Redirect fromApi = ReleasePolicy.nextRedirect(ReleasePolicy.API_URL, true, objects, 1);
        check(fromApi.ok() && objects.equals(fromApi.url), "api may redirect to a download host");
        check(!ReleasePolicy.nextRedirect(ReleasePolicy.API_URL, true, "https://api.github.com/repos/Vyxorix/Villiance/releases/1", 1).ok(), "api host is not a download");
        check(!ReleasePolicy.nextRedirect(ReleasePolicy.API_URL, true, "http://github.com/a.apk", 1).ok(), "api to http rejected");
        String[] six = new String[6];
        for (int i = 0; i < six.length; i++) six[i] = objects;
        check(!walk(start, false, six).ok(), "sixth redirect rejected");
        String[] five = new String[5];
        for (int i = 0; i < five.length; i++) five[i] = objects;
        check(walk(start, false, five).ok(), "five redirects still allowed");
        ReleasePolicy.Redirect relative = ReleasePolicy.nextRedirect(
                "https://github.com/Vyxorix/Villiance/releases/latest",
                false,
                "download/v1.3.1/Villiance.apk",
                1);
        check(relative.ok() && relative.url.endsWith("/download/v1.3.1/Villiance.apk"), "relative location resolved");
    }

    private static ReleasePolicy.Redirect walk(String start, boolean api, String[] locations) {
        String url = start;
        boolean stillApi = api;
        ReleasePolicy.Redirect step = ReleasePolicy.Redirect.ok(url);
        for (int i = 0; i < locations.length; i++) {
            step = ReleasePolicy.nextRedirect(url, stillApi, locations[i], i + 1);
            if (!step.ok()) return step;
            url = step.url;
            stillApi = false;
        }
        return step;
    }

    private static void ranges() {
        long size = 1672196L;
        long offset = 836098L;
        ReleasePolicy.ByteRange ok = ReleasePolicy.acceptContentRange("bytes 836098-1672195/1672196", offset, size);
        check(ok != null && ok.start == offset && ok.end == size - 1 && ok.total == size, "resume range matches the saved offset");
        check(ReleasePolicy.acceptContentRange("Bytes 0-9/10", 0, 10) != null, "range unit is case insensitive");
        check(ReleasePolicy.acceptContentRange("bytes 10-19/*", 10, 100) != null, "unknown total still has to start at the offset");
        check(ReleasePolicy.acceptContentRange("bytes 0-99/1672196", offset, size) == null, "range that does not start at the offset");
        check(ReleasePolicy.acceptContentRange("bytes 836098-1672195/99", offset, size) == null, "total that is not the published size");
        check(ReleasePolicy.acceptContentRange("bytes 0-10/10", 0, 10) == null, "end past the last byte");
        check(ReleasePolicy.acceptContentRange("bytes -5/10", 0, 10) == null, "suffix range rejected");
        check(ReleasePolicy.acceptContentRange("bytes nope", 0, 10) == null, "malformed range rejected");
        check(ReleasePolicy.acceptContentRange(null, 0, 10) == null, "missing range rejected");
        check(ReleasePolicy.acceptContentRange("bytes 0-1/2", 0, 0) == null, "unknown expected size rejected");
        check(ReleasePolicy.fullLengthMatches(null, size), "missing length is not a contradiction");
        check(ReleasePolicy.fullLengthMatches("1672196", size), "full length matches");
        check(!ReleasePolicy.fullLengthMatches("10", size), "short length rejected");
        check(!ReleasePolicy.fullLengthMatches("nope", size), "junk length rejected");
    }

    private static void files() {
        try {
            java.io.File dir = Files.createTempDirectory("villiance-upd").toFile();
            java.io.File done = new java.io.File(dir, "villiance-update.apk");
            java.io.File staging = ReleasePolicy.stagingApk(done);
            java.io.File partial = new java.io.File(dir, "villiance-update.apk.partial");
            Files.write(done.toPath(), "OLD".getBytes(StandardCharsets.UTF_8));
            check(!ReleasePolicy.promoteVerified(staging, done), "missing staging is not promoted");
            check(text(done).equals("OLD"), "previous apk stays when promote is refused");
            Files.write(staging.toPath(), "NEW".getBytes(StandardCharsets.UTF_8));
            check(ReleasePolicy.promoteVerified(staging, done), "verified file replaces the previous apk");
            check(text(done).equals("NEW"), "promoted bytes");
            check(!staging.exists(), "staging is gone after promote");
            check(!ReleasePolicy.backupApk(done).exists(), "backup is removed after promote");
            Files.write(done.toPath(), "OLD".getBytes(StandardCharsets.UTF_8));
            check(done.renameTo(ReleasePolicy.backupApk(done)), "park the finished apk");
            ReleasePolicy.recoverFinished(done);
            check(text(done).equals("OLD"), "interrupted promote is restored");
            Files.write(partial.toPath(), "x".getBytes(StandardCharsets.UTF_8));
            Files.write(staging.toPath(), "y".getBytes(StandardCharsets.UTF_8));
            ReleasePolicy.discardIncomplete(partial, staging);
            check(!partial.exists() && !staging.exists(), "incomplete files are removed");
            check(done.isFile(), "discard does not touch the installable apk");
        } catch (Exception err) {
            fail("file recovery " + err);
        }
    }

    private static String text(java.io.File file) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            byte[] buf = new byte[64];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static byte[] zipBytes() {
        try {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            ZipOutputStream zip = new ZipOutputStream(raw);
            zip.putNextEntry(new ZipEntry("readme.txt"));
            zip.write("ok".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.close();
            return raw.toByteArray();
        } catch (Exception err) {
            throw new RuntimeException(err);
        }
    }

    private static void eq(int want, int got, String name) {
        if (want != got) fail(name + " got " + got);
    }

    private static void eq(String want, String got, String name) {
        if (want == null ? got != null : !want.equals(got)) fail(name + " got " + got);
    }

    private static void check(boolean ok, String name) {
        if (!ok) fail(name);
    }

    private static void fail(String name) {
        failed++;
        System.err.println("FAIL " + name);
    }
}
