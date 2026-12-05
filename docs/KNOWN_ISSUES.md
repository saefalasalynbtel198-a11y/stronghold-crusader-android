# Known issues and limitations

## 0.9.3 (release candidate, not yet verified on the phone)

* Tear-free presentation is an experiment: verified in CI (qemu), not yet on the phone; it adds 9 MB of frame
  copies while on and up to ~3 ms between a frame and its copy. If anything looks wrong, turn it off (All
  experiments off): drawing is then exactly as before.
* With the experiment off, occasional tearing remains (the renderer reads Xvfb's picture at screen refresh).

## 0.9.2 (release candidate, not yet verified on the phone)

* Updating needs an uninstall (new debug key per CI build); uninstalling deletes the imported game, runtime, Wine
  prefix with saves, settings and cache. Export saves first (works from 0.9.2 on; in 0.9.0/0.9.1 it finds no saves).
* Import saves refuses until the game has saved once (the save folder of this game version is then known).
* Occasional minor audio stutter: Android reports no underruns; most likely Wine's mixer during the game's own
  stalls (unverified).

## Performance experiments (0.9.1, not yet verified on the phone)

* Performance hint: Android may refuse hint sessions for Wine's threads (they run in the app's child processes);
  the status line then says which threads were accepted. More CPU speed means more battery use and heat.
* Translation cache: helps only from the second session on; written only when the game is ended with Exit/Stop or
  from its own menu (not when Android kills the app); it may not cover code that Wine does not map from files.
  Unknown whether Box64 0.3.8's cache is stable with this game: if the game misbehaves, Clear the cache and turn the
  experiment off.
* Hitch log timestamps are accurate to the frame; the thread/clock context is that of the same second.

## Performance audit (0.9.0, not yet verified on the phone)

* No optimisation is verified on the phone; all experiments are off by default and the defaults equal 0.8.0.
* "Shown on phone" can exceed Game FPS: the app reads the Xvfb framebuffer without synchronisation, so a frame read
  while Xvfb is writing it is counted (and drawn) as an extra, partly torn picture. Not changed in 0.9.0.
* "Use all CPU cores" may make the game unstable if it relies on running on one core (the reason `singlecpu=true`
  was chosen); CALLRET may crash code that changes return addresses; BIGBLOCK 3 may add translation pauses. Turn
  the switch off again (Settings → Performance → All experiments off) if anything goes wrong.
* 1 % low over a short window (under a minute) rests on very few frames; use the benchmark log's per-minute lines.
* CPU cluster clocks are N/A where the device hides cpufreq.

## Built-in runtime (0.8.0, not yet verified on the phone)

* Each CI build has a new debug key: uninstall the previous SHC Port first (export saves first); this deletes the
  app's private data, so the game must be imported again.
* About 1 GB of storage in total (APK 188 MB + 813 MB unpacked runtime).
* The verified-copy chain for CI needs a build at least every 90 days (a GitHub Release would make it permanent).

## Performance overlay (0.7.0, not yet verified on the phone)

* Game FPS counts full new images delivered to the X screen; menus that do not change the image show low or 0 FPS.
* Total device CPU and CPU temperature are not available to apps on Android (N/A); battery temperature is shown.
* The game's own rendering resolution is not visible to the app (N/A).
* Statistics restart when the overlay is shown again (after Home, hide, or a settings change).

## Display Scaling Mode (0.6.1, not yet verified on the phone)

* Stretch changes proportions (4:3 shown at about 2:1 on the Xiaomi): circles look like ovals.
* Fill crops the top and bottom on a wide phone; the cut-off parts (possibly part of the bottom HUD) cannot be reached.

## Display Resolution (0.6.0, not yet verified on the phone)

* The game's own resolution (saved in its options) is not changed by the app; set the same size in the game's options.
* Device resolution: not 4:3; heaviest option; whether the game accepts such a size is unverified.
* The diagnostic tests always run at 1024 × 768. Details: docs/DISPLAY_RESOLUTION.md.

## Blocking gameplay

1. **The game cannot be started yet.** The runtime can be installed and self-tested (BUILD 2), but there is no
   display server yet (BUILD 3). The *Start game* button is disabled and says why.
2. **No supported game copy is available to the project.** The supplied archive is a modified repack of the
   SecuROM disc release (see SOURCE_ARCHIVE_AUDIT.md §6). A DRM-free HD 1.41 copy is required for testing.

## Functional limitations (BUILD 1)

* Touch controls are exercised on a test surface only; nothing is injected into a game yet.
* Save management covers file export/import only; in-game save/load is untested.
* DirectPlay multiplayer, WinHelp `.hlp` files and the map editor are out of scope for now.
* No hardware mouse/keyboard pass-through yet.

## BUILD 2 risks (to be answered by the on-device self-test)

* **glibc vs. Android seccomp — confirmed on a device.** Box64 was killed by SIGSYS (exit 159) on Android 16 because
  glibc registers `rseq`, which Android's app filter blocks. The tunable (0.2.1) was not enough: the device
  also blocks `set_robust_list`, which glibc calls in every process. Since 0.2.2-dev.1 the runtime ships an
  Android-patched glibc (runtime/glibc-android). If that still fails on a device, the next option is a Box64 built
  against Android's own libc (bionic), as Winlator's bionic edition does.
* **Kernel page size.** Some newer devices use 16 KB pages; Box64 and Wine must cope (Box64 supports
  non-4K page sizes on other platforms; untested here).
* **Self-test proves execution only.** Passing all three steps does not mean the game renders; that needs the
  display server (BUILD 3).
* The runtime package must be downloaded from GitHub Actions and selected manually (artifact downloads are a
  zip containing the package zip — extract once on the PC/phone first).

## Engineering debt

* GitHub Actions are pinned to major tags (`@v4`, `@v3`, `@v2`), not commit SHAs — pin once SHAs can be verified.
* No Gradle wrapper jar in the repository (CI installs Gradle 8.11.1 via `gradle/actions/setup-gradle`).
* `CNC_DDRAW_SHA256` is empty until the first `runtime-components.yml` run records it.
* cnc-ddraw defaults in `CncDdrawConfig` are untuned.
* targetSdk is 28 from BUILD 2 (decision in ARCHITECTURE.md); the app cannot be published on Google Play.

## Android seccomp (app filter)

* Android traps syscalls outside its app allowlist with SIGSYS. The runtime's glibc is patched for those found so
  far (`runtime/glibc-android/README.md`): `rseq`, `set_robust_list`, `faccessat2`, `fchmodat2`, `clone3`,
  `accept` (0.3.1 / r5).
* System V IPC (`shmget`, `shmat`, `semget`, `msgget`) and POSIX message queues are blocked for apps and are not
  patched. X11 MIT-SHM uses `shmget`: the phase 3 display path must work without it.
* CI checks the Wine start-up path against the allowlist (`runtime/android/`), but only under qemu on Linux;
  the device remains the authority.

## Runtime r6 notes

* CI artifacts expire: r5 (run 44823423675) on 2026-12-20, r6 (run 44911670217) on 2026-12-21. Keep a downloaded
  copy of r5 as the fallback, or ask for a GitHub pre-release to hold both.
* `runtime/glibc-android/README.md` does not yet list the setuid/setgid/shmget hunks (kept unchanged so the r6
  package stays byte-identical to the tested one); the patch file in the package is complete. Updated with the next
  runtime change.
* Xvfb is a patched copy of Debian's binary (three path strings); if Debian changes the binary layout the patch
  step fails the build instead of producing a broken package.

## Game launch test (0.3.6 – 0.3.7)

* 0.3.6 on the phone: the real game ended after about 2 s with exit code 0; Wine could not map its code sections
  executable because the game was on Android shared storage (noexec). 0.3.7 runs it from a SHA-256-verified private
  copy in internal storage (needs internal space for the whole game folder + 256 MB). Why the game chose to exit is not
  known yet; the 0.3.7 report's exit analysis is meant to show it. 0.3.7 is not yet run on the phone.
* 0.3.8 on the phone: the real game reached its "Enter Your Title" menu (no input in the launch test).
* 0.4.0 on the phone: menu reached, cursor and keys work, taps did not click (press/release sent together).
  0.4.1 holds each click 120 ms and adds a Right toggle: playable on the phone (menus, unit selection and orders,
  building). Comfort of the controls in long play is being evaluated by an experienced player.
* cnc-ddraw ignores mouse buttons while its cursor lock is off; if the lock is ever lost, the first click only
  re-locks it (a second tap then works).
* Sound: works on the owner's phone (0.5.1: music and effects, no noticeable delay). A very minor, brief stutter may
  remain about every 10-20 s; barely noticeable, gameplay unaffected; left as is by the owner's decision (0.5.1 removed
  Wine's silent lead-ins, which caused the more frequent stutter of 0.5.0).
* When the app is in the background, Android may freeze or stop it (no foreground service yet); return to the game
  through Start Game. If Android kills the app, the next start stops leftover Wine/Xvfb processes.
* The game screen's long press = right click uses the touch settings' long-press time (Control settings).
* Intro videos (Bink) run under Box64 and cannot be skipped yet.
* The imported 2012 GOG build is older than 1.41 and unverified (UNKNOWN).
* Android external storage cannot be made read-only for the game; changes are detected and reported, not prevented.

## Display test (0.3.2-dev.1 – 0.3.5-dev.1)

* 0.3.2–0.3.4 create the Wine prefix only if `files/prefix` already exists (left by the self-test or the Wine tests);
  with fresh app data wineboot fails with `chdir to .../prefix/wine : No such file or directory`. Fixed in 0.3.5-dev.1
  — CI-reproduced and CI-tested, not yet device-tested.
* Up to 0.3.6-dev.2, CI debug APKs were signed with a new key on every CI run (0.3.5-dev.1 `fcd0e71c…`), so Android
  refuses updates between them; uninstalling removes the runtime, the Wine prefix and the imported game copy. This is
  the likely reason `files/prefix` was missing before the 0.3.4 run. 0.3.6 is also debug-signed (owner's decision): 0.3.5-dev.1
  must be uninstalled first, and a later APK may need the same (docs/SIGNING.md).

* 0.3.3-dev.1 passes the hard-link check on the device but Xvfb fails with "Cannot write display number to fd 3"
  (Android's mksh closes fd 3 on exec); fixed in 0.3.4-dev.1 (`-displayfd 1`, no shell) — CI-reproduced and
  CI-tested, not yet device-tested.
* After writing the display number Xvfb closes its stdout; descriptor 1 can later be reused inside Xvfb (for example
  by a client connection). Xvfb itself writes its messages to stderr, and xkbcomp writes its result to a file, so
  nothing is expected on descriptor 1; the report shows any byte that arrives after the number.

* 0.3.2-dev.1 cannot start Xvfb on Android (hard links are forbidden to apps, Xvfb's lock file needs one); fixed
  in 0.3.3-dev.1 (`-displayfd`, no lock file) — CI-reproduced and CI-tested, not yet device-tested.
* Without a lock file, two Xvfb starting at the same instant on the same display are separated only by the
  abstract socket bind: the second one is refused by the kernel and the app moves to the next display.

* Tearing: Xvfb has no frame lock, so an upload can occasionally mix two frames. Memory access is safe (read-only
  mapping, new file per session, Xvfb unlinks rather than truncates its file).
* Latency is not measured end to end; the app uploads a changed picture at most one display frame after Xvfb holds
  it. Display FPS (screen refresh), uploads/s and Wine content FPS (counter strip) are reported separately.
* Display numbers :37–:40 are used because abstract sockets are shared by all apps; if all four are taken the test
  says so.
* The CI display job uses the r6 artifact of run 44911670217 (expires 2026-12-21).
