# Final engineering audit and performance work — 0.9.3 release candidate

Date: 2026-12-05. Branch `perf/0.9.3-engineering` from `a26c753` (= 0.9.2 code commit `ae1f773` + its report;
`git diff ae1f773 a26c753` touches docs only). Nothing merged, nothing released, no other branch changed.

Labels: **confirmed defect**, **potential defect**, **verified optimization** (measured), **experimental
optimization** (off by default until measured on the phone), **unverified hypothesis**, **known limitation**,
**non-critical warning**. "Phone" = the owner's Xiaomi 25053PC47G, Android 16; CI qemu = arm64 code emulated on an
x86 runner; emulator = x86_64 Android 11. Only the owner's phone readings are phone results.

## 1. History and verified baseline

| | |
|---|---|
| Baseline | 0.9.2 (27), code `ae1f773`, branch `audit/0.9.1-full-audit`, CI run 47267784380 (head SHA = `ae1f773`, all jobs green), APK `SHC-Port-0.9.2.apk` SHA-256 `d8c92d28…e9e2` (artifact still downloadable) |
| Runtime r6 pin | `app/embedded-runtime.properties` sha256 `da15d44c…dc56a`, 187,244,579 bytes; the same value is printed by the APK check of every build |
| Earlier versions kept | 0.9.1 `96a793a`, 0.9.0 `2aa149a`, 0.8.0 `8199cbd`, 0.7.0 `9a5273b`, 0.6.1 `768cfe9`, 0.6.0 `82b0adf`, 0.5.1 `6e1ef56`, 0.4.1 `890ef28` |
| Repository | 14 branches, no tags, no releases, PRs #1–#8 open (untouched), `main` = `81d0130` |

The development history (BUILD 1 → runtime r6 → first playable 0.4.1 → sound → display → overlay → built-in runtime
→ performance audit → 0.9.2 audit fixes) and the reasons for each decision are in docs/EXECUTION_TRACKER.md and
docs/AUDIT_0.9.2.md; not repeated here.

## 2. Architecture (as it is, and where time goes)

```
Stronghold Crusader (x86 PE) ─ Box64 0.3.8 dynarec ─ Wine 11.0 (WoW64)
  └ cnc-ddraw 7.0.0.0 (renderer=gdi, maxfps=60, singlecpu=true) → Wine GDI → winex11 XPutImage
      → Xvfb (screen in a file, private storage) ─ DAMAGE reports ─┐
  app: mmap of that file → GLES2 texture upload → screen (60 Hz)   │
  app: X frame monitor (Game FPS) ◄────────────────────────────────┘
  sound: winealsa → ALSA plugin → socket → AudioTrack (160 ms)
  touch: TouchMouseMapper → XTEST → Wine
```

Per game frame the picture is converted and copied at least four times on the CPU (game surface → cnc-ddraw/Wine
GDI conversion to 32-bit → X request through a socket → Xvfb's framebuffer → texture upload). Android offers no
SysV shared memory (no MIT-SHM) and Xvfb no GPU, so the GDI-through-Xvfb design has a ceiling: every frame costs
these copies and every step waits for the previous one. A different display path (e.g. a GPU-backed X server or
a custom Wine display driver) would need runtime changes and is outside this candidate.

## 3–6. Audit results, root causes

The 0.9.2 audit (docs/AUDIT_0.9.2.md) fixed six defects (save export/import locations, saves kept in the private
copy, translation cache completeness check, held keys released on pause, runtime screen guarded while playing,
session log pruning). This pass re-read the display, overlay, input and sound paths for performance and found:

| # | Finding | Label | Severity | Result |
|---|---|---|---|---|
| A | The renderer reads Xvfb's framebuffer at screen refresh whenever a 128×96 sample changed; when that read overlaps Xvfb writing the next picture, the phone shows half old, half new (tearing), and "Shown" counts such reads as extra images | confirmed defect (mechanism; measured in CI, see 10) | medium (visual quality) | experimental fix: tear-free presentation |
| B | The overlay collected every detailed reading each second even in compact mode, and listed every game process's threads (/proc/pid/task) each second | confirmed (code) | low (overhead 59–79 ms CPU/s measured on the phone in detailed mode) | fixed |
| C | Overlay showed no app-only CPU and no 0.1 % low | improvement | low | added |
| D | Main-thread work per game second: a 64×48 picture sample every 2 s, the Wine log tail until cnc-ddraw is seen, a process scan every 5 s | non-critical warning | low | unchanged (small; no evidence it delays touches) |
| E | Every CI build is signed with a new random debug key: no in-place update | known limitation (owner's signing rule) | high impact on data | documented (25) |
| F | Occasional minor audio stutter | unverified hypothesis | low | unchanged (15) |

Root cause A: Xvfb has no frame lock; the app could not know when a picture is complete. Xvfb does send an X
DAMAGE report after it has written a drawing request's pixels, and the app already listens to these for Game FPS.

## 7–9. Changes made (each in its own commit)

| Commit | Change | Label |
|---|---|---|
| `de610ed` | Core: FrameCapture (3 buffers), FrameSyncCapture (copy after a finished frame + 3 ms without reports), TearDetector; X frame monitor gets a per-report hook. CI step 4f measures tearing of the current reads vs the new copies side by side | measurement + core |
| `1c29084` | Settings → Performance experiments → **Tear-free presentation** (off by default, one experiment at a time): the renderer draws only those whole-frame copies; 250 ms refresh from the mapping stays (no freeze); switch off or controller failure = exactly the old path | experimental optimization |
| `8835bae` | Overlay: compact mode skips detailed-only readings (threads every 5 s for the one-core warning, no Xvfb counters/clocks/scheduling); thread lists cached 5 s; detailed shows app CPU and 0.1 % low (≥ 1000 intervals); both in the benchmark log | optimization (CPU cost of the overlay; measurable on the phone with "Overlay cost") |
| `33fc601` | 0.9.3 (28) | — |

Unchanged on purpose: runtime r6 (byte-identical payload), Box64/Wine environment and ddraw.ini (unit tests prove
that with every experiment off the launch is the same as 0.9.2), touch mapping, sound, display settings, defaults.

## 10. Measurements (before/after)

**Tearing — CI qemu, run [47453294466](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/47453294466), step 4f.**
The counter program ran through Wine/Xvfb; for 20 s two readers worked on the same live framebuffer at the same
time, each copy judged by TearDetector:

| Reader | Copies | Whole | Torn | Torn % |
|---|---|---|---|---|
| A: screen-refresh read when the sample grid changed (= renderer up to 0.9.2, still the default) | 577 | 525 | 52 | **9.0 %** |
| B: copy after the DAMAGE report + 3 ms quiet (= tear-free presentation) | 495 | 495 | 0 | **0.0 %** |

495 game frames were delivered in the same 20 s, so B kept up with every frame (545 copies, 0 forced). Under qemu
Xvfb's writes are slower than on the phone, so the phone's torn share for A will differ (likely lower); B's
mechanism (copy only after the X server reported the frame) is the same there. Verified in CI; on the phone it is
an experimental optimization until measured.

**Box64 translation cache, cold vs warm start — CI qemu, three runs (time from launch to the first correct game
picture, same 1024×768 no-pre-check configuration):**

| Run | Cache warm (2nd run) | Cache cold (1st run) | Other cases, no cache |
|---|---|---|---|
| 47250849872 (0.9.1) | 21 s | 27 s | 27–36 s |
| 47267784380 (0.9.2) | 21 s | 33 s | 27–30 s |
| 47453294466 (0.9.3) | 27 s | 30 s | 42 s |

Warm starts were 6–15 s faster in all three runs. qemu exaggerates translation cost, so the phone gain will be
smaller; the cache stays an experiment until measured there.

**Overlay overhead.** Detailed mode collects the same readings as before (cost was 59–79 ms CPU/s on the phone);
compact mode now skips the detailed-only readings. The "Overlay cost" line shows the reduction on the phone; not
measured yet.

Phone (owner, 0.9.0 baseline, detailed overlay, 54–60 s windows, experiments off): avg 52.7–53.6 fps, median
54.0–54.5, min 27–32, frame time mean 18.7–19.0 ms, p95 25–26, p99 30–38, max 434; 12–17 hitches over 50 ms and 6
over 100 ms per minute; 1 % low 12.2–12.6; busiest game threads 48–54 % and 29–37 % of one core; big cores at
787–1,228 of 2,803–3,206 MHz in two readings, 2,208 MHz in the reading at 60 fps; Xvfb storage writes 0; RAM steady;
overlay cost 59–79 ms CPU/s. **No 0.9.1–0.9.3 phone measurement exists yet.**

## 11. Tested and rejected / not done

| Candidate | Decision |
|---|---|
| `singlecpu=false` as default | the phone does not pin the game (allowed 0-7); stays an experiment |
| Box64 CALLRET / BIGBLOCK 3 as default | no phone measurement; stay experiments |
| Box64 SAFEFLAGS=0, DIRTY, STRONGMEM changes | crash risk; excluded |
| Bigger audio buffer | adds latency; Android side never underran |
| 16-bit X screen | halves bytes per frame but changes the display path and colour handling; needs a phone-tested design; not in this candidate |
| Non-debuggable build (faster app-side Java) | breaks the CI emulator test (run-as, test hook) and the adb backup route; benefit limited to the app process |
| Lower resolution | costs picture quality; already a user setting |
| Re-hashing executables only when changed (1.2 s per launch) | the per-launch check is a deliberate safety measure since 0.3.7 |

## 12. FPS and frame time

The phone readings show a typical frame of ~18.7 ms (not 16.7), with 5 % of frames at 25 ms or more and ~6 stalls
over 100 ms per minute. No game thread is saturated (≤ 54 % of a core) while the big cores run far below their
maximum clock: the frame chain is latency-bound, and the performance hint experiment (0.9.1) is the change aimed at
that; it is still unmeasured on the phone. The tear-free presentation does not make the game faster; it makes each
shown picture whole, and "Shown" then equals finished frames.

## 13. CPU and memory

Phone: game+app ≈ 25–29 % of 8 cores; RAM ≈ 1 GB steady (−9 to −29 MB/min), no leak. App-side Java runs in a
debuggable build. Tear-free presentation adds three frame copies (3 MB each at 1024×768, 9 MB) only while it is on.

## 14. Rendering and display

Upload per frame 0.4–0.5 ms on the phone. Stretch to Full Screen, preserve, fill and the touch transform share one
ViewportTransform and are unchanged. Tearing: see A and 10.

## 15. Audio

AudioTrack 160 ms, 0 underruns in every phone reading; gain applied in the pump; pause/resume pauses the tracks and
the game's writes block. The occasional stutter most likely happens in Wine's mixer during the game's own stalls
(unverified); the hitch log (0.9.1) records underruns per hitch to confirm or refute it. No change (no evidence that
any app-side change would help without adding latency).

## 16. Touch

TouchMouseMapper and the input thread are unchanged; held keys are released on pause (0.9.2). Touch events are
handled on the main thread, which does only small periodic work (D).

## 17. Security and data integrity

As in docs/AUDIT_0.9.2.md (no permissions, validated paths everywhere, no secrets, saves protected). New code:
FrameCapture buffers are private memory; FrameSyncController only reads the framebuffer file; the overlay change
reads fewer /proc files. Debug-signed builds are debuggable (non-critical warning).

## 18–20. Test results

After the last code change (run 47453294466, head `33fc601`):

| Test | Where | Result |
|---|---|---|
| Unit tests: 235 (+6: frame copies incl. concurrency stress, copy timing, tear detection, 0.1 % low, experiment isolation) | CI and local JDK 17 | PASS |
| Android lint (abort on error) | CI | PASS |
| APK verification (package, version 0.9.3/28, minSdk 26/targetSdk 28, launcher, signer, runtime payload = pin) | CI | PASS |
| qemu suite: runtime preparation, Xvfb, prefix, pixels, frame counting, **tearing (new)**, input (taps, drags, keys), sound (incl. pause/resume), stand-in game via cnc-ddraw, resolutions/scaling, experiments, translation cache written/loaded/validated | CI qemu | **74/74 PASS** |
| Emulator: install, first launch, built-in runtime prepare/reuse/recover/repair, user data kept, overlay never takes touches | CI emulator (x86_64 API 30) | PASS |
| runtime-components workflow | — | not run (permission refused on 2026-12-04; runtime unchanged) |
| Phone | owner | **not tested yet** (0.9.0 was the last phone-tested version) |

## 21–22. Limitations and known issues

Updates need an uninstall (new key per build); tear-free presentation and the performance hint are unmeasured on
the phone; the GDI-through-Xvfb pipeline has a structural ceiling (2); occasional stalls (game logic/translation
under emulation) remain; translation cache helps only from the second session; long-run (hours) stability not
tested on the phone; runtime-components workflow was not run (refused by this session's permission policy on
2026-12-04; runtime unchanged).

## 23. Final regression

See 18–20: all automated checks after the last code change.

## 24. Final APK

| | |
|---|---|
| File | `SHC-Port-0.9.3.apk`, 187,955,573 bytes, version 0.9.3 (versionCode 28), package `io.github.saefalasalynbtel198.shcport` |
| SHA-256 | `0963ae8e8981c5ae1a669a5671005d6e34c7c19242f8222fd999afae78848332` |
| Source | branch `perf/0.9.3-engineering`, code commit `33fc601`; run 47453294466, all jobs green |
| Download | https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/47453294466/artifacts/15903057228 (GitHub sign-in; expires 2027-01-04) |
| Contents | minSdk 26 / targetSdk 28, no app native ABIs (runtime is a stored asset), runtime payload `da15d44c…` = pin, no permissions, signer Android Debug `9ccc9e7e…` |

## 25. Installation compatibility

Every CI build gets a new random debug key (0.9.2 `3bf1e6eb…`, 0.9.3 `9ccc9e7e…`). Android refuses to install it over
an installed SHC Port, and the old key no longer exists, so an in-place update is impossible without a permanent
signing key, which the owner's rules exclude (no secrets, no private keys in the repository). Uninstalling deletes
the imported game copy, runtime, Wine prefix (with saves), settings and cache; the folder the game was imported
from is not touched.

Backup and restore (with 0.9.2 installed): Main screen → **Export saves** (0.9.2 finds the game's real save folders)
to a folder of your choice → uninstall → install 0.9.3 → import the game → start it and save once → **Import saves**.
With 0.9.0/0.9.1 installed, Export cannot find the saves (0.9.2 defect 1): see docs/AUDIT_0.9.2.md section 17.

## 26. Release readiness

0.9.3 is a release candidate pending phone verification: all automated checks pass, runtime r6 and every working
feature are kept, the new display path is opt-in and falls back to the old one. It must not be called stable until
the owner has run the phone checks in docs/RELEASE_NOTES.md (0.9.3).
