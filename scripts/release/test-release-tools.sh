#!/usr/bin/env bash
# Self-tests of the release tools with small local fixtures (no network, no GitHub, nothing published).
#   test-release-tools.sh
# 1. scripts/ci/get-runtime-r6.sh: permanent archive first, falls back to the original artifact and to verified
#    copies, refuses files that are not the pinned package, fails when nothing is left.
# 2. scripts/release/collect-runtime-sources.py: a tiny fake Debian archive served on localhost; identical files
#    attribute packages, the patched Xvfb and the rebuilt glibc are classified, an unexplained file is reported,
#    sources are downloaded and checked against the index.
# Needs bash, python3, dpkg-deb, xz, zip/unzip, sha256sum.
set -euo pipefail
here="$(cd "$(dirname "$0")/../.." && pwd)"
t=$(mktemp -d); srv=""; trap '[ -z "$srv" ] || kill "$srv" 2> /dev/null || true; rm -rf "$t"' EXIT
pass=0
ok() { echo "PASS  $*"; pass=$((pass+1)); }
die() { echo "FAIL  $*"; exit 1; }

# ---------- 1. get-runtime-r6.sh ----------
mkdir -p "$t/bin" "$t/fake"
head -c 4096 /dev/urandom > "$t/pkg.zip"
psha=$(sha256sum "$t/pkg.zip" | cut -d' ' -f1)
cat > "$t/props" <<EOF
version=r6
sha256=$psha
size=4096
file=pkg.zip
source_run=111
source_artifact=shc-runtime-package
EOF
cat > "$t/bin/gh" <<'EOF'
#!/usr/bin/env bash
# fake gh: release download / artifacts of a run / artifact zip / artifacts by name
F=$FAKE
case "$1 $2" in
  "release download")
    dir=.; pat=; tag=$3; shift 3
    while [ $# -gt 0 ]; do case "$1" in --dir) dir=$2; shift 2;; --pattern) pat=$2; shift 2;; *) shift;; esac; done
    [ -f "$F/release-$tag/$pat" ] || { echo "release not found" >&2; exit 1; }
    cp "$F/release-$tag/$pat" "$dir/";;
  "api repos/o/r/actions/runs/111/artifacts") [ -f "$F/art-1/pkg.zip" ] && echo 1; true;;
  "api repos/o/r/actions/artifacts/1/zip") (cd "$F/art-1" && zip -q - pkg.zip);;
  "api repos/o/r/actions/artifacts/2/zip") (cd "$F/art-2" && zip -q - pkg.zip);;
  "api repos/o/r/actions/artifacts?name=shc-runtime-r6-verified&per_page=30") [ -f "$F/art-2/pkg.zip" ] && echo 2; true;;
  *) echo "fake gh: unexpected: $*" >&2; exit 1;;
esac
EOF
chmod +x "$t/bin/gh"
run_get() { rm -rf "$t/out"; PATH="$t/bin:$PATH" FAKE="$t/fake" GITHUB_REPOSITORY=o/r SHC_RUNTIME_PROPS="$t/props" \
  bash "$here/scripts/ci/get-runtime-r6.sh" "$t/out" > "$t/get.log" 2>&1; }

mkdir -p "$t/fake/release-runtime-r6" "$t/fake/art-1" "$t/fake/art-2"
cp "$t/pkg.zip" "$t/fake/release-runtime-r6/"; cp "$t/pkg.zip" "$t/fake/art-1/"; cp "$t/pkg.zip" "$t/fake/art-2/"
run_get && grep -q "permanent archive" "$t/out/source.txt" && cmp -s "$t/out/pkg.zip" "$t/pkg.zip" \
  || { cat "$t/get.log"; die "archive used first"; }
ok "get-runtime-r6: permanent archive is used first"
head -c 4096 /dev/urandom > "$t/fake/release-runtime-r6/pkg.zip"
run_get && grep -q "original run 111" "$t/out/source.txt" && grep -q "not the pinned package" "$t/get.log" \
  || { cat "$t/get.log"; die "wrong archive bytes"; }
ok "get-runtime-r6: archive with other bytes is refused, original artifact used"
rm -rf "$t/fake/release-runtime-r6" "$t/fake/art-1"
run_get && grep -q "verified copy, artifact 2" "$t/out/source.txt" || { cat "$t/get.log"; die "verified copy"; }
ok "get-runtime-r6: no archive, no original: verified copy used"
rm -rf "$t/fake/art-2"
if run_get; then cat "$t/get.log"; die "must fail when nothing is left"; fi
grep -q "do not substitute" "$t/get.log" || die "error message"
ok "get-runtime-r6: fails (no substitute) when no source is left"

# ---------- 2. collect-runtime-sources.py ----------
a="$t/archive"; mkdir -p "$a/dists/trixie/main/binary-arm64" "$a/dists/trixie/main/source" "$a/pool/main" "$a/up"
mkdeb() {  # name version source  file=content...
  local name=$1 ver=$2 src=$3; shift 3
  local d="$t/deb/$name"; rm -rf "$d"; mkdir -p "$d/DEBIAN"
  printf 'Package: %s\nVersion: %s\nArchitecture: arm64\nMaintainer: t <t@t>\nDescription: t\n' "$name" "$ver" > "$d/DEBIAN/control"
  for fc in "$@"; do mkdir -p "$d/$(dirname "${fc%%=*}")"; printf '%s' "${fc#*=}" > "$d/${fc%%=*}"; done
  dpkg-deb --root-owner-group -b "$d" "$a/pool/main/${name}_${ver}_arm64.deb" > /dev/null
  local f="$a/pool/main/${name}_${ver}_arm64.deb"
  printf 'Package: %s\nVersion: %s\nArchitecture: arm64\nSource: %s\nFilename: pool/main/%s\nSize: %s\nSHA256: %s\n\n' \
    "$name" "$ver" "$src" "$(basename "$f")" "$(stat -c %s "$f")" "$(sha256sum "$f" | cut -d' ' -f1)" >> "$t/Packages"
}
: > "$t/Packages"
mkdeb libfoo1 1.0-1 foo usr/lib/aarch64-linux-gnu/libfoo.so.1=FOO usr/share/doc/libfoo1/copyright=c
mkdeb xvfb 2:21.1-1 "xorg-server (2:21.1-1)" usr/bin/Xvfb=XVFB-ORIGINAL
mkdeb libc6 2.41-12 glibc usr/lib/aarch64-linux-gnu/libc.so.6=DEBIAN-LIBC usr/lib/aarch64-linux-gnu/gconv/X.so=GCONV
mkdeb unused 1.0 unused usr/lib/aarch64-linux-gnu/libunused.so=U
for s in "foo 1.0-1" "xorg-server 2:21.1-1" "glibc 2.41-12"; do
  set -- $s; f="$a/pool/main/$1_${2#*:}.dsc"; printf 'dsc of %s\n' "$1" > "$f"
  printf 'Package: %s\nVersion: %s\nDirectory: pool/main\nChecksums-Sha256:\n %s %s %s\n\n' "$1" "$2" \
    "$(sha256sum "$f" | cut -d' ' -f1)" "$(stat -c %s "$f")" "$(basename "$f")" >> "$t/Sources"
done
xz -c "$t/Packages" > "$a/dists/trixie/main/binary-arm64/Packages.xz"
xz -c "$t/Sources" > "$a/dists/trixie/main/source/Sources.xz"
{ echo "Date: test"; echo "SHA256:"
  for i in main/binary-arm64/Packages.xz main/source/Sources.xz; do
    echo " $(sha256sum "$a/dists/trixie/$i" | cut -d' ' -f1) $(stat -c %s "$a/dists/trixie/$i") $i"; done
} > "$a/dists/trixie/InRelease"
# upstream files
for f in wine-11.0.tar.xz Wine-Builds-11.0.tar.gz glibc_2.41.orig.tar.xz box64-v0.3.8.tar.gz cnc-ddraw-v7.0.0.0.tar.gz; do
  echo "$f" > "$a/up/$f"; done
sed "s/^GLIBC_SRC_SHA256=.*/GLIBC_SRC_SHA256=$(sha256sum "$a/up/glibc_2.41.orig.tar.xz" | cut -d' ' -f1)/" \
  "$here/runtime/versions.env" > "$t/versions.env"
# runtime zip: libfoo identical, Xvfb patched, libc.so.6 rebuilt, gconv identical, plus one unexplained file
r="$t/rt"; mkdir -p "$r/lib/aarch64-linux-gnu/gconv" "$r/x11" "$r/licenses/debian"
printf FOO > "$r/lib/aarch64-linux-gnu/libfoo.so.1"; printf XVFB-PATCHED > "$r/x11/Xvfb"
printf PROJECT-LIBC > "$r/lib/aarch64-linux-gnu/libc.so.6"; printf GCONV > "$r/lib/aarch64-linux-gnu/gconv/X.so"
printf c > "$r/licenses/debian/libfoo1.copyright"; printf c > "$r/licenses/debian/xvfb.copyright"
printf c > "$r/licenses/debian/libc6.copyright"; printf c > "$r/licenses/debian/unused.copyright"
printf MYSTERY > "$r/lib/aarch64-linux-gnu/libmystery.so"
(cd "$r" && zip -qr "$t/rt.zip" .)
port=$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')
(cd "$a" && exec python3 -m http.server "$port" --bind 127.0.0.1 > /dev/null 2>&1) & srv=$!
sleep 1
csrc() { SHC_VERSIONS_ENV="$t/versions.env" python3 -I "$here/scripts/release/collect-runtime-sources.py" \
  --runtime "$t/rt.zip" --out "$t/src" --archive-base "http://127.0.0.1:$port" --no-signature-check "$@"; }
set +e; csrc > "$t/c1.log" 2>&1; rc=$?; set -e
[ $rc = 2 ] || { cat "$t/c1.log"; die "unexplained file must give exit 2 (got $rc)"; }
python3 - "$t/src/sources.json" <<'PY' || { cat "$t/c1.log"; die "classification"; }
import json, sys
r = json.load(open(sys.argv[1]))
assert set(r['shipped']) == {'libfoo1', 'xvfb', 'libc6'}, r['shipped'].keys()
assert r['shipped']['xvfb']['changed'] == ['x11/Xvfb']
assert 'lib/aarch64-linux-gnu/libc.so.6' in r['replaced_by_project_build']
assert r['not_shipped'] == ['unused']
assert any('libmystery.so' in p for p in r['problems']) and len(r['problems']) == 1, r['problems']
assert {s['source'] for s in r['sources']} == {'foo', 'xorg-server', 'glibc'}
PY
ok "collect-sources: identical/patched/rebuilt/unused packages classified, unexplained runtime file reported"
rm "$r/lib/aarch64-linux-gnu/libmystery.so" "$t/rt.zip"; (cd "$r" && zip -qr "$t/rt.zip" .)
rm -rf "$t/src"
csrc --download-sources --upstream-base "http://127.0.0.1:$port/up" > "$t/c2.log" 2>&1 || { cat "$t/c2.log"; die "complete run"; }
[ -f "$t/src/debian/xorg-server_2%3a21.1-1/xorg-server_21.1-1.dsc" ] || { ls -R "$t/src"; die "debian source not downloaded"; }
[ -f "$t/src/upstream/glibc_2.41.orig.tar.xz" ] || die "upstream glibc not downloaded"
grep -q "Status: \*\*complete\*\*" "$t/src/SOURCES-MANIFEST.md" || die "manifest status"
ok "collect-sources: complete run downloads Debian and upstream sources, checks the glibc pin, writes the manifest"
# a changed source file must be refused
printf 'tampered\n' >> "$a/pool/main/foo_1.0-1.dsc"; rm -rf "$t/src"
if csrc --download-sources --upstream-base "http://127.0.0.1:$port/up" > "$t/c3.log" 2>&1; then die "tampered source accepted"; fi
grep -q "differs from the signed Sources index" "$t/c3.log" || { cat "$t/c3.log"; die "tamper message"; }
ok "collect-sources: a source file that differs from the index is refused"
# InRelease signature rule (like apt): one good signature by a known key is enough, unknown extra keys are ignored,
# a changed text or no known key is refused.
if command -v gpg > /dev/null; then
  export GNUPGHOME="$t/gnupg"; mkdir -m 700 "$GNUPGHOME"
  gpg -q --batch --passphrase '' --quick-gen-key "known <k@t>" ed25519 sign never 2> /dev/null
  gpg -q --batch --passphrase '' --quick-gen-key "other <o@t>" ed25519 sign never 2> /dev/null
  gpg -q --batch --export "known <k@t>" > "$t/known.gpg"; gpg -q --batch --export "other <o@t>" > "$t/other-only.gpg"
  printf 'Origin: Test\nDate: x\n- dash line\n' > "$t/Release"
  gpg -q --batch --clearsign -u "known <k@t>" -u "other <o@t>" -o "$t/InRelease" "$t/Release"
  sed 's/^Origin: Test$/Origin: Evil/' "$t/InRelease" > "$t/InRelease.bad"
  rm -rf "$GNUPGHOME"   # verification must use only the keyring files
  python3 -I - "$here/scripts/release" "$t" <<'PY' || die "InRelease signature rule"
import importlib.util, os, sys
spec = importlib.util.spec_from_file_location('c', os.path.join(sys.argv[1], 'collect-runtime-sources.py'))
c = importlib.util.module_from_spec(spec); spec.loader.exec_module(c)
t = sys.argv[2]
raw = open(t + '/InRelease', 'rb').read()
assert c.verify_inrelease(raw, t + '/known.gpg') == open(t + '/Release').read()
for bad, ring in ((open(t + '/InRelease.bad', 'rb').read(), t + '/known.gpg'), (raw, t + '/empty.gpg')):
    open(t + '/empty.gpg', 'wb').close()
    try:
        c.verify_inrelease(bad, ring)
    except IOError:
        continue
    raise SystemExit('accepted: ' + ring)
PY
  ok "collect-sources: InRelease accepted with one known good signature (other key unknown), refused if changed or no known key"
else
  echo "SKIP  InRelease signature test (gpg not installed)"
fi
echo "All $pass release-tool self-tests passed."
