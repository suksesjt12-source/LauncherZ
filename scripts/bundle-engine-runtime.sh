#!/usr/bin/env bash
set -euo pipefail

SDK_RECIPE="amphora-sdk/sdk/src/main/assets/amphora/recipe.json"
OUT_DIR="app/src/main/assets/amphora"
ARCHIVE_DIR="${RUNNER_TEMP:-/tmp}/launcherz-runtime"
mkdir -p "$OUT_DIR" "$ARCHIVE_DIR"
test -s "$SDK_RECIPE"
: "${GH_TOKEN:?GH_TOKEN is required to read Amphora Engine releases}"
# Pin the exact PR-tested runtime. Do not silently bundle an older "latest"
# production release while this runtime is still a test prerelease.
ENGINE_RUNTIME_TAG="test-amphora-wine-11.0-5ac922573f6b-wp-android-fsync-probe1-fex-727948a-gfx-3e68899e"
gh api "repos/suksesjt12-source/amphora-engine/releases/tags/$ENGINE_RUNTIME_TAG" > "$ARCHIVE_DIR/release.json"

readarray -t META < <(python3 - "$ARCHIVE_DIR/release.json" <<'PY'
import json, sys
release = json.load(open(sys.argv[1], encoding="utf-8"))
assets = [a for a in release.get("assets", []) if a["name"].endswith(".tar.xz") and a["name"].startswith("amphora-wine-")]
if len(assets) != 1:
    raise SystemExit(f"Expected exactly one runtime archive in latest release; found {len(assets)}")
asset = assets[0]
print(release["tag_name"])
print(asset["name"])
print(asset["browser_download_url"])
print(asset["size"])
PY
)

TAG="${META[0]}"
ASSET="${META[1]}"
URL="${META[2]}"
RELEASE_SIZE="${META[3]}"
NAME="${ASSET%.tar.xz}"
ARCHIVE="$OUT_DIR/$ASSET"

curl --fail --location --retry 4 --retry-all-errors "$URL" --output "$ARCHIVE"
ACTUAL_SIZE="$(stat -c '%s' "$ARCHIVE")"
test "$ACTUAL_SIZE" = "$RELEASE_SIZE"
SHA="$(sha256sum "$ARCHIVE" | awk '{print $1}')"

tar -tJf "$ARCHIVE" > "$ARCHIVE_DIR/files.txt"
grep -Eq '(^|/)amphora-runtime\.json$' "$ARCHIVE_DIR/files.txt"
MANIFEST_PATH="$(grep -E '(^|/)amphora-runtime\.json$' "$ARCHIVE_DIR/files.txt" | head -n 1)"
tar -xJOf "$ARCHIVE" "$MANIFEST_PATH" > "$ARCHIVE_DIR/runtime-manifest.json"
grep -Eq '(^|/)libvulkan_wrapper\.so$' "$ARCHIVE_DIR/files.txt"

python3 - "$SDK_RECIPE" "$ARCHIVE_DIR/runtime-manifest.json" "$OUT_DIR/recipe.json" "$NAME" "$URL" "$SHA" "$ACTUAL_SIZE" "$TAG" "5ac922573f6bf5a63bce6d0d00d57e6bf882588f" <<'PY'
import json, sys
recipe_path, manifest_path, output_path, name, url, sha, size, tag, expected_wine_commit = sys.argv[1:]
recipe = json.load(open(recipe_path, encoding="utf-8"))
manifest = json.load(open(manifest_path, encoding="utf-8"))
if manifest.get("abi") != "arm64-v8a":
    raise SystemExit("Latest Amphora Engine release is not Android ARM64")
if manifest.get("name") != name:
    raise SystemExit("Release archive name does not match its runtime manifest")
wine_commit = (manifest.get("wine") or {}).get("commit")
if wine_commit != expected_wine_commit:
    raise SystemExit(f"Runtime Wine commit {wine_commit!r} does not match the original Native HID runtime commit {expected_wine_commit}")
mesa = manifest.get("mesa") or {}
wrapper = mesa.get("vulkanWrapper")
if not wrapper or not wrapper.endswith("libvulkan_wrapper.so"):
    raise SystemExit("Runtime manifest does not declare the Vulkan Wrapper")
if not isinstance(manifest.get("files"), int) or not isinstance(manifest.get("bytes"), int):
    raise SystemExit("Runtime manifest is missing extracted file/byte totals")
recipe["runtime"] = {
    "name": name,
    "url": url,
    "sha256": sha,
    "size": int(size),
    "files": manifest["files"],
    "bytes": manifest["bytes"],
}
recipe["id"] = f'{recipe.get("id", "launcherz")}-engine-{tag}'
with open(output_path, "w", encoding="utf-8") as out:
    json.dump(recipe, out, ensure_ascii=False, indent=2)
    out.write("\n")
print(f'Runtime: {name}')
print(f'Wrapper: {wrapper}')
print(f'Wrapper commit: {manifest.get("wrapperCommit", "not recorded")}')
print(f'Archive bytes: {size}; SHA-256: {sha}')
print(f'Extracted files/bytes: {manifest["files"]}/{manifest["bytes"]}')
PY

echo "## LauncherZ runtime integration" >> "$GITHUB_STEP_SUMMARY"
echo "- Engine release: $TAG" >> "$GITHUB_STEP_SUMMARY"
echo "- Runtime: $NAME" >> "$GITHUB_STEP_SUMMARY"
echo "- Archive: $ACTUAL_SIZE bytes" >> "$GITHUB_STEP_SUMMARY"
echo "- SHA-256: $SHA" >> "$GITHUB_STEP_SUMMARY"
