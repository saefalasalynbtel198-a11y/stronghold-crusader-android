#!/usr/bin/env bash
# Runs the same Wine sequence with one runtime package under qemu-aarch64, with the host's x86-64 libraries hidden
# (runtime/scripts/hermetic-run.sh), and records what Box64 loads. Run once for r6 and once for r7, then compare.
#   compare-wine-qemu.sh <shc-runtime-*.zip> <work-dir>
# Sequence (app environment, BOX64_LOG=1): wineboot --init (wineserver auto-started), wineserver -w,
# 32-bit and 64-bit PE smoke programs (exit 42 + "pe-smoke ok", as the app's Wine tests), wineserver -k.
# Writes <work>/results.txt (step, exit code, smoke output found) and <work>/libraries.txt (every library Box64
# reported using, runtime path shown as RT/). Linux under qemu, not Android.
set -uo pipefail
ZIP="$(realpath "${1:?runtime zip}")"
WORK="$(mkdir -p "${2:?work dir}" && realpath "$2")"
repo="$(cd "$(dirname "$0")/../.." && pwd)"
core="$repo/app/src/main/java/io/github/saefalasalynbtel198/shcport/core"
rt="$WORK/runtime"
mkdir -p "$WORK/classes" "$WORK/home" "$WORK/tmp"
javac -d "$WORK/classes" -sourcepath "$repo/app/src/main/java" "$core/RuntimeArchive.java" "$core/ElfInterp.java" "$core/RuntimeLayout.java" \
  "$repo/scripts/ci/ExtractRuntime.java" || exit 1
java -cp "$WORK/classes" ExtractRuntime "$ZIP" "$rt" patch-interp > "$WORK/extract.log" 2>&1 || { cat "$WORK/extract.log"; exit 1; }
[ -e /proc/sys/fs/binfmt_misc/qemu-aarch64 ] || sudo update-binfmts --enable qemu-aarch64 || true

export GLIBC_TUNABLES=glibc.pthread.rseq=0 LD_LIBRARY_PATH="$rt/lib/aarch64-linux-gnu" BOX64_LD_LIBRARY_PATH="$rt/lib/x86_64-linux-gnu" \
       BOX64_PATH="$rt/wine/bin" BOX64_LOG=1 BOX64_NOBANNER=1 BOX64_CPUNAME="qemu aarch64" \
       HOME="$WORK/home" TMPDIR="$WORK/tmp" LC_ALL=C DISPLAY="" WINEPREFIX="$WORK/home/wine" \
       WINEDLLOVERRIDES="mscoree,mshtml=d;winemenubuilder.exe=d" WINEDEBUG=err+all,fixme-all
# Like runtime/scripts/hermetic-run.sh, but the environment is passed explicitly after sudo (sudo drops LD_* and
# similar variables), because Box64 is started directly here (its ELF interpreter is the runtime's loader).
vars=()
for v in GLIBC_TUNABLES LD_LIBRARY_PATH BOX64_LD_LIBRARY_PATH BOX64_PATH BOX64_LOG BOX64_NOBANNER BOX64_CPUNAME HOME TMPDIR \
         LC_ALL DISPLAY WINEPREFIX WINEDLLOVERRIDES WINEDEBUG PATH; do vars+=("$v=${!v}"); done
hermetic=(sudo unshare --mount -- env -i "${vars[@]}" bash -c
          'mount -t tmpfs -o size=1m tmpfs /usr/lib/x86_64-linux-gnu && exec "$@"' hermetic)
# The commands run as root (sudo, for the private mount namespace); Wine refuses a home it does not own.
sudo chown -R 0:0 "$WORK/home" "$WORK/tmp"
: > "$WORK/results.txt"
run() { # name timeout cmd...
  local name=$1 to=$2; shift 2
  local t0; t0=$(date +%s)
  (cd "$WORK/home" && timeout "$to" "${hermetic[@]}" "$@") > "$WORK/$name.log" 2>&1
  local code=$?
  local smoke=""; grep -q "pe-smoke ok" "$WORK/$name.log" && smoke=" pe-smoke-ok"
  echo "$name exit $code$smoke" | tee -a "$WORK/results.txt"
  echo "  ($(( $(date +%s) - t0 )) s)"
}
run wineboot 3000 "$rt/bin/box64" "$rt/wine/bin/wine" wineboot --init
run wineserver-wait 600 "$rt/bin/box64" "$rt/wine/bin/wineserver" -w
run pe-smoke-i686 1200 "$rt/bin/box64" "$rt/wine/bin/wine" "$rt/win/shc-pe-smoke-i686.exe" 'C:\'
run pe-smoke-x86_64 1200 "$rt/bin/box64" "$rt/wine/bin/wine" "$rt/win/shc-pe-smoke-x86_64.exe" 'C:\'
run wineserver-kill 300 "$rt/bin/box64" "$rt/wine/bin/wineserver" -k

cat "$WORK"/*.log | grep -oE 'Using (emulated|native\(wrapped\)) [^ ]+' | sed "s#$rt/#RT/#g" | sort | uniq -c \
  | awk '{c=$1; $1=""; sub(/^ /,""); print $0 "\t" c}' > "$WORK/libraries.txt"
echo "== libraries Box64 used (name, times reported) =="; cat "$WORK/libraries.txt"
if grep -E 'Using emulated (/usr/lib|/lib|/lib64)' "$WORK/libraries.txt"; then
  echo "::error::a host x86-64 library was used: the run is not hermetic"; exit 1
fi
x64=$(grep -c '^Using emulated RT/lib/x86_64-linux-gnu/' "$WORK/libraries.txt" || true)
echo "x86-64 libraries from the runtime used: $x64"
grep '^Using emulated RT/lib/x86_64-linux-gnu/' "$WORK/libraries.txt" || true
for f in "$WORK"/pe-smoke-*.log; do echo "---- $(basename "$f") (last 15 lines)"; tail -n 15 "$f"; done
exit 0
