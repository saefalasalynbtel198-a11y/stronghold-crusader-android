# Execution tracker

Last updated: 2026-11-20 (BUILD 2 device report 2: glibc patched for Android seccomp) · Repository: saefalasalynbtel198-a11y/stronghold-crusader-android (private, default branch `main`)

## Milestones

| # | Milestone | Status | Evidence / blocker |
|---|---|---|---|
| 1 | Repository and previous BUILD audit | COMPLETED | `main` held only the initial commit (README, .gitignore); BUILD 1/2 had never been pushed; no PRs, runs or releases. Branch `claude/access-check` (1 temporary file) left untouched. |
| 2 | BUILD 1 — launcher, core, CI | COMPLETED (merge pending) | PR #1; run [44613894366](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/44613894366) green: 33 unit tests, lint, APK verified, emulator smoke test passed. Merge into `main` needs the owner (agent merge was refused by its permission policy). |
| 3 | BUILD 2 — runtime package, installer, on-device self-test | FAILED on device twice → fix IN PROGRESS | Report 1: Box64 SIGSYS. Report 2 (0.2.1): rseq tunable insufficient; probe shows set_robust_list, faccessat2 and others blocked. Fix: Android-patched glibc (0.2.2-dev.1 / runtime r3), awaiting CI and device re-test. |
| 3d | BUILD 2 device acceptance | COMPLETED (owner-reported) | Owner, 2026-11-20, Xiaomi 25053PC47G Android 16: patched glibc, threads/robust mutex/fork, Box64 v0.3.8, `wine --version` PASS with runtime r3 / app 0.2.2-dev.1. |
| 5a | BUILD 3 phase 1–2: Wine prefix + Windows PE smoke test | COMPLETED | Owner's device report 2026-11-21 (Xiaomi 25053PC47G, Android 16, app 0.3.1-dev.1, runtime r5): runtime self-test 4/4 required steps PASS, Wine tests 6/6 required steps PASS (prefix init, wineserver -w, wineserver dir, PE smoke 64-bit and 32-bit). Fix: glibc `accept` → `accept4` (milestone 5b section). |
| 5b | CI for the fix (APK 0.3.1-dev.1, runtime r5) | COMPLETED | Repository made public, Actions unblocked. [Android build 44823423581](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/44823423581) (APK SHA-256 `be714a5d…daf19`), [Runtime components 44823423675](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/44823423675) 7/7 jobs (qemu Box64+Wine: no syscall outside Android's allowlist). |
| 5c | BUILD 3 phase 3: display, game window, touch input | IN PROGRESS | 3.0 feasibility PASS (CI). 3.1 runtime r6: device self-test PASS, Wine tests 6/6 PASS (owner, 2026-11-21). **3.2 in-app display: PASSED on the owner's phone** (app 0.3.5-dev.1, runtime r6, Xiaomi 25053PC47G Android 16, 2026-11-21: Wine prefix ready/kept, Xvfb :37, Wine window drawn, pixel check PASS, Wine content ~27 fps, pause/resume OK; Wine tests 6/6, self-test 4/4); CI evidence docs/evidence/step3.2-*.md. 3.3 game launch test: implemented, CI-tested with a stand-in game (docs/evidence/step3.3-game-launch.md) — **device test with the real game pending**. 3.4 (touch input) not started. Start Game disabled. |
| 4 | Complete Android application (AR/EN, themes, game launch screen) | NOT STARTED | |
| 5 | Runtime integration: display server, Wine prefix, cnc-ddraw, audio | IN PROGRESS | Wine prefix: COMPLETED (5a). Display + cnc-ddraw: 5c. Audio: phase 4. |
| 6 | Touch controls injected into the game | IMPLEMENTED (0.4.0, CI-verified; device test pending) | X11Input (XTEST) + TouchMouseMapper; CI: clicks/drag/wheel/keys arrive as Windows messages under Wine |
| 7–9 | APK build / automated tests / emulator tests | COMPLETED for BUILD 1 | see milestone 2 |
| 10 | Actual game execution | BLOCKED | No legal HD 1.41 copy available; runtime display path not built |
| 11–13 | Fixes, release, delivery | IN PROGRESS (1.0.0 preparation) | 0.9.3 phone-tested by the owner (2026-12). Branch `release/1.0.0-prep` (2026-12-07): release workflow publishes the tested artifact only, runtime r6 archive + third-party sources, public README/notes/notices. No APK built for release, nothing published; procedure: docs/RELEASE_PROCEDURE.md |

## Milestone 2 — BUILD 1 details

* Branch `feature/build1-launcher`, head `5735e89`. Commits rebased onto `main` (`81d0130`): `a6cc74b` … `eef8db0`, fix `5735e89`.
* Files: 59 project files; `.gitignore` merged with the repository's original (Android Studio entries kept); `README.md` replaced.
* CI failure → fix: first run [44613462106](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/44613462106) failed in
  `android-actions/setup-android@v3` (its licence step left 7 of 8 SDK licences unaccepted). Fixed by using the runner's
  preinstalled SDK (`5735e89`); setup-java moved to v5.
* Tests in the green run: 33/33 unit tests passed; `lintDebug` passed; `assembleDebug` passed; APK verification passed;
  emulator (x86_64, API 30, Google default image): install `Success`, `am start` `Status: ok`, cold start 1649 ms,
  survives background/foreground, no FATAL EXCEPTION.
* APK (artifact `Stronghold-Crusader-Android-APK`): `app-debug.apk`, 58,888 bytes, version 0.1.0-dev.1-debug (1),
  minSdk 26 / targetSdk 35, no native code, debug-signed,
  SHA-256 `a298406270c46961cc511c9ea63057418bba5e4c667777f34583e7cb5ecc7a1b`.
* Not verified: real-device install; SAF import with real files; game start (not possible in BUILD 1).

## Milestone 3 — BUILD 2 details

* Branch `feature/build2-runtime` (PR #2, base `feature/build1-launcher`), verified head `8db30a9`.
* Failures found and fixed in CI, in order:
  1. Wine fetch reported failure although the SHA-256 matched: `tar | grep -m1` + pipefail → list to file first (`bcdbe85`); same latent pattern removed from `verify-apk.sh`, `assemble-runtime.sh`.
  2. Box64 cross-link: `cannot find Scrt1.o / crti.o` → add `libc6-dev-arm64-cross` (`bcdbe85`).
  3. Debian userland: `NO_PUBKEY` → verify with `debian-archive-keyring` (`70cffb4`).
  4. Loader not found: extract variant has no merged /usr → merge lib/ + usr/lib/, relativise symlinks (`8836679`).
  5. qemu: Box64 `GLIBC_2.38/2.39 not found` against bookworm glibc 2.36 → Debian trixie, glibc 2.41 (`6e169d0`).
  6. Box64 used the runner's x86-64 `libgcc_s.so.1` (not present on Android) → ship Box64 `x64lib`, hermetic test hiding host x86-64 libraries (`8db30a9`).
  7. One emulator smoke-test run (44619862549) lost the app process after a successful cold start; not reproduced in 3 later runs. Smoke test now prints logcat on failure and polls `pidof` (`94e269e`). Cause unconfirmed.
* APK (artifact `Stronghold-Crusader-Android-APK`, run 44626864244): `app-debug.apk`, 71,904 bytes, 0.2.0-dev.1-debug (2), minSdk 26 / targetSdk 28, no native code, debug-signed, SHA-256 `9aec50c1aca6e0df2447fc1a10f8b0fe1789becd6d6e561dec09d24ef6289d96`. Emulator: install Success, cold start 1880 ms, background/foreground OK.
* Runtime package (artifact `shc-runtime-package`, run 44626864246): `shc-runtime-r1-box64-v0.3.8-wine-11.0-cncddraw-v7.0.0.0-trixie.zip`, 180,293,457 bytes, 4,338 files / 45 symlinks / 52 executables. Inputs: Box64 v0.3.8 (built in CI), Wine 11.0 WoW64 (SHA-256 pinned), cnc-ddraw v7.0.0.0 (SHA-256 pinned), Debian trixie arm64 libraries (apt signature-verified).
* qemu-aarch64 self-test (Linux ARM64 emulation, host x86-64 libraries hidden; **not Android**): glibc 2.41 loader PASS; `Box64 arm64 v0.3.8 with Dynarec` PASS; Box64 → Wine `wine-11.0` PASS, all x86-64 libraries from the package.
* Not verified: anything on Android ARM64 (seccomp, SELinux exec rules at targetSdk 28, page size), runtime install via the app UI with the real 180 MB package, game start.

## Milestone 3b — Android device failure and fix (0.2.1-dev.1, runtime r2)

* Device report (owner, 2026-11-20): glibc loader `--version` PASS (103 ms); `box64 --version` FAIL, exit 159, 101 ms.
* Analysis: 159 = 128 + 31 → killed by SIGSYS. `ld.so --version` returns before glibc's thread start-up; Box64 is the
  first program to run it. glibc ≥ 2.35 registers `rseq` there; `rseq` is not in Android's app seccomp allowlist
  (bionic SECCOMP_ALLOWLIST_COMMON lists clone3, openat2, faccessat2, … but not rseq), so the filter traps it.
* Reproduced on Linux (not Android) with a filter that traps rseq: glibc programs die with exit 159;
  with `GLIBC_TUNABLES=glibc.pthread.rseq=0` they run, threads included (`runtime/scripts/test-sysprobe.sh`, in CI).
* Changes: rseq tunable in every runtime command (`RuntimeProbe.baseEnv`, `WineLaunchPlan`); new freestanding
  static probe `bin/shc-sysprobe` that maps blocked syscalls on the device itself; self-test now runs
  loader → probe [diag] → Box64 defaults [diag] → Box64 (rseq off) → Wine and decodes signal exits.
* CI (commit `c6c90f2`): APK run [44728590081](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/44728590081)
  green — `app-debug.apk` 72,924 bytes, 0.2.1-dev.1-debug (3), SHA-256 `0ce27ddabf99db21800a9d2bac48eef7668b071862caa75f5e2c61f38a8d87a9`,
  emulator smoke test passed. Runtime run [44728590041](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/44728590041)
  green — seccomp diagnosis test (exit 159 reproduced, tunable fix confirmed), package
  `shc-runtime-r2-box64-v0.3.8-wine-11.0-cncddraw-v7.0.0.0-trixie.zip` (180,296,526 bytes), hermetic qemu self-test
  (loader, probe, Box64, `wine-11.0`) passed.
* Not verified until the owner re-runs the self-test on the device: that Box64 now starts on Android, and whether
  other syscalls are blocked too (the probe step will list them).

## Milestone 3c — device report 2 and the patched glibc (0.2.2-dev.1, runtime r3)

* Device report 2 (owner): loader PASS; probe PASS; Box64 default FAIL 159; Box64 with rseq tunable FAIL 159.
  Probe BLOCKED list: rseq, set_robust_list, get_robust_list, faccessat2, openat2, futex_waitv, io_uring_setup,
  set_mempolicy_home_node, setuid, mount.
* Root cause: glibc 2.41 calls `set_robust_list` in `__tls_init_tp` (every process) and in `_Fork`; the rseq tunable
  cannot prevent that. Unmodified glibc cannot run inside an Android 16 app process on this device.
* Reproduced on Linux with a filter trapping exactly the device's blocked set: unpatched glibc + tunable → 159.
* Fix: rebuild glibc 2.41 from source (pinned SHA-256) with `runtime/glibc-android/android-seccomp.patch`
  (8 changes, existing glibc fallback paths: no robust-list syscall, rseq default off, no faccessat2/fchmodat2,
  no clone3 in threads and posix_spawn). Local test: patched glibc runs start-up, threads, robust mutex, fork,
  posix_spawn, faccessat, fchmodat under the device's blocked set (`test-glibc-android.sh`), also in CI.
* The package replaces Debian's glibc with the patched build; new required self-test step `shc-glibctest`.
* CI (commit `3c95ee9`): runtime run [44741982979](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/44741982979) green —
  glibc aarch64 + x86_64 built from pinned source; x86_64 patched glibc passed under the device's blocked set
  (glibctest, threads, subprocess; control child on unpatched glibc killed by SIGSYS); unpatched glibc + tunable
  reproduced exit 159; package `shc-runtime-r3-box64-v0.3.8-wine-11.0-cncddraw-v7.0.0.0-trixie-glibc2.41android.zip`
  (180,782,868 bytes, 31 patched glibc objects); qemu: loader, probe, glibctest, Box64, `wine-11.0` PASS.
  APK run [44741983009](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/44741983009) green — 75,376 bytes,
  0.2.2-dev.1-debug (4), SHA-256 `381249ba77e1868352968ffd899f43a6d1c0930f8fd986b7a6537621ca694e9b`, emulator smoke test passed.
* Local check: remaining `set_robust_list` instructions in the aarch64 libc are only in `start_thread` and `_Fork`,
  both behind the never-true availability flag.
* NOT verified: anything on the Android device. Acceptance = device self-test steps 3, 5 and 6 PASS.
* Requirement found for BUILD 3: every glibc child process must be started via the packaged loader.
* Also (task 3): build fingerprint (text version strings, PE date, sections, hashes) + *Copy build fingerprint*;
  unverified DRM-free builds are labelled as such and not auto-accepted. GOG executable hashes still needed.

## Milestone 5a — BUILD 3 phase 1–2 (0.3.0-dev.1, runtime r4)

* Found by reading upstream Wine 11.0 source: wineserver (`server/request.c:647`) and ntdll
  (`dlls/ntdll/unix/server.c:1311`) hard-code `/tmp/.wine-%u`; only `__ANDROID__` builds use `<prefix>/.wineserver`.
  Android apps have no `/tmp`. Both sites run with the prefix as current directory, so the package replaces the
  13-byte pattern with the same-length `.wineserver%u` (`patch-wine-tmpdir.py`, exactly 2 files, 1 hit each).
* Box64 must re-execute itself for x86-64 children (wineserver). It is now linked with a placeholder PT_INTERP that
  the app replaces at install time with the packaged loader path (`ElfInterp`), so every child runs on patched glibc.
* New: Windows PE smoke programs (mingw, 32-bit and 64-bit): file I/O, %TEMP%, CreateProcess + exit code, exit 42.
* App: *Run Wine tests*: Box64 direct exec → `wineboot --init` → wineserver dir in prefix → PE smoke 64-bit →
  PE smoke 32-bit (WoW64) → game executable launch attempt [diagnostic, no display] → `wineserver -k`.
* CI evidence (native x86-64 Linux, not Android; run 44755631555, job "Wine smoke test"): patched Wine 11.0
  `wineboot --init` exit 0; after `wineserver -w` the prefix holds system.reg (3.2 MB), user.reg, userdef.reg and
  drive_c; the wineserver directory is `<prefix>/.wineserver1001/server-801-…` and `/tmp/.wine-1001` was not used;
  PE smoke 64-bit and 32-bit (WoW64) both exit 42: file write/read, %TEMP% file, CreateProcess child exit 7,
  ddraw.dll loads. Expected display errors only (`nodrv_CreateWindow`: no display driver yet).
* Bug found by that test and fixed: `wineboot` returns while wineserver still runs, and the registry is only written
  when the server exits. The app plan now runs `wineserver -w` after `wineboot --init` and checks the prefix there.
* GOG executables (owner fingerprints): no public hash record; build date 2012-10-02 and version strings 1,1,0,1
  match GOG's 2012 HD release, not 1.41(a) (GOGDB). Labelled "reported by owner, not independently verified", UNKNOWN.

## Milestone 5b — device report 3: wineserver connection reset (0.3.1-dev.1, runtime r5)

* Device report (Xiaomi 25053PC47G, Android 16, app 0.3.0-dev.1, r4): self-test 4/4 PASS. Wine tests:
  `wineboot --init` exit 1 after 306 ms, only output `wine client error:0: recvmsg: Connection reset by peer`;
  `wineserver -k` then exit 1 (no server holding the lock).
* Reading Wine 11.0 source: the server forks into a daemon, creates and listens on its socket and signals the
  client, then enters its loop. A reset (not EOF) on the client's first `recvmsg` means the server's listening
  socket closed with the client's connection still pending, i.e. wineserver ended before its first `accept()`
  returned. No `wineserver:` message was printed, so it did not exit through `fatal_error`.
* Reproduction of the exact device path on emulated ARM64 Linux (qemu-aarch64; Box64 v0.3.8 built from the same
  recipe; patched glibc r4; patched Wine 11.0; Box64 executed directly with the PT_INTERP set by the app's
  `ElfInterp`): `wine wineboot --init` with the auto-started wineserver **works** (prefix created in 87 s). So
  the failure is Android-specific.
* Android's app seccomp allowlist for arm64 computed from AOSP bionic (`runtime/android/gen-allowlist.py`,
  bionic commit 731631f): it agrees with all 30 syscalls the device probe reported (10 blocked, 20 allowed).
* Every syscall of all 21 processes of the device path recorded with qemu strace and checked against it
  (`runtime/android/check-strace.py`): exactly one is outside — `accept` (aarch64 202) in the forked wineserver
  daemon, at the first client connection. bionic implements `accept()` with `accept4`, so the filter has only
  `accept4`; glibc 2.41 calls `accept` directly. Static scan of the patched libc: `accept` is the only blocked
  syscall on ordinary file/socket/process paths (the rest are mount/setuid/SysV-IPC/mq functions Android forbids
  by design).
* Fix: glibc `accept()` → `accept4(fd, addr, len, 0)` (one hunk in `android-seccomp.patch`; glibc already has
  this path for architectures without `accept`). Box64 unchanged.
* Verified in emulation after the fix: same 21-process run uses `accept4`, **no syscall outside Android's
  allowlist**, prefix created; PE smoke 64-bit and 32-bit (WoW64) exit 42 with "pe-smoke ok", 17 processes, no
  syscall outside the allowlist. Linux emulation only — not a device result.
* Added for the device test: process watcher `bin/shc-ptrace-watch` (reports SIGSYS with syscall number, fatal
  signals, signal senders), seccomp probe lines for `accept`/`accept4`, environment and wineserver-directory
  state in the report, app-started foreground wineserver as a second attempt, logcat excerpt.
* CI: the Box64+Wine qemu job now fails on any syscall outside Android's allowlist; glibc test covers `accept`.
* Blocked: no APK/runtime could be built (GitHub Actions billing, milestone 5b row).

## Remaining blockers (owner action)

1. Merge PR #1 (then PR #2 retargets to `main` automatically when its base branch is merged and deleted, or retarget it manually).
2. Legal game copy: Stronghold Crusader HD 1.41 (GOG/Steam). The supplied archive is a modified SecuROM repack and is not used.
3. An ARM64 Android device to run the BUILD 2 self-test and paste the report.
4. For a production-signed release: repository secrets `SHC_KEYSTORE_BASE64`, `SHC_KEYSTORE_PASSWORD`, `SHC_KEY_ALIAS`, `SHC_KEY_PASSWORD` (see BUILD_INSTRUCTIONS.md). Without them releases are debug-signed pre-releases.

## Technical decisions

| Decision | Reason |
|---|---|
| WoW64 Wine on Box64 (not Box86) | No 32-bit ARM dependency; supported by Box64 docs |
| targetSdk 28 from BUILD 2 | Android blocks exec and dlopen from app storage for targetSdk ≥ 29; sideload only |
| Runtime as separate zip package | Size, independent updates, licence separation |
| Start everything via the packaged glibc loader | Android has no glibc loader at /lib |
| Debian trixie userland first; Termux-patched glibc as fallback | Unpatched glibc may trip Android seccomp; device self-test step 1 decides |
| Runner's preinstalled Android SDK | setup-android@v3 licence handling broke the build |

## Next action

0. 0.3.2-dev.1 on the device: Xvfb exited with `Linking lock file (./.X37-lock) in place failed: Permission denied`
   (Android forbids hard links to apps). Fix in 0.3.3-dev.1: `-displayfd`, no lock file.
   0.3.3-dev.1 on the device: hard link DENIED as expected, then `Cannot write display number to fd 3` (Android's
   mksh closes descriptors above 2 opened by `exec`). Fix in 0.3.4-dev.1: `-displayfd 1`, no shell (CI-tested only).
   0.3.4-dev.1 on the device: `wine: chdir to .../files/prefix/wine : No such file or directory` before Xvfb (the
   display test never created `files/prefix`). Fix in 0.3.5-dev.1 (CI-tested only).
   0.3.5-dev.1 on the device: **PASSED** (owner, 2026-11-21).
   Step 3.3: app 0.3.6-dev.1, Runtime → Game launch test (diagnostic; Start Game disabled).
   0.3.6: the app (same ID), standard debug signing (owner's decision); replaces 0.3.5-dev.1 after an uninstall.
   0.3.6 on the device: pre-check PASS, real game exit 0 after ~2 s, `noexec filesystem?` for the game's EXE/DLLs.
   0.3.7: private SHA-256-verified game copy in internal storage, exit diagnostics (relay/seh); CI-tested only.
   0.3.7 on the device (GOG 2012 and DRM-free 2018): pre-check FAILED, exit 42, pixels OK, no native load line found
   (the 0.3.7 relay trace pushed it out of the 2 MB that was read). 0.3.8: pre-check back on the 0.3.6 setting, whole
   log read, program's own DirectDraw report required; CI-tested only.
   0.3.8 on the device: pre-check PASS; the real game (DRM-free 2018) reached its "Enter Your Title" menu.
   0.4.0: Start Game + game screen (same launch path, no traces), XTEST input, session lifecycle; CI-tested only.
   0.4.0 on the device: Start Game, intro and menu OK; cursor and keys OK; taps did not click.
   0.4.1: clicks held 120 ms (game polls the button state), Right toggle for right click/hold; CI-tested only.
   0.4.1 on the device (owner, 2026-11-24): **playable** — menus, start a game, select units (tap, drag), move
   orders, building tools, placement and construction. Baseline recorded: docs/BASELINE_0.4.1.md (commit 890ef28).
   Next: experienced-player control evaluation (owner's friend); audio/resolution investigated
   (docs/AUDIO_AND_RESOLUTION_INVESTIGATION.md); owner chose: sound now, resolution later.
   0.5.0: game sound (ALSA plugin + AudioTrack bridge, Settings → Sound); controls unchanged; CI-tested only.
   0.5.0 on the device: music and effects work, no lag, controls unchanged; very slight stutter (0 Android underruns).
   0.5.1: plugin keeps the last period "in the device" so Wine inserts no silent lead-ins.
   0.5.1 on the device (owner, 2026-11-24): music and sound effects work very well, no noticeable delay; possibly a
   very minor brief stutter about every 10-20 s (barely noticeable, gameplay unaffected); touch controls fully
   functional and unaffected. **0.5.1 is the current known-good version** (docs/BASELINE_0.5.1.md, commit 6e1ef56).
   Owner's instruction: no further audio changes for now; keep runtime r6, display, launch path and touch controls;
   wait for the owner's next instructions (pending: experienced-player control evaluation; display resolution).
   0.6.0: Settings → Display Resolution (X screen size, injected DirectDraw mode, aspect-kept picture, touch mapping
   per size, bar touches ignored, fallback to 1024×768); default byte-identical to 0.5.1; CI-tested only
   (docs/DISPLAY_RESOLUTION.md has the device checklist). 0.5.1 (commit 6e1ef56) stays the recovery point.
   0.6.0 CI: run 45625395365 green (150 unit tests, lint, APK verify, emulator smoke, qemu incl. step 4d at
   1280x960 / 1600x720 / 640x480: all PASS). APK SHA-256 39eb048c…a287 (Android Debug signer); ALSA plugin unchanged
   (83f46e1f…dd47). Awaiting the owner's device test.
   0.6.0 device result (owner): resolution options work incl. Device; picture still 4:3 with black side bars.
   Cause: the game's own 4:3 picture letterboxed (cnc-ddraw maintas inside the X screen / app Preserve renderer).
   0.6.1: Display Scaling Mode (Stretch default, Preserve, Fill, Auto), game area beside the buttons, Device+Stretch
   sets maintas=false; CI-tested only. Recovery points: 0.6.0 = 82b0adf, 0.5.1 = 6e1ef56.
   0.6.1 CI: run 45655812835 green (157 unit tests; qemu step 4d incl. Stretch on 1024x768 and on 1600x720 with
   cnc-ddraw stretching: taps at the tapped game pixel). APK SHA-256 810e5992…9dfc; ALSA plugin unchanged.
   0.7.0: Game Performance Overlay (off by default). Game FPS from X DAMAGE (frames delivered to the display);
   CI: 519 vs 519 counted/numbered frames, 18.1 vs 18.0 fps via cnc-ddraw; emulator: touches pass through the panel.
   CI-tested only (docs/PERFORMANCE_OVERLAY.md has the device checklist).
   0.7.0 CI: run 46759405932 green after re-running the qemu job (first attempt: pre-check at 1600x720 saw no picture
   in 10 s under qemu, a pre-existing timing check; FPS checks passed both times). 183 unit tests. APK SHA-256
   c46b722a…2b99; ALSA plugin unchanged (83f46e1f…dd47).
   0.8.0 (branch feature/embedded-runtime-r6): runtime r6 built into the APK (pinned SHA-256 da15d44c…, stored),
   prepared automatically on first launch with per-file verification, staged activation, checks, recovery.
   CI: qemu suite on the built-in path (all 4774 files match), emulator first-launch lifecycle. Device test pending.
   0.8.0 CI: run 47170422306 green (qemu re-run twice for unrelated intermittent steps). APK 187,922,805 bytes,
   SHA-256 0521a23d…3501. Emulator: prepared in ~9.6 s, reused, recovered, repaired, user data unchanged.
   0.9.0 (branch feature/perf-audit, from 8199cbd): performance audit. Overlay diagnostics (frame-time p95/p99/max,
   hitches, threads and cores, game affinity, cluster clocks, Xvfb writes, upload time, overlay cost), benchmark
   log, opt-in experiments (all cores, CALLRET, BIGBLOCK 3, no limiter); defaults identical to 0.8.0.
   CI run 47229197618: 204 unit tests, APK 187,922,809 bytes, SHA-256 71d6358f…2851, emulator PASS; qemu: every
   experiment PASS, singlecpu=true pins 2 game threads to CPU 0, all-cores removes it; 640x480 baseline case hung
   once (intermittent); re-run: 68/68 PASS, affinity identical. Next: owner benchmarks per docs/PERFORMANCE_AUDIT.md section 6.
   0.9.0 on the phone (owner): baseline avg ~53, median ~54.5, 6 hitches >100 ms/min, game NOT pinned (0-7), big
   cores at low clocks; storage/RAM/thermal ruled out. Owner approved items 0, 1, 2.
   0.9.1 (branch feature/perf-tuning from 9a09a40): hitch log and extra benchmark columns; opt-in performance hint
   (PerformanceHintManager) and Box64 translation cache (DynaCache, limit + Clear); one experiment at a time.
   CI run 47250849872 green: build, lint, 220 unit tests, qemu 72/72 (cache written by run 1, loaded by run 2), emulator; APK 187,939,189 bytes, SHA-256 3981ffad…9b5b.
   Owner: 0.9.1 = official stable baseline (96a793a). Full audit on branch audit/0.9.1-full-audit → 0.9.2: six
   isolated fixes (save export/import locations, saves kept in the private copy, translation cache completeness check,
   held keys released on pause, runtime screen guarded while playing, session log pruning). docs/AUDIT_0.9.2.md.
   CI run 47267784380 green: build, lint, 229 unit tests, qemu 72/72, emulator; APK 187,939,193 bytes, SHA-256 d8c92d28…e9e2.
   0.9.3 (branch perf/0.9.3-engineering from a26c753): tear-free presentation experiment (copy after X DAMAGE +
   3 ms quiet, 3 buffers), CI tear measurement (current 9.0 % torn vs experiment 0 %), lighter compact overlay, app
   CPU and 0.1 % low. CI run 47453294466 green (235 unit tests, lint, qemu 74/74, emulator); APK SHA-256 0963ae8e…8332.
   docs/ULTIMATE_FINAL_ENGINEERING_AUDIT.md.
1. Owner: install app 0.3.5-dev.1 (keep runtime r6), Runtime → Display test → Start, check the screen, pause/resume,
   let it run a few minutes, Stop, Copy report; send the report and a phone screenshot.
2. Agent: analyse the device report; step 3.3 (touch input) only after step 3.2 passes on the device.
