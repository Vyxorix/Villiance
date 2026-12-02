package app.villiance.chess;

import java.io.File;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure rules for GitHub release checks, download URLs, and install safety.
 * No Android APIs, so the decisions can be tested on their own.
 */
public final class ReleasePolicy {
    public static final long AUTO_INTERVAL_MS = 12L * 60 * 60 * 1000;
    public static final long ERROR_COOLDOWN_MS = 15L * 60 * 1000;
    public static final long MAX_APK_BYTES = 80L * 1024 * 1024;
    /** Follow at most this many redirects. The next one is refused. */
    public static final int MAX_REDIRECTS = 5;
    public static final String API_URL = "https://api.github.com/repos/Vyxorix/Villiance/releases/latest";

    private ReleasePolicy() {}

    public static final class Asset {
        public final String name;
        public final String url;
        public final String digest;
        public final long size;

        public Asset(String name, String url, String digest, long size) {
            this.name = name;
            this.url = url;
            this.digest = digest == null ? "" : digest;
            this.size = size;
        }
    }

    public static final class Release {
        public final String version;
        public final String tag;
        public final Asset asset;
        public final String problem;

        private Release(String version, String tag, Asset asset, String problem) {
            this.version = version == null ? "" : version;
            this.tag = tag == null ? "" : tag;
            this.asset = asset;
            this.problem = problem == null ? "" : problem;
        }

        public static Release ok(String version, String tag, Asset asset) {
            return new Release(version, tag, asset, "");
        }

        public static Release invalid(String problem) {
            return new Release("", "", null, problem);
        }

        public boolean valid() {
            return problem.isEmpty() && asset != null;
        }
    }

    public static int[] parseVersion(String raw) {
        if (raw == null) return null;
        String text = raw.trim();
        if (text.startsWith("v") || text.startsWith("V")) text = text.substring(1).trim();
        int start = -1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                start = i;
                break;
            }
        }
        if (start < 0) return null;
        text = text.substring(start);
        int end = 0;
        while (end < text.length()) {
            char c = text.charAt(end);
            if ((c >= '0' && c <= '9') || c == '.') end++;
            else break;
        }
        text = text.substring(0, end);
        if (text.isEmpty() || text.charAt(0) == '.' || text.charAt(text.length() - 1) == '.' || text.contains("..")) {
            return null;
        }
        String[] parts = text.split("\\.");
        if (parts.length == 0 || parts.length > 8) return null;
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty() || parts[i].length() > 6) return null;
            try {
                out[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException err) {
                return null;
            }
        }
        return out;
    }

    /** Positive when the candidate is newer. MIN_VALUE when either side is not a version. */
    public static int compareVersions(String installed, String candidate) {
        int[] left = parseVersion(installed);
        int[] right = parseVersion(candidate);
        if (left == null || right == null) return Integer.MIN_VALUE;
        int n = Math.max(left.length, right.length);
        for (int i = 0; i < n; i++) {
            int a = i < left.length ? left[i] : 0;
            int b = i < right.length ? right[i] : 0;
            if (a != b) return Integer.compare(b, a);
        }
        return 0;
    }

    public static boolean shouldAutoCheck(boolean enabled, long lastOk, long lastError, long now) {
        if (!enabled) return false;
        if (lastOk > 0 && now >= lastOk && now - lastOk < AUTO_INTERVAL_MS) return false;
        if (lastError > 0 && now >= lastError && now - lastError < ERROR_COOLDOWN_MS) return false;
        return true;
    }

    public static boolean allowedApiUrl(String url) {
        return API_URL.equals(url);
    }

    public static boolean allowedDownloadUrl(String url) {
        if (url == null || url.length() > 2000) return false;
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c <= ' ' || c == 0x7f) return false;
        }
        int scheme = url.indexOf("://");
        if (scheme <= 0) return false;
        if (!url.substring(0, scheme).equalsIgnoreCase("https")) return false;
        String rest = url.substring(scheme + 3);
        if (rest.startsWith("/") || rest.contains("@")) return false;
        int slash = rest.indexOf('/');
        String authority = slash < 0 ? rest : rest.substring(0, slash);
        if (authority.isEmpty() || authority.indexOf(':') >= 0) return false;
        String host = authority.toLowerCase(Locale.US);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.equals("github.com")) return true;
        if (host.equals("objects.githubusercontent.com")) return true;
        if (host.equals("release-assets.githubusercontent.com")) return true;
        return host.endsWith(".githubusercontent.com") && host.indexOf("..") < 0;
    }

    public static boolean digestSupported(String digest) {
        if (digest == null || digest.isEmpty()) return true;
        String value = digest.trim().toLowerCase(Locale.US);
        if (!value.startsWith("sha256:")) return false;
        String hex = value.substring(7);
        if (hex.length() != 64) return false;
        for (int i = 0; i < hex.length(); i++) {
            char c = hex.charAt(i);
            boolean digit = c >= '0' && c <= '9';
            boolean letter = c >= 'a' && c <= 'f';
            if (!digit && !letter) return false;
        }
        return true;
    }

    public static boolean sha256Matches(byte[] data, String digest) {
        if (data == null || digest == null || digest.isEmpty() || !digestSupported(digest)) return false;
        String expect = digest.trim().toLowerCase(Locale.US).substring("sha256:".length());
        return expect.equals(sha256Hex(data));
    }

    public static String sha256Hex(byte[] data) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(data);
            StringBuilder out = new StringBuilder(dig.length * 2);
            for (byte b : dig) {
                out.append(Character.forDigit((b >> 4) & 0xf, 16));
                out.append(Character.forDigit(b & 0xf, 16));
            }
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException err) {
            return "";
        }
    }

    public static boolean zipComplete(byte[] data) {
        if (data == null || data.length < 22) return false;
        if (data[0] != 'P' || data[1] != 'K' || data[2] != 3 || data[3] != 4) return false;
        return zipTailValid(data, data.length);
    }

    /** `tail` is the end of a file whose full length is `totalLength`. */
    public static boolean zipTailValid(byte[] tail, long totalLength) {
        if (tail == null || tail.length < 22 || totalLength < 22) return false;
        int from = tail.length - 22;
        int min = (int) Math.max(0, tail.length - (22 + 65535));
        for (int i = from; i >= min; i--) {
            if (tail[i] != 'P' || tail[i + 1] != 'K' || tail[i + 2] != 5 || tail[i + 3] != 6) continue;
            int comment = (tail[i + 20] & 0xff) | ((tail[i + 21] & 0xff) << 8);
            long eocdAt = totalLength - tail.length + i;
            return eocdAt + 22L + comment == totalLength;
        }
        return false;
    }

    /**
     * Null when the file may replace the installed app and keep its data.
     * Anything else is a reason to refuse.
     */
    public static String installBlock(
            String installedPkg,
            String newPkg,
            long installedCode,
            long newCode,
            boolean sameCert) {
        if (installedPkg == null || newPkg == null || !installedPkg.equals(newPkg)) {
            return "This file is not a Villiance update.";
        }
        if (!sameCert) return "The update is signed differently, so it was not installed.";
        if (newCode <= installedCode) return "This file is not newer than the installed app.";
        return null;
    }

    public static Release parseRelease(String json) {
        Object root;
        try {
            root = Json.parse(json);
        } catch (IllegalArgumentException err) {
            return Release.invalid("The release information was not valid.");
        }
        if (!(root instanceof Map)) return Release.invalid("The release information was not valid.");
        @SuppressWarnings("unchecked")
        Map<String, Object> doc = (Map<String, Object>) root;
        if (truth(doc.get("draft")) || truth(doc.get("prerelease"))) {
            return Release.invalid("The latest release is not a finished version.");
        }
        String tag = string(doc.get("tag_name"));
        String name = string(doc.get("name"));
        String version = parseVersion(tag) != null ? tag : name;
        if (parseVersion(version) == null) return Release.invalid("The latest release had no version.");
        Object assets = doc.get("assets");
        if (!(assets instanceof List)) return Release.invalid("The latest release did not include an Android app.");
        List<Asset> found = new ArrayList<Asset>();
        for (Object item : (List<?>) assets) {
            if (!(item instanceof Map)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> asset = (Map<String, Object>) item;
            String assetName = string(asset.get("name"));
            String url = string(asset.get("browser_download_url"));
            String digest = string(asset.get("digest"));
            long size = longValue(asset.get("size"));
            found.add(new Asset(assetName, url, digest, size));
        }
        Asset picked = pickApk(found);
        if (picked == null) return Release.invalid("The latest release did not include an Android app.");
        if (!digestSupported(picked.digest)) return Release.invalid("The release checksum is not one Villiance can check.");
        return Release.ok(version, tag, picked);
    }

    public static Asset pickApk(List<Asset> assets) {
        if (assets == null) return null;
        Asset fallback = null;
        for (Asset asset : assets) {
            if (asset == null || asset.name == null || asset.url == null) continue;
            if (!asset.name.toLowerCase(Locale.US).endsWith(".apk")) continue;
            if (!allowedDownloadUrl(asset.url)) continue;
            if (asset.size <= 0 || asset.size > MAX_APK_BYTES) continue;
            if ("Villiance.apk".equals(asset.name)) return asset;
            if (fallback == null) fallback = asset;
        }
        return fallback;
    }

    /** Positive when the release should be offered. 0 when current. Negative when unusable. */
    public static int offer(String installedVersion, Release release) {
        if (release == null || !release.valid()) return -1;
        int cmp = compareVersions(installedVersion, release.version);
        if (cmp == Integer.MIN_VALUE) return -1;
        return cmp;
    }

    public static boolean hopAllowed(String url, boolean api) {
        return api ? allowedApiUrl(url) : allowedDownloadUrl(url);
    }

    /** Absolute URL for a Location header, or null when it is empty or unsafe to parse. */
    public static String resolveRedirect(String current, String location) {
        if (current == null || location == null || location.isEmpty()) return null;
        for (int i = 0; i < location.length(); i++) {
            char c = location.charAt(i);
            if (c <= ' ' || c == 0x7f) return null;
        }
        try {
            return new URL(new URL(current), location).toString();
        } catch (Exception err) {
            return null;
        }
    }

    public static final class Redirect {
        public final String url;
        public final String problem;

        private Redirect(String url, String problem) {
            this.url = url;
            this.problem = problem == null ? "" : problem;
        }

        public static Redirect ok(String url) {
            return new Redirect(url, "");
        }

        public static Redirect bad(String problem) {
            return new Redirect(null, problem);
        }

        public boolean ok() {
            return url != null && problem.isEmpty();
        }
    }

    /**
     * Where the next request may go. `nextHop` counts redirects already chosen.
     * The destination is checked before it is returned. After the first hop only
     * download hosts are allowed, never the API host and never plain HTTP.
     */
    public static Redirect nextRedirect(String current, boolean api, String location, int nextHop) {
        if (nextHop > MAX_REDIRECTS) return Redirect.bad("redirects");
        if (!hopAllowed(current, api)) return Redirect.bad(api ? "api" : "url");
        String next = resolveRedirect(current, location);
        if (next == null || !allowedDownloadUrl(next)) return Redirect.bad("url");
        return Redirect.ok(next);
    }

    /** True when Content-Length is absent or exactly the published size. */
    public static boolean fullLengthMatches(String header, long expectedSize) {
        if (header == null) return true;
        String text = header.trim();
        if (text.isEmpty()) return true;
        try {
            return Long.parseLong(text) == expectedSize;
        } catch (NumberFormatException err) {
            return false;
        }
    }

    /** Inclusive byte span from a Content-Range header. `total` is -1 when the server sends a star. */
    public static final class ByteRange {
        public final long start;
        public final long end;
        public final long total;

        public ByteRange(long start, long end, long total) {
            this.start = start;
            this.end = end;
            this.total = total;
        }
    }

    /**
     * A 206 body may be appended only when this returns a range.
     * The first byte must be `offset`, and a known total must be `expectedSize`.
     */
    public static ByteRange acceptContentRange(String header, long offset, long expectedSize) {
        if (header == null || offset < 0 || expectedSize <= 0) return null;
        String text = header.trim();
        int space = text.indexOf(' ');
        if (space <= 0) return null;
        if (!text.substring(0, space).equalsIgnoreCase("bytes")) return null;
        String spec = text.substring(space + 1).trim();
        int slash = spec.indexOf('/');
        if (slash <= 0 || spec.indexOf('/', slash + 1) >= 0) return null;
        String span = spec.substring(0, slash).trim();
        String totalText = spec.substring(slash + 1).trim();
        int dash = span.indexOf('-');
        if (dash <= 0) return null;
        long start;
        long end;
        long total;
        try {
            start = Long.parseLong(span.substring(0, dash).trim());
            end = Long.parseLong(span.substring(dash + 1).trim());
            total = "*".equals(totalText) ? -1L : Long.parseLong(totalText);
        } catch (NumberFormatException err) {
            return null;
        }
        if (start != offset || end < start) return null;
        if (total >= 0) {
            if (total != expectedSize || end >= total) return null;
        } else if (end >= expectedSize) {
            return null;
        }
        return new ByteRange(start, end, total);
    }

    public static File backupApk(File finished) {
        return new File(finished.getParentFile(), finished.getName() + ".bak");
    }

    public static File stagingApk(File finished) {
        return new File(finished.getParentFile(), "villiance-update.apk.staging");
    }

    /** Put a parked APK back if a promote was interrupted. Never deletes a finished file. */
    public static void recoverFinished(File finished) {
        if (finished == null) return;
        File bak = backupApk(finished);
        if (finished.isFile()) {
            if (bak.exists()) bak.delete();
            return;
        }
        if (bak.isFile()) bak.renameTo(finished);
    }

    /**
     * Move a verified staging file into place. The previous file is parked and
     * restored if the swap fails, so a bad download cannot erase it first.
     */
    public static boolean promoteVerified(File staging, File finished) {
        if (staging == null || finished == null || !staging.isFile()) return false;
        if (finished.getParentFile() == null) return false;
        File bak = backupApk(finished);
        if (bak.exists() && !bak.delete()) return false;
        boolean had = finished.exists();
        if (had && !finished.renameTo(bak)) return false;
        if (!staging.renameTo(finished)) {
            if (had) bak.renameTo(finished);
            return false;
        }
        if (bak.exists()) bak.delete();
        return finished.isFile();
    }

    /** Drop an unfinished download. The installable APK is not one of these files. */
    public static void discardIncomplete(File partial, File staging) {
        if (partial != null && partial.isFile()) partial.delete();
        if (staging != null && staging.isFile()) staging.delete();
    }

    private static boolean truth(Object value) {
        return value instanceof Boolean && (Boolean) value;
    }

    private static String string(Object value) {
        return value instanceof String ? (String) value : "";
    }

    private static long longValue(Object value) {
        if (value instanceof Long) return (Long) value;
        if (value instanceof Integer) return (Integer) value;
        if (value instanceof Double) return ((Double) value).longValue();
        return -1;
    }

    static final class Json {
        private final String s;
        private int i;

        private Json(String s) {
            this.s = s == null ? "" : s;
        }

        static Object parse(String raw) {
            Json parser = new Json(raw);
            Object value = parser.value();
            parser.skip();
            if (parser.i != parser.s.length()) throw new IllegalArgumentException("trailing");
            return value;
        }

        private Object value() {
            skip();
            if (i >= s.length()) throw new IllegalArgumentException("end");
            char c = s.charAt(i);
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (c == 't') return literal("true", Boolean.TRUE);
            if (c == 'f') return literal("false", Boolean.FALSE);
            if (c == 'n') return literal("null", null);
            return number();
        }

        private Map<String, Object> object() {
            expect('{');
            Map<String, Object> map = new LinkedHashMap<String, Object>();
            skip();
            if (peek('}')) {
                i++;
                return map;
            }
            while (true) {
                skip();
                String key = string();
                skip();
                expect(':');
                map.put(key, value());
                skip();
                if (peek('}')) {
                    i++;
                    return map;
                }
                expect(',');
            }
        }

        private List<Object> array() {
            expect('[');
            List<Object> list = new ArrayList<Object>();
            skip();
            if (peek(']')) {
                i++;
                return list;
            }
            while (true) {
                list.add(value());
                skip();
                if (peek(']')) {
                    i++;
                    return list;
                }
                expect(',');
            }
        }

        private String string() {
            expect('"');
            StringBuilder out = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return out.toString();
                if (c == '\\') {
                    if (i >= s.length()) throw new IllegalArgumentException("escape");
                    char e = s.charAt(i++);
                    if (e == '"' || e == '\\' || e == '/') out.append(e);
                    else if (e == 'b') out.append('\b');
                    else if (e == 'f') out.append('\f');
                    else if (e == 'n') out.append('\n');
                    else if (e == 'r') out.append('\r');
                    else if (e == 't') out.append('\t');
                    else if (e == 'u') {
                        if (i + 4 > s.length()) throw new IllegalArgumentException("unicode");
                        int code = Integer.parseInt(s.substring(i, i + 4), 16);
                        out.append((char) code);
                        i += 4;
                    } else throw new IllegalArgumentException("escape");
                } else if (c < 0x20) {
                    throw new IllegalArgumentException("control");
                } else {
                    out.append(c);
                }
            }
            throw new IllegalArgumentException("string");
        }

        private Object number() {
            int start = i;
            if (peek('-')) i++;
            if (i >= s.length() || s.charAt(i) < '0' || s.charAt(i) > '9') throw new IllegalArgumentException("number");
            if (s.charAt(i) == '0') i++;
            else while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9') i++;
            boolean frac = false;
            if (i < s.length() && s.charAt(i) == '.') {
                frac = true;
                i++;
                if (i >= s.length() || s.charAt(i) < '0' || s.charAt(i) > '9') throw new IllegalArgumentException("number");
                while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9') i++;
            }
            String text = s.substring(start, i);
            if (!frac) {
                try {
                    return Long.parseLong(text);
                } catch (NumberFormatException err) {
                    return Double.parseDouble(text);
                }
            }
            return Double.parseDouble(text);
        }

        private Object literal(String word, Object value) {
            if (!s.startsWith(word, i)) throw new IllegalArgumentException(word);
            i += word.length();
            return value;
        }

        private void skip() {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c != ' ' && c != '\n' && c != '\r' && c != '\t') return;
                i++;
            }
        }

        private boolean peek(char c) {
            return i < s.length() && s.charAt(i) == c;
        }

        private void expect(char c) {
            if (!peek(c)) throw new IllegalArgumentException(String.valueOf(c));
            i++;
        }
    }
}
