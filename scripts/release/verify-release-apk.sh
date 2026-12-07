#!/usr/bin/env bash
# Release checks for one APK (1.0.0 preparation). Read-only: it changes nothing and builds nothing.
#   verify-release-apk.sh <apk> <expected versionName> [expected APK SHA-256]
# Checks, in addition to scripts/ci/verify-apk.sh (package, version, signature, no native code, no game files):
#   * the APK is byte-identical to the build that was tested on the phone (SHA-256, when given);
#   * versionName is exactly the expected one (verify-apk.sh only checks the prefix);
#   * runtime r6 is inside, stored (not compressed), with the pinned size and SHA-256 (app/embedded-runtime.properties),
#     and its index belongs to that package and lists every file of it;
#   * the game-sound ALSA plugin (arm64 ELF) and the display test program are inside.
# Needs ANDROID_HOME with build-tools (aapt2, apksigner), unzip, sha256sum.
set -euo pipefail
APK=${1:?usage: verify-release-apk.sh <apk> <version> [sha256]}
VERSION=${2:?usage: verify-release-apk.sh <apk> <version> [sha256]}
WANT_SHA=${3:-}
here="$(cd "$(dirname "$0")/../.." && pwd)"
props="$here/app/embedded-runtime.properties"
fail() { echo "::error::$*"; exit 1; }
ok() { echo "PASS  $*"; }

[ -f "$APK" ] || fail "APK not found: $APK"
apk_sha=$(sha256sum "$APK" | cut -d' ' -f1)
if [ -n "$WANT_SHA" ]; then
  [ "$apk_sha" = "$WANT_SHA" ] || fail "APK SHA-256 is $apk_sha; the tested build is $WANT_SHA (not the same file)"
  ok "APK is the tested build (SHA-256 $apk_sha)"
fi

bash "$here/scripts/ci/verify-apk.sh" "$APK" "$VERSION" > /tmp/verify-apk.out || { cat /tmp/verify-apk.out; fail "verify-apk.sh failed"; }
ok "package, signature, no native code, no game files (scripts/ci/verify-apk.sh)"
vname=$(sed -n 's/^| Version | \(.*\) (.*) |$/\1/p' /tmp/verify-apk.out)
[ "$vname" = "$VERSION" ] || fail "versionName is '$vname', expected exactly '$VERSION'"
ok "versionName $vname"

sha=$(sed -n 's/^sha256=//p' "$props"); size=$(sed -n 's/^size=//p' "$props")
unzip -v "$APK" assets/runtime/shc-runtime.zip > /tmp/rt-entry.txt 2> /dev/null || fail "runtime r6 is not in the APK"
grep -Eq " Stored .* assets/runtime/shc-runtime.zip$" /tmp/rt-entry.txt || fail "runtime package is compressed in the APK"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
unzip -p "$APK" assets/runtime/shc-runtime.zip > "$tmp/rt.zip"
got=$(sha256sum "$tmp/rt.zip" | cut -d' ' -f1); n=$(stat -c %s "$tmp/rt.zip")
[ "$got" = "$sha" ] && [ "$n" = "$size" ] || fail "runtime in the APK is $n bytes, $got; pinned: $size, $sha"
ok "runtime $(sed -n 's/^version=//p' "$props") inside, stored, $n bytes, SHA-256 $got (= pin)"
unzip -p "$APK" assets/runtime/shc-runtime.index > "$tmp/rt.index" 2> /dev/null || fail "runtime index is not in the APK"
grep -q "$sha" "$tmp/rt.index" || fail "runtime index does not name the pinned package"
files=$(grep -c "^f	" "$tmp/rt.index" || true)
zipfiles=$(unzip -Z1 "$tmp/rt.zip" | grep -vc '/$')
[ "$files" = "$zipfiles" ] || fail "index lists $files files, the runtime package has $zipfiles"
ok "runtime index names the pinned package and lists all $files files"

plugin=assets/audio/libasound_module_pcm_shc.so
unzip -p "$APK" "$plugin" > "$tmp/plugin.so" 2> /dev/null || fail "game-sound plugin ($plugin) is not in the APK"
# ELF magic, 64-bit (EI_CLASS 2), e_machine 0xB7 = AArch64
[ "$(head -c 4 "$tmp/plugin.so" | od -An -tx1 | tr -d ' ')" = "7f454c46" ] || fail "game-sound plugin is not an ELF file"
[ "$(od -An -tx1 -j4 -N1 "$tmp/plugin.so" | tr -d ' ')" = "02" ] || fail "game-sound plugin is not 64-bit"
[ "$(od -An -tx1 -j18 -N2 "$tmp/plugin.so" | tr -d ' ')" = "b700" ] || fail "game-sound plugin is not arm64"
ok "game-sound plugin inside (arm64 ELF, SHA-256 $(sha256sum "$tmp/plugin.so" | cut -d' ' -f1))"
unzip -l "$APK" assets/shc-display-test.exe > /dev/null 2>&1 || fail "display test program is not in the APK"
ok "display test program inside"
echo "All release checks passed for $(basename "$APK") ($VERSION)."
