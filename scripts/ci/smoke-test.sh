#!/usr/bin/env bash
# Emulator smoke test: install, launch, survive background/foreground, no fatal exceptions.
# With the owner's old 0.3.5-dev.1 APK: checks that the new APK cannot update it (different signing key, so the one-time
# uninstall on the phone is expected), then removes it ON THE EMULATOR ONLY. With an update APK (same package, version
# code + 1, built on another runner with the same SHC key): installs it over the new app and checks the app's data stays.
# Usage: smoke-test.sh <apk> <output-dir> [old-apk] [update-apk]
set -euo pipefail
APK="${1:?apk}"
OUT="${2:-smoke-test-output}"
OLD_APK="${3:-}"
UPDATE_APK="${4:-}"
PKG="io.github.saefalasalynbtel198.shcport"
ACT="io.github.saefalasalynbtel198.shcport.app.MainActivity"
mkdir -p "$OUT"

fail() {
  echo "::error::$*"
  adb logcat -d > "$OUT/logcat.txt" || true
  # Print the evidence into the job log as well (artifacts are not always reachable).
  echo "----- logcat: crashes, ActivityManager and app lines (last 120) -----"
  grep -E "AndroidRuntime|FATAL|ShcPort|shcport|ActivityManager|libc  *:|DEBUG  *:" "$OUT/logcat.txt" | tail -n 120 || true
  echo "----- process list -----"
  adb shell ps -A | grep -i shcport || echo "(no shcport process)"
  exit 1
}

# pidof can race with process start-up on slow emulators; poll for up to 10 s.
app_pid() {
  local i p
  for i in 1 2 3 4 5 6 7 8 9 10; do
    p=$(adb shell pidof "$PKG" | tr -d '\r' || true)
    [ -n "$p" ] && { echo "$p"; return 0; }
    sleep 1
  done
  return 1
}

adb wait-for-device
adb shell getprop ro.build.version.release > "$OUT/android-version.txt"
apksigner=$(ls -d "$ANDROID_HOME"/build-tools/*/apksigner 2> /dev/null | sort -V | tail -n1)
installed_cert() {
  adb pull "$(adb shell pm path "$PKG" | sed -n 's/^package://p' | tr -d '\r')" "$OUT/installed.apk" > /dev/null
  "$apksigner" verify --print-certs "$OUT/installed.apk" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'
}
pkg_field() { adb shell dumpsys package "$PKG" | grep -m1 "$1" | tr -d '\r' | sed 's/^ *//'; }
if [ -n "$OLD_APK" ]; then
  echo "== the 0.3.5-dev.1 APK cannot be updated by the new APK (expected: different signing key)"
  adb install "$OLD_APK" > /dev/null || fail "installing the 0.3.5 APK failed"
  echo "installed: $(pkg_field versionName), certificate $(installed_cert)"
  if adb install -r "$APK" > "$OUT/update-over-0.3.5.txt" 2>&1; then
    fail "the new APK installed over 0.3.5 although the keys differ (unexpected)"
  fi
  grep -o "INSTALL_FAILED_UPDATE_INCOMPATIBLE[^]]*" "$OUT/update-over-0.3.5.txt" | head -1 || cat "$OUT/update-over-0.3.5.txt"
  grep -q "INSTALL_FAILED_UPDATE_INCOMPATIBLE" "$OUT/update-over-0.3.5.txt" || fail "unexpected install error (see update-over-0.3.5.txt)"
  adb uninstall "$PKG" > /dev/null   # emulator only
fi
adb install "$APK" || fail "install failed"
echo "installed: $(pkg_field versionName), $(pkg_field versionCode | cut -d' ' -f1), certificate $(installed_cert)"
adb logcat -c

adb shell am start -W -n "$PKG/$ACT" | tee "$OUT/am-start.txt"
grep -q "Status: ok" "$OUT/am-start.txt" || fail "activity did not start"
sleep 6
pid=$(app_pid) || fail "app process is not running after launch"

# 0.8.0 built-in runtime on a fresh install: prepared automatically on first launch from the APK's own asset (no
# download, no import). x86_64 emulator: the arm64 runtime cannot run, so its checks are skipped and the state is
# UNCHECKED (on an arm64 phone they run); extraction, verification, activation, reuse and recovery are real.
rt_log() { adb logcat -d -s ShcPort:I | grep "runtime: " > "$OUT/runtime-$1.txt"; cat "$OUT/runtime-$1.txt"; }
wait_prepared() {   # $1 = label; waits for this start's preparation result
  for _ in $(seq 1 120); do
    adb logcat -d -s ShcPort:I | grep -qE "runtime: (prepared in|failed:)" && break
    sleep 3
  done
  rt_log "$1"
}
cold_start() { adb logcat -c; adb shell am force-stop "$PKG"; adb shell am start -W -n "$PKG/$ACT" > /dev/null; }
wait_prepared first-launch
rtv=$(sed -n 's/^version=//p' "$(dirname "$0")/../../app/embedded-runtime.properties")   # pinned runtime (r6, r7, …)
grep -q "runtime: preparing: runtime $rtv-" "$OUT/runtime-first-launch.txt" || fail "built-in runtime $rtv not prepared on first launch"
grep -q "runtime: prepared in .*runtime $rtv-.* (embedded).*checks skipped" "$OUT/runtime-first-launch.txt" || fail "built-in runtime preparation did not finish"
# adb shell joins its arguments into one remote command line: the script must be quoted for the remote shell
# (no single quotes inside), and -n keeps adb from waiting on this script's stdin
rtfiles() { timeout 120 adb shell -n "run-as $PKG sh -c '$1'" | tr -d '\r'; }
rtfiles 'cat files/runtime/.shc-runtime-ready' | tee "$OUT/runtime-marker.txt"
grep -q "^payload.$(sed -n 's/^sha256=//p' app/embedded-runtime.properties)" "$OUT/runtime-marker.txt" || fail "ready marker does not name the pinned runtime"
[ -z "$(rtfiles 'ls -d files/runtime.staging files/runtime.previous 2>/dev/null')" ] || fail "staging/previous left behind"
n=$(rtfiles 'find files/runtime -type f | wc -l'); l=$(rtfiles 'find files/runtime -type l | wc -l')
echo "runtime on the device: $n files, $l symlinks, $(rtfiles 'du -sk files/runtime' | cut -f1) KiB; $(rtfiles 'ls -l files/runtime/bin/box64')"
rtfiles 'test -x files/runtime/bin/box64 && test -x files/runtime/wine/bin/wine && echo executables-ok' | grep -q executables-ok || fail "executable bits missing"

# the user's data next to the runtime must never be touched by runtime preparation
rtfiles 'mkdir -p files/game files/prefix/wine/drive_c shared_prefs && echo game > files/game/user-file.txt && echo save > files/prefix/wine/drive_c/save.sav'
userdata() { rtfiles 'cat files/game/user-file.txt files/prefix/wine/drive_c/save.sav; ls shared_prefs' | sha256sum | cut -c1-16; }
ud_before=$(userdata)

# second launch: reused, nothing extracted again
cold_start; sleep 8; rt_log reuse
grep -q "runtime: status: UNCHECKED" "$OUT/runtime-reuse.txt" || fail "prepared runtime not recognised on the next launch"
! grep -q "runtime: preparing" "$OUT/runtime-reuse.txt" || fail "runtime extracted again on the second launch"

# interrupted activation (only runtime.previous left): restored, not extracted again
rtfiles 'mv files/runtime files/runtime.previous'
cold_start; sleep 8; rt_log recover-activation
grep -q "recovered: restored the previous runtime" "$OUT/runtime-recover-activation.txt" || fail "interrupted activation not recovered"
! grep -q "runtime: preparing" "$OUT/runtime-recover-activation.txt" || fail "extracted again instead of restoring"

# changed runtime file: detected at start and repaired by preparing again
rtfiles 'echo x >> files/runtime/x11/Xvfb'
cold_start; wait_prepared repair
grep -q "status: NEEDS_PREPARATION: changed size: x11/Xvfb" "$OUT/runtime-repair.txt" || fail "changed runtime file not detected"
grep -q "runtime: prepared in" "$OUT/runtime-repair.txt" || fail "damaged runtime not repaired"

# killed in the middle of extraction: the next start cleans up and prepares again
rtfiles 'rm files/runtime/.shc-runtime-ready'
cold_start
for _ in $(seq 1 60); do adb logcat -d -s ShcPort:I | grep -q "runtime: preparing" && break; sleep 1; done
sleep 4
adb shell am force-stop "$PKG"
echo "staging after the kill: $(rtfiles 'ls -d files/runtime.staging files/runtime.previous 2>/dev/null' | tr '\n' ' ')"
cold_start
for _ in $(seq 1 120); do
  adb logcat -d -s ShcPort:I | grep -qE "runtime: (prepared in|failed:|status: UNCHECKED)" && break
  sleep 3
done
rt_log after-kill
grep -qE "runtime: (prepared in|status: UNCHECKED)" "$OUT/runtime-after-kill.txt" || fail "no usable runtime after an interrupted preparation"
[ -z "$(rtfiles 'ls -d files/runtime.staging files/runtime.previous 2>/dev/null')" ] || fail "staging/previous left behind after recovery"
[ "$(userdata)" = "$ud_before" ] || fail "runtime preparation changed the user's game files, saves or settings"
echo "Built-in runtime: prepared on first launch, reused, recovered, repaired; the user's data unchanged."

# Lifecycle: background, then foreground again.
adb shell input keyevent KEYCODE_HOME
sleep 3
adb shell am start -W -n "$PKG/$ACT" > /dev/null
sleep 3
pid2=$(app_pid) || fail "app process died across background/foreground"

adb shell screencap -p /sdcard/smoke.png && adb pull /sdcard/smoke.png "$OUT/screenshot.png" > /dev/null || true

# Display test screen (BUILD 3 step 3.2): opens (debug-only extra), GL surface comes up, survives pause/resume
# (screen off/on keeps the same activity instance) without a runtime installed.
adb shell am start -S -W -n "$PKG/$ACT" --es shc.open display-test > "$OUT/am-start-display.txt"   # -S: cold start, so onCreate reads the extra
sleep 5
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity|ResumedActivity" | tee "$OUT/display-resumed-1.txt"
grep -q "DisplayTestActivity" "$OUT/display-resumed-1.txt" || fail "display test screen did not open"
adb shell input keyevent KEYCODE_SLEEP
sleep 3
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard || true
sleep 4
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity|ResumedActivity" | tee "$OUT/display-resumed-2.txt"
grep -q "DisplayTestActivity" "$OUT/display-resumed-2.txt" || fail "display test screen not resumed after screen off/on"
app_pid > /dev/null || fail "app process died on the display test screen"
adb shell screencap -p /sdcard/display.png && adb pull /sdcard/display.png "$OUT/display-screen.png" > /dev/null || true

# Game launch test screen (BUILD 3 step 3.3, same activity in game mode): opens; not started (no runtime, no game here)
adb shell am start -S -W -n "$PKG/$ACT" --es shc.open game-launch > "$OUT/am-start-game.txt"
sleep 5
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity|ResumedActivity" | tee "$OUT/game-resumed.txt"
grep -q "DisplayTestActivity" "$OUT/game-resumed.txt" || fail "game launch test screen did not open"
app_pid > /dev/null || fail "app process died on the game launch test screen"
adb shell uiautomator dump /sdcard/game-ui.xml > /dev/null 2>&1 && adb pull /sdcard/game-ui.xml "$OUT/game-ui.xml" > /dev/null 2>&1 || true
if [ -s "$OUT/game-ui.xml" ]; then
  grep -q "Game launch test" "$OUT/game-ui.xml" || fail "game launch test screen does not show its title"
fi
adb shell screencap -p /sdcard/game.png && adb pull /sdcard/game.png "$OUT/game-screen.png" > /dev/null || true

# Main screen: Start Game disabled with its reason (no runtime and no game in the emulator). The main screen logs its
# decision; the button itself is below the emulator's visible area, which uiautomator does not dump.
adb shell am start -S -W -n "$PKG/$ACT" > /dev/null
sleep 6
adb logcat -d -s ShcPort:I > "$OUT/main-start-game.txt"
grep "Start Game" "$OUT/main-start-game.txt" | tail -1
grep "Start Game" "$OUT/main-start-game.txt" | tail -1 | grep -q "Start Game disabled: Wait until the runtime is ready" \
  || fail "Start Game not disabled with the runtime reason (x86_64: the runtime is extracted but cannot run)"

# Game screen (Start Game): opens, does not start on a runtime that is not ready (x86_64) and says why; the app stays alive
adb shell am start -S -W -n "$PKG/$ACT" --es shc.open play > "$OUT/am-start-play.txt"
sleep 8
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity|ResumedActivity" | tee "$OUT/play-resumed.txt"
grep -q "GameActivity" "$OUT/play-resumed.txt" || fail "game screen did not open"
app_pid > /dev/null || fail "app process died on the game screen"
adb shell uiautomator dump /sdcard/play-ui.xml > /dev/null 2>&1 && adb pull /sdcard/play-ui.xml "$OUT/play-ui.xml" > /dev/null 2>&1 || true
if [ -s "$OUT/play-ui.xml" ]; then
  grep -q "Runtime not ready" "$OUT/play-ui.xml" || fail "game screen does not say the runtime is not ready"
fi
adb shell screencap -p /sdcard/play.png && adb pull /sdcard/play.png "$OUT/play-screen.png" > /dev/null || true

# 0.7.0 Performance overlay (debug test mode, no game): the panel is shown in the top-left corner of the game area;
# taps, a long press and a drag on top of it reach the game surface below (the overlay never takes touches)
adb logcat -c
adb shell am start -S -W -n "$PKG/$ACT" --es shc.open overlay-test > "$OUT/am-start-overlay.txt"
sleep 8
adb shell uiautomator dump /sdcard/overlay-ui.xml > /dev/null 2>&1 && adb pull /sdcard/overlay-ui.xml "$OUT/overlay-ui.xml" > /dev/null 2>&1 || true
adb shell screencap -p /sdcard/overlay.png && adb pull /sdcard/overlay.png "$OUT/overlay-screen.png" > /dev/null || true
panel=$(adb logcat -d -s ShcPort:I | grep -o "overlay-test: panel on screen [0-9]*,[0-9]*-[0-9]*,[0-9]*" | tail -1)
echo "$panel"
[ -n "$panel" ] || fail "performance overlay not shown"
if [ -s "$OUT/overlay-ui.xml" ]; then
  grep -q "Game FPS" "$OUT/overlay-ui.xml" && echo "overlay text in the UI dump: $(grep -o 'text="Game FPS[^&"]*' "$OUT/overlay-ui.xml" | head -1)"
fi
read -r x1 y1 x2 y2 < <(echo "${panel##* }" | tr ',-' '  ')
cx=$(( (x1 + x2) / 2 )); cy=$(( (y1 + y2) / 2 ))
adb shell input tap $cx $cy
sleep 1
adb shell input swipe $cx $cy $cx $cy 800          # long press
sleep 1
adb shell input swipe $((x1 + 5)) $((y1 + 5)) $((x2 - 5)) $((y2 - 5)) 400   # drag across the panel
sleep 2
adb logcat -d -s ShcPort:I > "$OUT/overlay-touch.txt"
grep "overlay-test" "$OUT/overlay-touch.txt" | head -8
n_down=$(grep -c "overlay-test: game surface got DOWN" "$OUT/overlay-touch.txt" || true)
n_up=$(grep -c "overlay-test: game surface got UP" "$OUT/overlay-touch.txt" || true)
[ "$n_down" -ge 3 ] && [ "$n_up" -ge 3 ] || fail "touches on the overlay did not reach the game surface (DOWN $n_down, UP $n_up)"
grep -q "overlay-test: game surface got DOWN at $cx,$cy" "$OUT/overlay-touch.txt" || echo "note: DOWN position differs from $cx,$cy (status bar offset)"
echo "Overlay pass-through: $n_down touches started on the overlay reached the game surface."
adb shell input keyevent KEYCODE_HOME
sleep 3
app_pid > /dev/null || fail "app process died after leaving the game screen"
adb logcat -d > "$OUT/logcat.txt"
if grep -E "FATAL EXCEPTION|ANR in $PKG" "$OUT/logcat.txt"; then
  fail "crash or ANR detected"
fi
grep -q "ShcPort.*Started" "$OUT/logcat.txt" || fail "application start log line not found"
if [ -n "$UPDATE_APK" ]; then
  echo "== update test: install the second, independently built APK over this one; the app's data must stay"
  adb shell am force-stop "$PKG"
  adb shell run-as "$PKG" sh -c 'mkdir -p files/update-test && echo "written before the update" > files/update-test/marker.txt' \
    || fail "cannot write test data into the app"
  before_files=$(adb shell run-as "$PKG" ls -R files | tr -d '\r' | sort | sha256sum | cut -c1-16)
  first_before=$(pkg_field firstInstallTime); cert_before=$(installed_cert); code_before=$(pkg_field versionCode | cut -d' ' -f1)
  adb install -r "$UPDATE_APK" > "$OUT/update.txt" 2>&1 || { cat "$OUT/update.txt"; fail "the update APK did not install over the app"; }
  first_after=$(pkg_field firstInstallTime); cert_after=$(installed_cert); code_after=$(pkg_field versionCode | cut -d' ' -f1)
  after_files=$(adb shell run-as "$PKG" ls -R files | tr -d '\r' | sort | sha256sum | cut -c1-16)
  marker=$(adb shell run-as "$PKG" cat files/update-test/marker.txt | tr -d '\r')
  echo "before: $code_before, $first_before, certificate $cert_before"
  echo "after:  $code_after, $first_after, certificate $cert_after"
  [ "$code_before" != "$code_after" ] || fail "version code did not change (not an update)"
  [ "$first_before" = "$first_after" ] || fail "firstInstallTime changed: the app was reinstalled, not updated"
  [ "$cert_before" = "$cert_after" ] || fail "certificate changed across the update"
  [ "$marker" = "written before the update" ] || fail "app data lost in the update"
  [ "$before_files" = "$after_files" ] || fail "app files differ after the update"
  adb shell am start -W -n "$PKG/$ACT" | grep -q "Status: ok" || fail "the updated app does not start"
  echo "Update test passed: $code_before -> $code_after, same certificate, same first install time, app data kept, app starts."
fi
echo "Smoke test passed (pid $pid → $pid2)."
