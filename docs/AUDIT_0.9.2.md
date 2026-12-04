# Engineering audit of the 0.9.1 baseline → 0.9.2 release candidate

Date: 2026-12-04. Branch `audit/0.9.1-full-audit` (from the approved baseline `96a793a`, branch
`feature/perf-tuning`). Nothing was merged, no release was published, no historical branch or commit was changed.

Classification used for every finding: **confirmed defect** (shown by evidence), **potential issue** (a real code
path, not observed), **non-critical warning**, **improvement opportunity**, **unverified hypothesis**.
Severity: critical / high / medium / low.

## 1. Verified baseline

| | |
|---|---|
| Baseline | 0.9.1 (versionCode 26), commit `96a793a18fe8e371c3426365afe134d875e2f05f`, branch `feature/perf-tuning` |
| Baseline APK | `SHC-Port-0.9.1.apk`, 187,939,189 bytes, SHA-256 `3981ffad…9b5b`, built by run 47250849872 from `afa79ef` (`96a793a` adds docs only) |
| Earlier versions kept | 0.9.0 `2aa149a` (`feature/perf-audit`), 0.8.0 `8199cbd`, 0.7.0 `9a5273b`, 0.6.1 `768cfe9`, 0.6.0 `82b0adf`, 0.5.1 `6e1ef56`, 0.4.1 `890ef28` |
| Repository | 13 branches, no tags, no releases; PRs #1–#3 open, #4–#8 open drafts (untouched); `main` = `81d0130` (BUILD 1 era, never updated because merging needs the owner) |
| Workflows | `android-build.yml` (tests, lint, APK, qemu display/Wine/Box64 suite, emulator), `runtime-components.yml` (runtime build; only on main/PR/manual), `release.yml` (tag or manual only, never automatic) |

Milestones (from the history, 111 commits): BUILD 1 launcher/CI → BUILD 2 runtime package and self-test → patched
glibc for Android's seccomp (r3) → Wine prefix on Android 16 (r5) → Xvfb in the runtime (r6) → in-app display
(0.3.5) → private game copy (0.3.7) → real game reaches the menu (0.3.8) → Start Game + touch (0.4.0/0.4.1, first
playable) → game sound (0.5.1) → Display Resolution / Scaling (0.6.x) → Performance overlay (0.7.0) → runtime r6
built into the APK (0.8.0) → performance audit (0.9.0) → diagnostics and opt-in experiments (0.9.1).

## 2. Repository and architecture audit

About 14,000 lines of Java (app 7,500, core 6,400), 30 unit-test classes, no native code in the app except the
small ALSA plugin asset; runtime r6 (Box64 0.3.8, Wine 11.0, Android-patched glibc 2.41, Xvfb, cnc-ddraw 7.0.0.0) is
a pinned, SHA-256-verified payload stored unchanged in the APK.

Pipeline: game → cnc-ddraw (GDI) → Wine → Xvfb (framebuffer file in private storage) → app (mmap, GLES2 upload on
change, at least every 250 ms) → screen. Input: touch → TouchMouseMapper → XTEST over the X socket → Wine. Sound:
Wine → winealsa → ALSA plugin → app socket → AudioTrack (160 ms buffer).

Reviewed: Application/Activity lifecycle, session lifecycle (SessionLifecycle), runtime preparation
(BuiltInRuntime, RuntimeArchive, RuntimePreparer), Wine prefix and launch plan, Xvfb start/stop/fallback,
renderer, touch mapper and input sender, keyboard/IME, sound bridge/pump/sink, overlay and monitors, performance
hint, translation cache, game import, private copy, saves, settings stores, manifest, permissions, CI scripts,
secrets in the repository.

Sound already: no permissions (SAF import), `allowBackup=false`, every archive/import path validated (no `..`,
absolute paths or escapes; canonical-path checks; symlinks not followed), runtime activation by renames with
rollback, runtime repair refused while a game runs, display test refused while a game runs, crash recorder, process
cleanup of leftover Xvfb/Wine before each start, touch release on pause/cancel, renderer cannot silently freeze
(upload at least every 250 ms; new surface → new texture), no secrets or binaries committed.

## 3–6. Findings, severity, root cause, fixes

| # | Finding | Class | Severity | Fixed |
|---|---|---|---|---|
| 1 | Export/Import saves look in the wrong folders | confirmed defect | **high** | yes |
| 2 | Private copy can overwrite a save the game changed with the imported version | potential issue | **high** (if it happens) | yes |
| 3 | Translation cache file cut short would crash Box64 at every launch | potential issue | medium | yes |
| 4 | Keys held on a hardware keyboard stay down in the game after pause | confirmed defect (code path) | medium | yes |
| 5 | Runtime screen can stop or replace the runtime under a running game | confirmed defect (code path) | medium | yes |
| 6 | Per-session logs accumulate without limit | confirmed defect | low | yes |
| 7 | Every CI build is signed with a new debug key: no in-place update | non-critical warning (owner's signing decision) | high impact on data | documented, not changed |
| 8 | Occasional minor audio stutter | unverified hypothesis | low | documented |
| 9 | App process uses ~71 % of one core (GL upload + sampling every vsync, overlay) | improvement opportunity | — | not changed (no device measurement) |
| 10 | Overlay costs 59–79 ms CPU/s in detailed mode | non-critical warning | low | documented |
| 11 | Framebuffer read is unsynchronised (tearing; Shown ≠ Game FPS) | non-critical warning (known since 0.9.0) | low | documented |
| 12 | qemu CI case 640x480 hung once (0.9.0 run) | non-critical warning (CI flake) | — | documented |
| 13 | Debug-signed APK is debuggable (run-as possible via adb) | non-critical warning | low | documented |

**1. Saves (confirmed).** `AppPaths.saveDirCandidates()` used `drive_c/users/steamuser/Documents/Stronghold
Crusader/Saves` and `<imported folder>/saves`. On the phone Wine's user folder is `drive_c/users/wine` (0.9.0 device
report, SELinux lines for `.../drive_c/users/wine`), and the game runs from the private copy (D:), never from the
imported folder. So Export found none of the saves the game wrote — the very step the install instructions rely on
before an uninstall. Fix: `SaveLocations` searches every Wine user (except Public), `Documents` and `My Documents`,
the private copy's `saves` and the import's `saves`, case-insensitive like Windows; Import goes to the folder the
game already uses and refuses to guess when the game has not saved yet. Diagnostics lists the folders found.
Unit tests: 3.

**2. Private copy vs saves (potential).** `PrivateGameCopy.sync` re-copied any imported file whose size differed
from the copy. If the import contains `saves/x.sav` and the game saves over `x.sav` (another size), the next launch
put the old imported save back. Fix: `*.sav` files the game changed (or created) in the copy are never overwritten;
an untouched imported save still follows the import. Unit tests: 2.

**3. Translation cache (potential).** Box64 0.3.8 `ReadDynaCache` validates signature, versions, page size and the
program file size, then maps cached blocks from the file without checking that the file contains them (source read
in `src/tools/env.c`). A file cut short (process killed while writing, app killed, storage full) → mapping beyond
EOF → SIGBUS in the game at every launch. Fix: `DynaCacheFiles` checks every cache file against its own header
before a launch (only with the experiment on) and removes incomplete ones; Box64 then translates that code again.
Unit tests: 3. CI: every file Box64 really wrote has exactly the header's length; a copy cut by 4 KB is removed and
the complete one kept; the second run keeps every file of the first.

**4. Held keys (confirmed by code).** `GameInput.releaseButtons()` released only mouse buttons. Android does not
deliver a key-up to a paused activity, so a held arrow key kept scrolling and Shift/Ctrl stayed down. Fix: held
keys are tracked and released with the buttons (reconnecting if needed; XTEST key state belongs to the server).

**5. Runtime screen (confirmed by code).** Install/Remove runtime, self-test and Wine tests were enabled while a game
ran; the Wine tests stop leftover Wine processes (= the game) and install/remove replace the runtime under it. Fix:
disabled while a game runs, with a note (the repair button and the display test already had this guard).

**6. Logs (confirmed).** Each start/Report wrote new files to `logs/` and nothing removed them. Fix: at each start
the newest 10 files of each session-log kind are kept; benchmark, hitch, crash, import and self-test logs untouched.
Unit test: 1.

**7. Signing (warning).** Owner's decision (0.3.6): standard automatic debug signing, no secrets. Each CI runner
creates a new random debug key (0.9.0 `ed9738bd…`, 0.9.1 `5ff0aebc…`, 0.9.2 `3bf1e6eb…`), so Android refuses to update
in place; an uninstall deletes all app data. The key of the installed build no longer exists anywhere, so no APK can
be made that updates it. Not changed: a stable key would need a secret or a stored private key, both excluded by the
owner's rules. See section 17.

**8. Audio stutter (hypothesis).** Android side reported 0 underruns in every device reading; the AudioTrack buffer
(160 ms) never starved. The most likely cause is inside Wine (dsound mixer thread in the game process) when the
game itself stalls (6 frame gaps over 100 ms per minute, max 434 ms in the 0.9.0 readings). A bigger app buffer would
add latency (excluded) and would not help a stall upstream. 0.9.1's hitch log records underruns per hitch, which
can confirm or refute the correlation on the phone.

## 7. Performance improvements implemented

None. No performance change was made in 0.9.2: there is no device measurement to support one, and the owner closed
the performance work at 0.9.1. The opt-in experiments of 0.9.1 (performance hint, translation cache) stay optional
and off by default; fix 3 makes the cache experiment safe against damaged files.

## 8. Performance changes investigated and rejected

| Candidate | Why not |
|---|---|
| Game pinned to one core (`singlecpu`) | refuted on the phone (allowed 0-7) |
| Storage/writeback stalls | ruled out on the phone (0 KB/s, 0 faults) |
| Bigger audio buffer | adds latency; Android side never underran |
| 16-bit display path, DAMAGE-driven presentation | not approved (0.9.0 plan items 3–4); display path changes need device tests |
| Lighter app-side sampling (app 71 % of a core) | benefit to game FPS unmeasured (other cores); left for an approved, measured change |
| Risky Box64 options (SAFEFLAGS=0, DIRTY, STRONGMEM) | crash risk; excluded |
| Lower resolution | costs picture quality; already a user setting |

## 9–10. Tests and results

| Test | Where | Result |
|---|---|---|
| Unit tests (229, +9 new) | local JDK 17 and CI | PASS |
| Android lint (abort on error) | CI | PASS |
| APK build and verification (package, version, minSdk 26 / targetSdk 28, launcher, signer, runtime payload SHA-256 = pin `da15d44c…`) | CI | PASS |
| qemu suite: runtime r6 built-in preparation (all 4,774 files), Xvfb, prefix, pixels, input, sound, stand-in game, resolutions, experiments, translation cache incl. completeness check against real Box64 files | CI (arm64 under qemu) | **72/72 PASS** |
| Emulator smoke: install, first launch, runtime prepare/reuse/recover/repair, data kept, overlay never takes touches | CI (x86_64 API 30) | **PASS** |
| runtime-components workflow | — | **not run** (dispatch was refused by this session's permission policy; runtime r6 unchanged and verified by SHA-256 in the APK) |

## 11. Physical-device status

Verified on the Xiaomi 25053PC47G (Android 16) by the owner: up to 0.9.0 (game, touch, sound, resolution/stretch,
overlay; performance readings). **0.9.1 and 0.9.2 have not been tested on the phone.** Needs the phone: every 0.9.2
fix in real use (save export/import with real saves, held keys on a hardware keyboard, runtime screen while a game
runs), the performance hint, the translation cache with the real game, long-run stability.

## 12. Remaining limitations

Unsynchronised framebuffer read (tearing), stretch distortion by design, no GPU path, update needs uninstall
(signing), overlay cost in detailed mode, translation cache only from the second session, performance hint
acceptance by Android unknown, long-run stability (hours) not tested on the device.

## 13. Regression analysis

All six fixes are isolated commits. With every experiment off, the game's launch command, environment and
ddraw.ini are unchanged from 0.9.1 (unit tests); runtime r6 is byte-identical; touch mapping, display and sound code
are unchanged except the held-key release on pause. Behaviour changes a user can notice: Export finds more saves,
Import can refuse ("the game has not saved yet"), runtime buttons are disabled while the game runs, old session
logs are removed.

## 14–17. APK, checksum, link, installation

| | |
|---|---|
| File | `SHC-Port-0.9.2.apk`, 187,939,193 bytes, version 0.9.2 (27), package `io.github.saefalasalynbtel198.shcport` |
| SHA-256 | `d8c92d284dbf6018470d88b17c32a0825c1321a87721762be7b36bcd41dce9e2` |
| Source | branch `audit/0.9.1-full-audit`, commit `ae1f773` (code); CI run [47267784380](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/47267784380) all jobs green |
| Download | https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/47267784380/artifacts/15808734667 (GitHub sign-in; expires 2027-01-03) |
| Contents | minSdk 26 / targetSdk 28, no native ABIs in the app (runtime is a stored asset), runtime payload SHA-256 `da15d44c…dc56a` = pin, signer Android Debug `3bf1e6eb…c3ce` |

Installation and data preservation:
* The 0.9.2 APK **cannot update** the installed 0.9.0/0.9.1: different signing key. Android will say the app is not
  installed / conflicts. Uninstalling deletes the imported game copy, runtime, Wine prefix (including saves the game
  wrote there), settings, logs and cache. The original game files on the phone (the folder imported from) are not
  affected.
* The Export saves button of the installed 0.9.0/0.9.1 has defect 1: it will most likely export 0 saves. If there
  are saves worth keeping, they can only be taken out of the installed app with a computer (adb, USB debugging):
  the installed build is a debug build, so
  `adb exec-out run-as io.github.saefalasalynbtel198.shcport tar -cf - files/prefix/wine/drive_c/users files/game-private > shc-backup.tar`
  copies them (then they can be put back with 0.9.2's Import saves). Without saves to keep: uninstall, install 0.9.2,
  import the game again.
* From 0.9.2 on, Export saves works; export before every future uninstall.

## 18. Release readiness

0.9.2 is a **release candidate pending device verification**: it builds, passes all automated checks that were run,
keeps runtime r6 and every working feature, and fixes the save-export defect that makes uninstall-based updates
risky. It should not be called stable until the owner has run it on the phone (game, touch, sound, display, overlay,
Export saves).
