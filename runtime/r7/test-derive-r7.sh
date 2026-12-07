#!/usr/bin/env bash
# Self-test of runtime/scripts/derive-runtime-r7.py with a small fake r6 package and a fake Debian archive on
# localhost (no network; the real run is in .github/workflows/runtime-r7.yml).
#   test-derive-r7.sh <x86-64 ntdll.so that needs libgcc_s.so.1> <x86-64 libgcc_s.so.1 to stand in for Debian's>
#                     <Box64 x64lib folder>
set -euo pipefail
here="$(cd "$(dirname "$0")/../.." && pwd)"
NTDLL=$(realpath "$1"); LIBGCC=$(realpath "$2"); X64=$(realpath "$3")
t=$(mktemp -d); srv=""; trap '[ -z "$srv" ] || kill "$srv" 2> /dev/null || true; rm -rf "$t"' EXIT
ok() { echo "PASS  $*"; }
die() { echo "FAIL  $*"; exit 1; }

# fake r6 package
r="$t/r6"; mkdir -p "$r/lib/x86_64-linux-gnu" "$r/wine/lib/wine/x86_64-unix" "$r/licenses/debian" "$r/bin"
cp -L "$X64"/* "$r/lib/x86_64-linux-gnu/"
cp "$NTDLL" "$r/wine/lib/wine/x86_64-unix/ntdll.so"
printf 'box64\n' > "$r/bin/box64"; chmod 755 "$r/bin/box64" "$r/lib/x86_64-linux-gnu/libcrypto.so.1.1"
echo "r6-box64-v0.3.8-test" > "$r/RUNTIME_VERSION"
printf 'Box64 v0.3.8 (MIT)\n  lib/x86_64-linux-gnu/: x86-64 runtime libraries from Box64 x64lib/ (GCC libraries: GPL-3.0 with GCC Runtime Library Exception)\nWine 11.0\n' > "$r/licenses/SOURCES.txt"
echo "arm64 copyright" > "$r/licenses/debian/libgcc-s1.copyright"
python3 -I "$here/runtime/scripts/package_runtime.py" "$r" "$t/r6.zip" "r6-box64-v0.3.8-test" > /dev/null
printf 'sha256=%s\nsize=%s\n' "$(sha256sum "$t/r6.zip" | cut -d' ' -f1)" "$(stat -c %s "$t/r6.zip")" > "$t/r6.properties"

# fake Debian amd64 archive
a="$t/archive"; mkdir -p "$a/dists/trixie/main/binary-amd64" "$a/dists/trixie/main/source" "$a/pool/main/g/gcc-14"
mk() { # package files...
  local d="$t/deb/$1"; rm -rf "$d"; mkdir -p "$d/DEBIAN"; local p=$1; shift
  printf 'Package: %s\nVersion: 14.2.0-19\nArchitecture: amd64\nMaintainer: t <t@t>\nDescription: t\n' "$p" > "$d/DEBIAN/control"
  while [ $# -gt 0 ]; do mkdir -p "$d/$(dirname "$1")"; cp "$2" "$d/$1"; shift 2; done
  dpkg-deb --root-owner-group -b "$d" "$a/pool/main/g/gcc-14/${p}_14.2.0-19_amd64.deb" > /dev/null
  local f="$a/pool/main/g/gcc-14/${p}_14.2.0-19_amd64.deb"
  printf 'Package: %s\nVersion: 14.2.0-19\nArchitecture: amd64\nSource: gcc-14\nFilename: pool/main/g/gcc-14/%s\nSHA256: %s\n\n' \
    "$p" "$(basename "$f")" "$(sha256sum "$f" | cut -d' ' -f1)" >> "$t/Packages"
}
: > "$t/Packages"
echo "Debian gcc copyright (test)" > "$t/copyright"
mk libgcc-s1 usr/lib/x86_64-linux-gnu/libgcc_s.so.1 "$LIBGCC"
mk gcc-14-base usr/share/doc/gcc-14-base/copyright "$t/copyright"
echo dsc > "$a/pool/main/g/gcc-14/gcc-14_14.2.0-19.dsc"
printf 'Package: gcc-14\nVersion: 14.2.0-19\nDirectory: pool/main/g/gcc-14\nChecksums-Sha256:\n %s 4 gcc-14_14.2.0-19.dsc\n\n' \
  "$(sha256sum "$a/pool/main/g/gcc-14/gcc-14_14.2.0-19.dsc" | cut -d' ' -f1)" > "$t/Sources"
xz -c "$t/Packages" > "$a/dists/trixie/main/binary-amd64/Packages.xz"
xz -c "$t/Sources" > "$a/dists/trixie/main/source/Sources.xz"
{ echo "Date: test"; echo "SHA256:"
  for i in main/binary-amd64/Packages.xz main/source/Sources.xz; do
    echo " $(sha256sum "$a/dists/trixie/$i" | cut -d' ' -f1) $(stat -c %s "$a/dists/trixie/$i") $i"; done; } > "$a/dists/trixie/InRelease"
port=$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')
(cd "$a" && exec python3 -m http.server "$port" --bind 127.0.0.1 > /dev/null 2>&1) & srv=$!
sleep 1

# shellcheck disable=SC2120
run() { python3 -I "$here/runtime/scripts/derive-runtime-r7.py" --r6 "$t/r6.zip" --out "$t/out" --r6-props "$t/r6.properties" \
  --archive-base "http://127.0.0.1:$port" --no-signature-check "$@"; }
run > "$t/d.log" 2>&1 || { cat "$t/d.log"; die "derivation"; }
z=$(ls "$t"/out/shc-runtime-r7-*.zip)
[ "$(basename "$z")" = "shc-runtime-r7-box64-v0.3.8-test.zip" ] || die "name $(basename "$z")"
[ "$(unzip -p "$z" RUNTIME_VERSION)" = "r7-box64-v0.3.8-test" ] || die "RUNTIME_VERSION"
cmp -s <(unzip -p "$z" lib/x86_64-linux-gnu/libgcc_s.so.1) "$LIBGCC" || die "libgcc_s is not the Debian file"
[ "$(unzip -Z1 "$z" | grep -c '^lib/x86_64-linux-gnu/.')" = 1 ] || die "other x86-64 files left"
unzip -p "$z" SHC_RUNTIME_MANIFEST | grep -q $'^version\tr7-box64-v0.3.8-test$' || die "manifest version"
! unzip -p "$z" SHC_RUNTIME_MANIFEST | grep -q 'x86_64-linux-gnu' || die "manifest still lists removed files"
unzip -p "$z" SHC_RUNTIME_MANIFEST | grep -q $'^x\tbin/box64$' || die "manifest lost other entries"
unzip -p "$z" licenses/SOURCES.txt | grep -q 'libgcc_s.so.1 (runtime r7): Debian trixie amd64 libgcc-s1 14.2.0-19' || die "SOURCES.txt"
unzip -p "$z" licenses/X86_64-LIBRARIES.txt | grep -q "SHA-256: $(sha256sum "$LIBGCC" | cut -d' ' -f1)" || die "notice"
cmp -s <(unzip -p "$z" licenses/debian/libgcc-s1-amd64.copyright) "$t/copyright" || die "copyright"
cmp -s <(unzip -p "$z" wine/lib/wine/x86_64-unix/ntdll.so) "$NTDLL" || die "ntdll changed"
grep -q '^PASS: no other difference' "$t/out/COMPARISON.md" || die "comparison"
grep -q 'Wine ntdll.so needs from libgcc_s.so.1: versions GCC_' "$t/out/COMPARISON.md" || { cat "$t/out/COMPARISON.md"; die "ntdll check"; }
ok "r7 derived: only lib/x86_64-linux-gnu/, version, manifest, SOURCES.txt changed; notices added; comparison PASS"

# the same input gives the same bytes (reproducible)
first=$(sha256sum "$z" | cut -d' ' -f1); rm -rf "$t/out"; run > /dev/null 2>&1
[ "$(sha256sum "$z" | cut -d' ' -f1)" = "$first" ] || die "not reproducible"
ok "derivation is reproducible (same SHA-256 twice)"

# the comparison refuses any other change
python3 -I - "$z" "$t/bad.zip" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as a, zipfile.ZipFile(sys.argv[2], 'w', zipfile.ZIP_DEFLATED) as b:
    for i in a.infolist():
        d = a.read(i.filename)
        if i.filename == 'bin/box64':
            d = b'changed\n'
        b.writestr(i, d)
PY
if python3 -I "$here/runtime/scripts/derive-runtime-r7.py" --compare "$t/r6.zip" "$t/bad.zip" --out "$t/cmp" > "$t/c.log" 2>&1; then
  die "an unrelated change was accepted"; fi
grep -q 'changed entries are' "$t/c.log" || die "message"
ok "comparison fails when any other file differs"

# a wrong input package is refused
printf 'sha256=%s\nsize=1\n' "$(printf x | sha256sum | cut -d' ' -f1)" > "$t/r6.properties"
if run > "$t/w.log" 2>&1; then die "wrong r6 accepted"; fi
grep -q 'input is not runtime r6' "$t/w.log" || die "wrong-input message"
ok "input that is not the pinned r6 is refused"
echo "All derive-runtime-r7 self-tests passed."
