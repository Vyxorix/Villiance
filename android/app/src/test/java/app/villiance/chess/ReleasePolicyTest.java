package app.villiance.chess;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ReleasePolicyTest {
    private static int failed;

    public static void main(String[] args) {
        versions();
        autoCheck();
        urls();
        digestAndZip();
        releaseJson();
        install();
        if (failed > 0) {
            System.err.println(failed + " update policy checks failed");
            System.exit(1);
        }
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
