# Built-in Runtime r6 (0.8.0)

Status: implemented and CI-tested (run 47170422306, all jobs green; APK `SHC-Port-0.8.0.apk`, 187,922,805 bytes,
SHA-256 `0521a23dee548bb2ea1a1e2ef3e05c772c9d82e527a224579a37b02442fe3501`). **Not verified on the phone yet.**
The qemu job needed two re-runs: once a hang after the sound step (cancelled after 55 min), once the existing
DirectDraw pre-check at 1280×960 saw no picture in its 10 s window — the same intermittent check seen in 0.7.0;
both unrelated to the runtime, whose 4,774 files matched in every attempt. Branch `feature/embedded-runtime-r6`
(from 0.7.0 `9a5273b`). Recovery points: 0.7.0 `9a5273b`, 0.6.1 `768cfe9`, 0.6.0 `82b0adf`, 0.5.1 `6e1ef56`.

**One APK → install → open → runtime prepared automatically → import the game → play.**

## What is in the APK

| | |
|---|---|
| Asset | `assets/runtime/shc-runtime.zip`: the runtime r6 package, byte for byte, **stored** (not compressed again) |
| Package | `shc-runtime-r6-box64-v0.3.8-wine-11.0-cncddraw-v7.0.0.0-trixie-glibc2.41android.zip`, 187,244,579 bytes |
| SHA-256 | `da15d44c028e4bf3a13187696bdbd05aa153fe5691b3f4bd0e113fb60e2dc56a` (pinned in `app/embedded-runtime.properties`) |
| Source | "Runtime components" run 44911670217, artifact `shc-runtime-package` (14710845090) — the package verified on the phone on 2026-11-21. Not rebuilt or modified. |
| Index | `assets/runtime/shc-runtime.index`: size and SHA-256 of all 4,774 files, made at build time by the app's own code (`RuntimeIndex.fromZip`) from the verified package; 102 symlinks and 59 executables from the package's own manifest |
| Unpacked | 813,379,062 bytes (775 MB) in the app's private storage |
| APK | about 188 MB (187,922,805 bytes) |

No game data is in the APK; the user still imports their own Stronghold Crusader.

## First launch (and every launch)

`ShcApplication` starts `RuntimePreparer` in the background; the start screen shows progress, a Retry button after a
failure, and Start Game stays disabled until the runtime is **ready**. The work is `core/BuiltInRuntime`:

1. **Recover** from an interrupted earlier attempt: remove `files/runtime.staging`; put `files/runtime.previous` back
   if the new runtime was not finished, or delete it if it was.
2. **Quick status** (every launch, no hashing): the ready marker `files/runtime/.shc-runtime-ready` must name the
   pinned payload SHA-256 and passed checks, and the key files (loader, Box64, Wine, Xvfb, cnc-ddraw, the
   DirectDraw test, `RUNTIME_VERSION`) must have their indexed sizes. Ready → nothing else is done.
3. Otherwise **prepare**:
   * free space ≥ unpacked size + 64 MB, else a clear message ("free some space, Retry"); nothing written;
   * **payload SHA-256** of the whole embedded zip, before anything is written; a damaged APK is refused;
   * **streamed extraction** into `files/runtime.staging` (no temporary copy of the zip): every path checked (no
     absolute paths, `..`, or escapes), every file's size and SHA-256 compared with the index, unknown, duplicate or
     missing files refused (the zip's CRCs are also checked);
   * **configuration with the existing code**: the manifest's symlinks (relative, inside the runtime only) and
     executable bits (`RuntimeArchive.applyManifest`, shared with the manual installer), Box64's ELF interpreter
     pointed at the packaged glibc loader at its final path (`ElfInterp`); all checked afterwards;
   * **activation by renames**: `runtime` → `runtime.previous`, `runtime.staging` → `runtime`;
   * **runtime checks** on the activated runtime: the required self-test steps (glibc loader, glibc start-up/threads/
     fork, Box64 `--version`, Wine `--version`); on failure the new runtime is removed and the previous one restored;
   * **ready marker** written last (temporary file + rename), then `runtime.previous` deleted.
4. A future APK with another pinned runtime is detected by the marker's payload SHA-256 and prepared the same way;
   the working runtime stays until the new one has passed.

Only `files/runtime*` is ever touched: the game copy (`files/game`), Wine prefix (with saves), settings
(SharedPreferences) and logs are never read or written by this. A runtime installed by hand (Runtime screen,
development) is marked "manual" and left alone; "Prepare built-in runtime again" switches back or repairs.

Runtime screen: state, marker and built-in package; **Verify runtime files** (re-hashes all 4,774 files); **Prepare
built-in runtime again**. Diagnostics report: "Runtime state". Log: `files/logs/runtime-prepare.txt`.

## CI (GitHub Actions, standard debug signing, no secrets)

* `scripts/ci/get-runtime-r6.sh` fetches only the pinned package: from run 44911670217, or — once that artifact
  expires (2026-12-21) — from the newest `shc-runtime-r6-verified` artifact that earlier builds re-upload (retention
  90 days). Size and SHA-256 must match the pin, otherwise the build fails; nothing is ever substituted.
* `EmbedRuntime` writes the asset and index (refuses any other SHA-256, CRC errors, unsafe paths, a bad manifest).
* APK check: the zip in the APK is stored, has the pinned size and SHA-256, the index equals the generated one and
  lists every file of the package.
* qemu job: the whole display/Wine/sound/input suite runs on a runtime **prepared by the built-in path**
  (`ExtractRuntime builtin`), fully re-verified (all 4,774 files match).
* Emulator (x86_64): fresh install → prepared automatically from the APK (checks skipped: the arm64 runtime cannot run
  there, state "UNCHECKED"); second launch reused; interrupted activation restored; changed file detected and
  repaired; killed mid-extraction → clean preparation; the user's game files, save and settings unchanged.
* Unit tests (`BuiltInRuntimeTest`, 14): first launch and reuse, damaged payload, file not matching the index,
  missing/extra files, unsafe paths, low storage, failed checks with the previous runtime kept, new version,
  interruptions at every stage, changed installation, manual runtime, skipped checks, marker integrity, index refusal.

## Limits

* Every CI build signs with a new debug key: installing over an older SHC Port is refused by Android; uninstall
  first, which deletes the app's private data (runtime, imported game copy, settings, saves inside the prefix —
  export saves first). The original game folder elsewhere on the phone is not affected. A stable key would allow
  updates in place, but no signing secrets or stored keys are used (owner's rule).
* Storage: about 188 MB for the APK plus 813 MB unpacked runtime (the zip stays inside the installed APK).
* The verified-copy chain needs a build at least every 90 days; a GitHub Release holding the package would make the
  source permanent (repository change: only with the owner's approval).
* The runtime checks run only on arm64 devices; the emulator cannot run them.

## Device test checklist (owner)

A. Clean installation: uninstall SHC Port (export saves first), install 0.8.0, open. Section 2 shows "Preparing
   Runtime r6…" with progress, then "Runtime r6 ready (built in, verified)". No runtime download or import asked.
   Note how long it took. Runtime screen → state shows the marker; Verify runtime files → all 4,774 match.
B. Import the game folder; Start Game becomes available; the game starts.
C. Main menu, a campaign mission, taps, unit selection and movement, building placement, scroll/pinch, sound and
   music, display scaling, Performance overlay: as in 0.7.0.
D. Close the app (swipe away) and reopen: "ready" at once, no second preparation.
E. Recovery: during the first preparation press Home and swipe the app away, reopen: it prepares again and ends
   ready; the imported game and settings are still there. (Optional: Runtime screen → Prepare again → ready.)
If anything fails: Diagnostics → copy the report (it has a "Runtime state" line) and a screenshot of section 2.
