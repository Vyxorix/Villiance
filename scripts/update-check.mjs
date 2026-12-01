import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import {
  allowedDownloadUrl,
  compareVersions,
  offer,
  parseRelease,
  shouldAutoCheck,
} from "../src/lib/updates.ts";

assert.equal(compareVersions("1.2.0", "v1.2"), 0);
assert.equal(compareVersions("1.2", "1.2.0"), 0);
assert.ok(compareVersions("1.2.0", "1.3") > 0);
assert.ok(compareVersions("1.10.0", "1.9") < 0);
assert.equal(compareVersions("nope", "1.0"), null);

const now = 1_000_000_000;
assert.equal(shouldAutoCheck(false, 0, 0, now), false);
assert.equal(shouldAutoCheck(true, now - 1000, 0, now), false);
assert.equal(shouldAutoCheck(true, 0, 0, now), true);

assert.equal(allowedDownloadUrl("https://github.com/Vyxorix/Villiance/releases/download/v1.2/Villiance.apk"), true);
assert.equal(allowedDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/x"), true);
assert.equal(allowedDownloadUrl("http://github.com/a.apk"), false);
assert.equal(allowedDownloadUrl("https://github.com.evil.example/a.apk"), false);
assert.equal(allowedDownloadUrl("https://user@github.com/a.apk"), false);

const release = parseRelease({
  tag_name: "v1.4.0",
  draft: false,
  prerelease: false,
  assets: [
    {
      name: "Villiance.apk",
      browser_download_url: "https://github.com/Vyxorix/Villiance/releases/download/v1.4.0/Villiance.apk",
      size: 1600000,
      digest: "sha256:" + "ab".repeat(32),
    },
  ],
});
assert.equal(release.problem, "");
assert.ok(offer("1.3.0", release) > 0);
assert.equal(offer("1.4.0", release), 0);
assert.ok(parseRelease({ tag_name: "v9", prerelease: true, assets: [] }).problem);
assert.ok(
  parseRelease({
    tag_name: "v9",
    assets: [{ name: "Villiance.apk", browser_download_url: "https://evil.example/a.apk", size: 10 }],
  }).problem,
);

const root = fileURLToPath(new URL("..", import.meta.url));
const out = mkdtempSync(join(tmpdir(), "villiance-policy-"));
const compiled = spawnSync(
  "javac",
  [
    "-d",
    out,
    "android/app/src/main/java/app/villiance/chess/ReleasePolicy.java",
    "android/app/src/test/java/app/villiance/chess/ReleasePolicyTest.java",
  ],
  { cwd: root, encoding: "utf8" },
);
assert.equal(compiled.status, 0, compiled.stderr || compiled.stdout);
const ran = spawnSync("java", ["-cp", out, "app.villiance.chess.ReleasePolicyTest"], { encoding: "utf8" });
assert.equal(ran.status, 0, ran.stderr || ran.stdout);
console.log(ran.stdout.trim());
