# Release notes

## 0.9.3 — Tear-free presentation experiment, lighter overlay (release candidate, branch perf/0.9.3-engineering)

* **New experiment, off by default:** Settings → Performance experiments → *Tear-free presentation*. The app copies
  each finished game frame right after the X server reports it and draws only whole frames. CI (qemu): the current
  drawing showed a torn picture in 9.0 % of reads, the experiment in 0 % (495 of 495 frames whole). Not yet measured
  on the phone.
* **Overlay:** compact mode skips the detailed-only readings (less overhead); detailed mode shows the app's own CPU
  and the 0.1 % low (after 1000 frame intervals); both are in the benchmark log; the experiment line is labelled
  "Experiment".
* Unchanged: runtime r6, game launch settings, touch, sound, display settings, all defaults. With every experiment
  off, 0.9.3 runs the game exactly like 0.9.2 except the lighter compact overlay.
* APK `SHC-Port-0.9.3.apk`, 187,955,573 bytes, SHA-256 `0963ae8e8981c5ae1a669a5671005d6e34c7c19242f8222fd999afae78848332`
  (run 47453294466: 235 unit tests, lint, qemu 74/74, emulator PASS). Needs an uninstall: export saves first.
* Phone checks: (1) all experiments off: game, touch, sound, Stretch to Full Screen, overlay compact and detailed;
  (2) only *Tear-free presentation* on: the overlay's Experiment line says "on", play 5 minutes, look for tearing
  while scrolling, compare FPS/hitches with (1); (3) Export saves after saving once.
* Report: docs/ULTIMATE_FINAL_ENGINEERING_AUDIT.md.

## 0.9.2 — Audit fixes on the 0.9.1 baseline (release candidate, branch audit/0.9.1-full-audit)

* **Saves:** Export/Import saves now find the saves the game really writes (Wine's user folder `wine`, the private
  copy, the import; any letter case). Before, Export found none of them. Import goes into the folder the game uses.
* **Private copy:** a save the game changed is never overwritten by the imported folder's version.
* **Translation cache experiment:** cache files cut short are removed before a launch (Box64 would crash on them).
* **Keyboard:** keys held on a hardware keyboard are released when the game screen pauses.
* **Runtime screen:** install/remove, self-test and Wine tests are disabled while the game runs.
* **Logs:** only the newest 10 per-session logs of each kind are kept.
* Unchanged: runtime r6 (payload SHA-256 `da15d44c…` as pinned), touch mapping, display, sound, overlay, experiments
  (all off by default), game launch configuration.
* APK `SHC-Port-0.9.2.apk`, 187,939,193 bytes, SHA-256 `d8c92d284dbf6018470d88b17c32a0825c1321a87721762be7b36bcd41dce9e2`
  (run 47267784380: 229 unit tests, lint, qemu 72/72, emulator PASS). New debug key: needs an uninstall (see report).
* Full report: docs/AUDIT_0.9.2.md. Not yet tested on the phone.

## 0.9.1 — Performance diagnostics and two opt-in experiments (test build, branch feature/perf-tuning)

* **No change by default.** All experiments off = the same game configuration as 0.9.0. No performance gain is
  claimed; the experiments are for measuring on the phone.
* Diagnostics: hitch log (every frame over 100 ms with threads, cores, clocks, Xvfb faults, sound underruns);
  benchmark log gains clocks, top threads, game scheduling, experiment states; overlay "Game sched"; report lists
  Box64 untranslatable instructions and the game's scheduling groups.
* Experiment "Android performance hint": PerformanceHintManager session for the game's busiest threads and Xvfb,
  target 16.7 ms, actual frame times; only while the game screen is shown; stops when paused, closed or hot.
* Experiment "Box64 translation cache": Box64 DynaCache in private storage, size limit 128–1024 MB (default 512),
  Clear button; written at Exit/Stop (SIGQUIT before the processes are ended).
* Settings: one experiment at a time.
* Unchanged: runtime r6, Box64/Wine/glibc/cnc-ddraw binaries, display, touch, sound, game files.
* APK `SHC-Port-0.9.1.apk`, 187,939,189 bytes, SHA-256
  `3981ffadae73fb042b3bb892ed789c481be21da5d089fe4eb5a389f063fd9b5b` (run 47250849872: build, 220 unit tests, qemu 72/72 incl. cache written then loaded, emulator PASS). New debug key: uninstall the
  previous SHC Port first (the game must be imported again).

## 0.9.0 — Performance audit: diagnostics and opt-in experiments (test build, branch feature/perf-audit)

* **No performance change by default.** With all experiments off, the game launches exactly as in 0.8.0 (same
  ddraw.ini values, same environment). Nothing here is a measured improvement on the phone yet.
* Detailed overlay: frame time mean/p95/p99/max; average, median and minimum FPS with sample length; hitches over
  50 ms and over 100 ms; busiest threads (CPU %, core); the game's allowed CPUs ("PINNED TO ONE CORE" warning);
  CPU cluster clocks; Xvfb storage writes, major faults, Dirty/Writeback; picture upload time; the overlay's own CPU
  cost; active experiments. Compact mode warns "Game on 1 core".
* Settings → Performance experiments (each off by default, one change each): Use all CPU cores (cnc-ddraw
  `singlecpu=false`), Box64 CALLRET, Box64 BIGBLOCK 3, No frame limiter (diagnostic). "All experiments off" resets.
* Benchmark log (off by default): one CSV line per minute to the app's `logs/benchmark.csv`; Report → Copy adds the
  last 30 lines.
* Finding (CI, qemu arm64): with the current `singlecpu=true`, game threads are allowed only CPU 0; with "Use all
  CPU cores" they may use every core. The likely main limit on the phone; to be measured there.
* Unchanged: runtime r6 (Box64, Wine, glibc, cnc-ddraw binaries), display/sound/touch paths, game files, defaults.
* Tests: 204 unit tests; qemu step 4d runs each experiment (picture, shape, touch mapping) and reports the game
  threads' allowed CPUs; emulator lifecycle as 0.8.0. docs/PERFORMANCE_AUDIT.md (benchmark protocol included).
* APK `SHC-Port-0.9.0.apk`, 187,922,809 bytes, SHA-256
  `71d6358f57b23077397e8ce54828c48ae0f2510f0a7ab6018998a4e8b1622851` (run 47229197618, green: qemu 68/68 PASS on re-run). New debug key per CI build:
  uninstall the previous SHC Port first (export saves first; the game must be imported again).

## 0.8.0 — Runtime r6 built into the APK (test build, branch feature/embedded-runtime-r6)

* One APK: the exact verified runtime r6 package (SHA-256 `da15d44c…dc56a`, from run 44911670217) is inside the APK,
  stored unchanged. No runtime download or import any more.
* First launch prepares it automatically with progress: storage check, payload SHA-256, streamed extraction with a
  size and SHA-256 check of each of its 4,774 files, symlinks/executables/Box64 loader link with the existing code,
  activation by renames, the runtime's own checks, ready marker last. Retry on failure; Start Game only when ready.
* Later launches reuse it (quick marker and key-file check). Interrupted preparations are cleaned up or rolled back;
  a future built-in runtime is detected and prepared next to the working one.
* Runtime screen: Verify runtime files (all), Prepare built-in runtime again; manual install kept for development.
* The game copy, prefix, saves and settings are never touched by the runtime preparation.
* APK about 188 MB; 813 MB unpacked runtime in private storage.
* Unchanged: runtime r6 itself, Wine/Box64 settings, display, touch, sound, scaling, Performance overlay.
* Tests: 14 new unit tests (197); CI checks the payload in the APK; the qemu suite runs on a runtime prepared by the
  built-in path; the emulator tests first launch, reuse, recovery and repair. docs/BUILT_IN_RUNTIME.md.

## 0.7.0 — Game Performance Overlay (test build)

* Settings → Game Performance Overlay (off by default): compact or detailed panel, corner, opacity, FPS graph, reset.
  In the game, long-press Report to hide/show it. It never takes touches.
* Game FPS is measured where game frames reach the display: X DAMAGE reports of the X screen (after the game,
  cnc-ddraw and Wine), with frame time, 60 s average/minimum and 1 % low. CI: 519 counted vs. 519 frames numbered by
  a test program in 20 s; 18.1 vs 18.0 fps through cnc-ddraw. "Shown on phone" and the screen refresh rate are
  separate, labelled metrics.
* CPU (game + app, % of all cores), RAM (now, peak, trend), X screen, scaling, pipeline, sound (streams, buffer,
  underruns, errors), battery, battery temperature, thermal status. Not measurable → N/A (total device CPU, the
  game's own resolution, CPU temperature).
* Monitoring only while shown: stopped when off, hidden, paused, or the game ends. No new permission.
* Unchanged: runtime r6, Wine/Box64, display and sound paths, touch mapping and timing, scaling, game files.
* Tests: 26 new unit tests (183 in all); CI qemu step 4e (FPS accuracy) and FPS through cnc-ddraw in step 4d;
  emulator: touches on the panel reach the game surface. docs/PERFORMANCE_OVERLAY.md.

## 0.6.1 — Display Scaling Mode (test build)

* Settings → Display Scaling Mode: **Stretch to full screen (default)**, Preserve aspect ratio, Fill screen (crop),
  Auto. Applied at the next Start Game.
* Stretch: the whole game frame stretched to the whole game area; no black bars, nothing cropped. Touches map to the
  stretched picture (separate horizontal and vertical scale); gestures and click timing unchanged.
* The game area is now the screen left of the side buttons (the buttons no longer float over the picture).
* Why 0.6.0 showed bars with Device resolution: the game's own 4:3 picture was letterboxed by cnc-ddraw inside the
  wide X screen. Device + Stretch now sets cnc-ddraw `maintas=false` (this combination only).
* At 1024 × 768 the Xvfb command line and ddraw.ini are unchanged from 0.5.1/0.6.0 in every scaling mode.
* Tests: 7 new unit tests (157 in all); CI step 4d adds Stretch on the default screen and on a wide screen.
* Not verified on the phone yet. 0.6.0 and 0.5.1 remain recoverable (commits cc9e832…82b0adf and 6e1ef56).

## 0.6.0 — Display Resolution setting (test build; sound, touch and launch path unchanged at the default)

* Settings → Display Resolution: 640 × 480, 800 × 600, 1024 × 768 (default), 1280 × 960, Device resolution, Auto.
  Applied at the next Start Game; "Restore default display" returns to 1024 × 768. Existing installs keep 1024 × 768.
* The setting chooses the X screen (Xvfb) the game draws into; for sizes other than 1024 × 768 that size is offered to
  the game as a DirectDraw mode. The game's own resolution is still chosen in the game's options (the app cannot
  change it); cnc-ddraw scales it onto the X screen with the shape kept.
* Picture: aspect kept, centred, black bars; touches mapped with the same geometry at every size. New: a touch that
  starts in a black bar does nothing.
* Safe start: size validated, framebuffer size checked, DirectDraw pre-check per size; on any failure the app falls
  back to 1024 × 768 and says so (message + Report). Report has a Display Resolution line.
* At 1024 × 768 the Xvfb command line and ddraw.ini are byte-identical to 0.5.1. Runtime r6, Wine/Box64 settings,
  sound (plugin and bridge), click timing and gestures unchanged.
* Tests: 12 new unit tests (150 in all); CI step 4d runs three other screen sizes under qemu with Wine + cnc-ddraw
  (pre-check, picture, game mode, taps at the right game pixel, bar touches ignored). docs/DISPLAY_RESOLUTION.md.
* Not verified on a phone yet. 0.5.1 must be uninstalled first (debug key of each build differs).

## 0.5.1 — smoother game sound (fix of a slight stutter in 0.5.0)

* Device result of 0.5.0 (owner): music and effects play with no lag; touch controls unchanged; a very slight
  stutter. The Report showed Android's output never ran dry (0 underruns, 160 ms buffer, 30 s played).
* Cause: Wine inserts a period of silence (about 10 ms) whenever it finds nothing left in its ALSA device
  (winealsa `alsa_write_data` lead-in). The plugin reported audio as played as soon as Android's output accepted it, so
  when Wine's audio thread was a little late on the busy phone, the device looked empty although Android still had up
  to 160 ms of sound queued, and Wine added silence. Reproduced in a test (late writer + Wine's rule: 24 gaps in 5 s).
* Fix (plugin only): while the stream runs, the last period written is not reported as played, so Wine never sees an
  empty device while Android still plays; with the same late writer: 0 gaps.
* Nothing else changed: touch controls, display, launch path, runtime r6 files, sound settings.
* CI: a regression test runs the plugin with the app's receiver (on time, late writer, two streams, no app).
* 0.5.0 must be uninstalled first (debug key of each build differs).

## 0.5.0 — game sound (test build; touch controls unchanged from 0.4.1)

* Device result of 0.4.1 (owner): playable — menus, starting a game, unit selection by tap and drag, move orders,
  building placement and construction. 0.4.1 is the recorded baseline (docs/BASELINE_0.4.1.md).
* Why there was no sound: Wine sends the game's sound through its ALSA driver to runtime r6's native libasound, which
  needs ALSA sound devices; Android does not let apps open them (docs/AUDIO_AND_RESOLUTION_INVESTIGATION.md).
* New: a small ALSA plugin (arm64, in the APK) hands the sound to the app, which plays it through Android (AudioTrack,
  one per stream the game opens). The game is paced by the real output; if the app is not listening the plugin keeps
  time by the clock, so the game never waits for sound.
* Settings → Sound: Game sound on/off (next Start Game; off = launch exactly as 0.4.1), Volume, Mute (live). Music and
  effects keep their own sliders in the game's options.
* Sound pauses while the game screen is not shown or another app takes the audio focus (call, alarm) and resumes
  after; it stops with Exit. Report shows the sound streams (rate, channels, buffer, underruns).
* Runtime r6 files unchanged: the plugin and its configuration are installed into app storage; the game's environment
  gains ALSA_CONFIG_PATH and winepulse.drv=d (Wine's ALSA driver only) when sound is on.
* Touch input, click timing, gestures and the display are unchanged.
* Not verified on a phone yet. 0.4.1 must be uninstalled first (debug key of each build differs).

## 0.4.1 — taps click in the game (fix of 0.4.0's touch input)

* Device result of 0.4.0 (owner, Stronghold Crusader HD 1.41): Start Game, intro and main menu work; the cursor
  follows the finger exactly and Esc/Enter/Space/Keys work, but tapping "Crusader" did nothing.
* Cause: a tap sent left press and left release to the X server at the same instant (0 ms apart). The CI test
  window reads Windows messages, which queue both, so it saw the click; the game reads the mouse button state once
  per frame and sees the button already up. cnc-ddraw (which hides mouse messages while its cursor lock is off) was
  checked in its v7.0.0.0 source: the moving cursor shows the lock was on, so it was not the cause.
* Fix: every click holds the button like a real mouse click (120 ms, adjustable in Control settings: "Click: button
  held for"): tap = move → left press → hold → release; long press = right click with the same hold; a very short drag
  is extended to the hold time before release. Drag still holds the left button from the moment the finger leaves the
  tap radius until it lifts.
* New side key **Right**: while on, one finger holds the right mouse button for the whole touch (tap = right click,
  drag = right-button drag, for the camera interface). Tap it again for normal left clicks.
* CI now checks on the Windows side (test program under Wine): one left click per tap held ≥ 80 ms at the tapped
  pixel, drag with left held, long press = right click without a left click, right-button drag, a real double click,
  cancel releases, a second finger does not click, no button left held; a polling thread shows the button state as a
  per-frame game sees it.
* No runtime change (r6). 0.4.0 must be uninstalled first (debug key of each build differs).

## 0.4.0 — Start Game: playable game screen with touch and keyboard input (development build)

* Device result of 0.3.8 (owner, Xiaomi 25053PC47G, Android 16, DRM-free 2018 build): DirectDraw pre-check PASS
  (native cnc-ddraw, CreateSurface OK); the real Stronghold Crusader ran from the private copy, showed its loading
  screen and reached the "Enter Your Title" menu (9 Wine processes, ~700 MB). It could not be controlled.
* **Start Game** on the main screen is enabled when the runtime (r6: Xvfb, cnc-ddraw, DirectDraw check), the imported
  game (an allowed executable) and internal storage for the private copy are present. It opens the new game screen.
* Game screen: the same launch path as the device-verified game launch test (private SHA-256-verified copy, Wine
  prefix, Xvfb, cnc-ddraw GDI, `D:\<exe>`), without its diagnostic extras (no relay trace, no snapshots; the DirectDraw
  pre-check runs until it has passed once for this runtime, cnc-ddraw and app version). Full screen, 4:3 kept
  (letterboxed).
* Input: a small X11 client in the app sends XTEST events to Xvfb; Wine passes them to the game as Windows mouse and
  keyboard messages. Tap = left click, long press = right click, drag = left drag, two-finger drag = arrow keys
  (scroll), pinch = wheel (the existing, unit-tested touch mapper with the renderer's letterbox geometry). Side keys:
  Esc, Enter, Space, Keys (soft keyboard; typed text goes to the game), Report, Exit. Hardware keyboards work.
* Session: one game at a time (a second Start Game returns to it); the game keeps running while the screen is paused;
  Exit Game stops Wine and Xvfb; an ended game shows why and offers Start again.
* Not included: sound (Android does not let apps open ALSA devices; Wine needs another audio backend in the runtime).
* No runtime change (r6). 0.3.8 must be uninstalled first (debug key of each build differs).

## 0.3.8 — fix of the DirectDraw pre-check regression of 0.3.7 (development build, not yet a playable game)

* Device result of 0.3.7 (owner, two builds: GOG 2012 and DRM-free 2018): `DirectDraw pre-check FAILED — exit 42`,
  pixels OK, "NO native load of ddraw.dll in the log"; the game was not started.
* Cause (regression of 0.3.7, not the game build): 0.3.7 added `+seh,+relay` to the Wine debug setting shared by the
  pre-check, and ran `reg add RelayInclude` (the relay filter) under that same setting with a 120 s limit. With an
  unfiltered relay trace the pre-check log grows far beyond 2 MB, and the app looked for Wine's `ddraw.dll ... native`
  line only in the last 2 MB. Exit 42 and the colours show the test itself had worked.
* Fix: the pre-check uses the 0.3.6 setting again (`err+all,fixme-all,+loaddll`, device PASS in 0.3.6); reg.exe runs
  without +relay (up to 600 s, exit code checked); the game gets +relay only if the filter was set. The verdict reads
  the whole log and additionally requires the test program's own report (ddraw.dll from the 32-bit system directory,
  SetDisplayMode and CreateSurface(primary) = 0x00000000, frames written). The report lists that evidence.
* No runtime change (r6). Start Game stays disabled. 0.3.7 must be uninstalled first (debug key of each build differs).

## 0.3.7 — fix attempt for the real-game launch failure of 0.3.6 (development build, not yet a playable game)

* Device report of 0.3.6 (owner, Xiaomi 25053PC47G, Android 16): DirectDraw pre-check PASS; the real game exited after
  about 2 s with exit code 0. Wine logged `map_image_into_view failed to set 60000020 protection ... noexec filesystem?`
  for `Stronghold Crusader.exe`, `binkw32.dll` and `mss32.dll`.
* Verified cause of those errors: the game was loaded from Android shared storage (`/storage/emulated/0/...`), which
  does not allow executable mappings. Wine's own test programs, run from internal storage, never show this error.
* Fix: the game launch test now runs the game from a **private copy in the app's internal storage**
  (`files/game-private`), made file by file through a temporary file, each file checked with SHA-256 against the
  original before it is used. The copy is reused on later launches (only new or changed files are copied again; EXE/DLL
  files are re-checked every time). Free space is checked first. Wine's D: points to the private copy. The imported
  game folder is only read and is still compared before and after the launch.
* Diagnostics for the clean exit: a Wine relay trace limited to ExitProcess/TerminateProcess, message boxes,
  window creation, CreateFile, process start and DirectDrawCreate; exception trace (+seh); Box64 crash messages. The
  report now begins with "Why the game ended / what it did" and the last 60 lines of the game's Wine log.
* No runtime change (r6). Start Game stays disabled. 0.3.6 must be uninstalled first (debug key of each build differs).

## 0.3.6 — SHC Port: game launch test (development build, not yet a playable game)

* App "SHC Port", package `io.github.saefalasalynbtel198.shcport`, version 0.3.6, signed with the standard Android
  debug key. 0.3.5 must be uninstalled first (different signing key); then install runtime r6 from its zip and import
  the game folder again (the Wine prefix is created automatically).
* Runtime → **Game launch test**: starts the imported Stronghold Crusader through Box64 → Wine → cnc-ddraw (GDI) →
  X11 → Xvfb → the app's screen, after a DirectDraw pre-check; the game folder is checked before and after. No input
  and no sound yet. Start Game stays disabled until the game is verified on a phone.
* Includes the device-verified display test (step 3.2) and its fixes. No runtime change (r6).

## 0.3.6-dev.1 — BUILD 3 step 3.3: game launch test (development build, not a playable game)

* Runtime → **Game launch test**: starts the imported game through the step 3.2 display path (Box64 → Wine →
  cnc-ddraw with the GDI renderer → X11 → Xvfb → this screen), after a DirectDraw pre-check with the runtime's own
  test program. Shows the game process, whether cnc-ddraw was loaded, picture activity, FPS, CPU/memory; saves
  PNG snapshots of the X screen; Copy report.
* The game files are only read: drive D: is a link in the Wine prefix, cnc-ddraw and its ddraw.ini are placed in the
  prefix. The game folder is recorded before the launch and compared after it.
* No input (step 3.4) and no sound (phase 4) yet. Start Game stays disabled. No runtime change (r6).

## 0.3.5-dev.1 — BUILD 3 step 3.2 fix: Wine prefix in the display test (development build, not a playable game)

* **Device result (owner, 2026-11-21): display test PASSED** on Xiaomi 25053PC47G, Android 16 (Xvfb :37, Wine window, pixel check, ~27 fps, pause/resume; Wine tests 6/6, self-test 4/4).

* Fix for the device failure of 0.3.4-dev.1 (`wine: chdir to .../files/prefix/wine : No such file or directory`):
  Wine creates only the last directory of WINEPREFIX; the display test never created `files/prefix` (the Wine tests
  and the self-test do). The display test now creates and checks it first.
* The display test creates the prefix with the Wine tests' own steps and checks (wineboot --init and wineserver -w
  must exit 0, `system.reg` and `drive_c/windows` must exist), in the runtime directory, and stops Wine again.
  Xvfb starts only after the prefix is ready.
* Report: prefix path, existence, creation result, write test, owner/mode, every Wine command with exit code.
* APK check prints the signing certificate's SHA-256.
* Xvfb changes of 0.3.3/0.3.4 kept. No runtime change (r6). Start Game stays disabled.

## 0.3.4-dev.1 — BUILD 3 step 3.2 fix: Xvfb readiness on stdout (development build, not a playable game)

* Fix for the device failure of 0.3.3-dev.1 (`Cannot write display number to fd 3`): Android's `/system/bin/sh`
  (mksh) closes descriptors above 2 that a script opens with `exec`, so descriptor 3 never reached Xvfb. Xvfb is
  now started directly through the runtime loader (no shell) with `-displayfd 1`: it writes the display number to
  its stdout pipe and closes it; its messages stay on stderr, which goes to the log separately.
* The app accepts only one line of digits that equals the display it started (:37–:40); anything else on stdout is
  reported and Xvfb is stopped. Output after the number is recorded in the report.
* Report: the exact argv of Xvfb, each display tried and why, and whether Xvfb closed stdout after the number.
* Hard-link fix of 0.3.3 kept (no lock file). No runtime change (r6). Start Game stays disabled.

## 0.3.3-dev.1 — BUILD 3 step 3.2 fix: Xvfb lock file on Android (development build, not a playable game)

* Fix for the device failure of 0.3.2-dev.1 (`Linking lock file (./.X37-lock) in place failed: Permission
  denied`): Android's SELinux policy forbids apps to create hard links, and Xvfb's lock file is made with `link()`.
  Xvfb is now started with its documented `-displayfd` option (through `/system/bin/sh`, which only redirects file
  descriptors), which turns off the lock file and reports the display number once Xvfb accepts connections.
* The display is chosen safely without a lock file: a display whose abstract socket answers is skipped; a display
  Xvfb itself refuses as in use moves on to the next (:37–:40); any other Xvfb error is reported, not skipped.
  Lock files left by 0.3.2-dev.1 are removed (they were never valid).
* Display test report: working directory check before Xvfb starts (path, owner, mode, write/delete test, hard-link
  test) and an SELinux/seccomp/crash section from logcat.
* No runtime change (r6). Start Game stays disabled.

## 0.3.2-dev.1 — BUILD 3 step 3.2: in-app display test (development build, not a playable game)

* Runtime → **Display test**: starts the runtime's Xvfb (r6), runs a Windows test program through Box64 + Wine into
  it, and draws Xvfb's real framebuffer on screen (1024×768, letterboxed). Shows Xvfb and Wine status, display and
  Wine frame rates, frame counter, an automatic colour check, CPU and memory, pause/resume behaviour; Copy report.
* Needs runtime r6 (no runtime change). Import, runtime install, self-test and Wine tests unchanged.
* Start Game stays disabled.

## Runtime r6 — BUILD 3 phase 3 step 3.1 (CI-tested, not yet device-tested)

* glibc Android patch: `setuid`/`setgid` to the process's current IDs succeed without the (trapped) syscall;
  `shmget` fails with ENOSYS instead of being trapped. All earlier fixes (including `accept` → `accept4`) unchanged.
* New in the package: `x11/` (Xvfb with three path strings patched, xkbcomp and its wrapper, xkb data, xdpyinfo)
  and `win/shc-gui-smoke.exe`. Mesa/LLVM are not included (GLX is not used).
* Works with app 0.3.1-dev.1 (self-test, Wine tests). The display itself needs the next app build (step 3.2).
* Runtime r5 stays the known-good fallback.

## 0.3.1-dev.1 + runtime r5 — BUILD 3 fix (development build, not a playable game)

* Fix: wineserver was killed by Android's seccomp filter at its first `accept()` (Android allows only
  `accept4` on arm64), so `wineboot --init` failed with `recvmsg: Connection reset by peer`. Runtime r5's glibc
  uses `accept4`. Box64 unchanged.
* Wine tests report more evidence: environment (uid, seccomp, SELinux), a process watcher showing how every
  Wine process ends (`[watch]` lines), the wineserver directory state after a failure, a second attempt with a
  wineserver started by the app, and SELinux/seccomp lines from logcat.
* Self-test: the seccomp probe also checks `accept`/`accept4`; the glibc test also checks `accept`.
* Start Game stays disabled.

## 0.3.0-dev.1 — BUILD 3 phase 1–2 (development build, not a playable game)

* Requires runtime package **r4** (remove r3 first). r4 adds: Wine patched to keep its wineserver directory inside
  the prefix (Android has no `/tmp`), Box64 whose ELF interpreter is set at install time to the packaged patched
  glibc loader (so Wine's child processes also run on it), and two Windows PE smoke programs (32- and 64-bit).
* Runtime screen: *Run Wine tests (BUILD 3)* — create the Wine prefix, check the wineserver directory, run the PE
  smoke programs (file I/O, %TEMP%, child process, exit code 42), then one diagnostic attempt at the game
  executable without a display. Report saved to the app's logs.
* Start Game stays disabled: there is no display path yet (phase 3).

## 0.2.2-dev.1 — BUILD 2 fix 2 (development build, not a playable game)

* Runtime r3 ships glibc 2.41 rebuilt with an Android seccomp patch: unmodified glibc was killed by SIGSYS on
  Android 16 because it calls `set_robust_list` (and `rseq`, `faccessat2`) — the rseq tunable alone was not enough.
* Self-test: new required step "glibc start-up, threads, fork"; Box64 without the tunable is a diagnostic.
* Game import: build fingerprint (version strings, build date, sections, hashes) and *Copy build fingerprint*.

## 0.2.1-dev.1 — BUILD 2 fix (development build, not a playable game)

* Fix: Box64 was killed by Android's seccomp filter (SIGSYS, exit 159) because glibc registers `rseq` at start-up.
  All runtime processes now run with `GLIBC_TUNABLES=glibc.pthread.rseq=0`. Requires runtime package **r2**.
* Self-test: new static seccomp probe and a with/without comparison for Box64; exit codes are decoded
  (e.g. "killed by signal 31 (SIGSYS …)"). Diagnostic steps are labelled and do not stop the test.

## 0.2.0-dev.1 — BUILD 2 (development build, not a playable game)

* **Runtime screen:** install `shc-runtime-*.zip` (Box64 + Wine 11.0 WoW64 + cnc-ddraw + Debian ARM64
  libraries, built by the *Runtime components* workflow) and run a three-step on-device self-test:
  glibc loader → Box64 → Wine. The report is shown, saved to the app's logs and can be copied.
* targetSdk lowered to 28 so the runtime may execute from app storage (sideload only; see ARCHITECTURE.md).
* Game launch still unavailable (display server: BUILD 3).

## 0.1.0-dev.1 — BUILD 1 (development build, not a playable game)

This build installs and runs on Android 8.0+ but **cannot start Stronghold Crusader yet**: the Wine + Box64
runtime is not included.

Included:

* Import of your own game folder through the Android file picker (no permissions), with progress, cancel and
  atomic replacement.
* Game build detection from the executable (hash + PE inspection); HD 1.41 is the supported target; SecuROM
  disc builds are reported as unsupported.
* Asset completeness check (executables, Miles/Bink DLLs, gm/gfx/fx/maps, optional music/speech/videos).
* Save-game export/import.
* Touch-control test surface using the final gesture → mouse/keyboard mapper; adjustable sensitivity.
* Diagnostics screen (ABIs, 32-bit support, GLES version, RAM, storage, last crash report).

Not included: runtime, rendering, audio, gameplay. See KNOWN_ISSUES.md.
