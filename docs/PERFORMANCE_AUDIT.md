# Performance audit (0.9.0, branch feature/perf-audit)

Status: **instrumentation and experiments built and CI-tested; no optimisation has been measured on the phone yet.**
Nothing in this file is an estimate presented as a result. Every number is either the owner's overlay reading
(marked "owner") or a CI measurement (marked with the run).

## 1. Starting point (owner, 0.7.0/0.8.0 overlay, Xiaomi 25053PC47G, Android 16)

| Metric | Reading |
|---|---|
| Game FPS (now) | 48–51 |
| Average / Min (60 s window) | 44.9–45.2 / 26–28 |
| Frame time | 19.1–20.6 ms |
| 1 % low | 5.5–6.2 |
| Shown on phone | 51–54 images/s, screen 60 Hz |
| CPU (game + app) | 26–27 % of 8 cores, 9 Wine processes |
| RAM | 1019–1031 MB, trend +212–220 MB/min |
| Sound | OK, 0 underruns, 160 ms buffer |
| Battery / thermal | 43 %, 35.3 °C, thermal none |

Measured over 17–21 s after the overlay was shown, so the 60 s statistics were still filling.

## 2. Pipeline and where time can go

```
game (32-bit x86, Box64 dynarec)
  → cnc-ddraw 7.0.0.0   renderer=gdi, maxfps=60, vsync=false, singlecpu=true
  → Wine 11.0 GDI → winex11 PutImage
  → Xvfb (-fbdir: screen kept as an XWD file in the app's private storage)
  → app mmap of that file → GLES2 texture upload when the picture changed, on Choreographer vsync
  → screen (60 Hz)
```

| Stage | Possible cost | How 0.9.0 measures it |
|---|---|---|
| Game logic + Box64 translation | CPU-bound on one thread; translation spikes when new code runs | per-thread CPU %, the core each thread runs on, hitches > 50/100 ms |
| cnc-ddraw | frame limiter (`maxfps=60`) and `singlecpu=true` | experiments NO_LIMITER, ALL_CORES |
| Wine GDI / PutImage | copy of each frame into Xvfb | top threads (Xvfb CPU %) |
| Xvfb framebuffer file | page-cache writes, writeback stalls | Xvfb write KiB/s, major faults/s, Dirty/Writeback |
| App upload | texture upload per new picture | upload ms (mean) |
| Overlay | its own sampling | overlay CPU ms per second |

## 3. Findings from analysis (not yet device-verified)

### 3.1 The game is probably held on one CPU core — main hypothesis

cnc-ddraw `singlecpu=true` (the setting used since 0.4.1) calls `SetProcessAffinityMask(1)`. Wine passes this to
the kernel (`sched_setaffinity`), so every game thread is allowed only CPU 0. On the Xiaomi's big.LITTLE SoC, CPU 0
is normally a little (efficiency) core. This matches the overlay: 26–27 % of 8 cores is about two cores' worth of
work spread over game, Wine helpers, Xvfb and the app, while the game itself cannot use more than one, probably slow,
core.

0.9.0 shows this directly: detailed overlay line "Game CPUs allowed" (from `/proc/<pid>/task/<tid>/status`
`Cpus_allowed_list`), "(PINNED TO ONE CORE)" when only one is allowed, the busiest threads with the core they last
ran on, and the current clock of each CPU cluster.

`singlecpu=true` exists because some old games misbehave when their threads run truly in parallel. Whether
Stronghold Crusader is one of them is unknown, so the default is **not** changed; experiment ALL_CORES tests it.

### 3.2 Why "Shown" can exceed Game FPS

The app reads the Xvfb framebuffer file without any lock against Xvfb writing it. When a read lands in the middle of
a PutImage, the app sees a half-old/half-new picture, counts it as a new image, and sees the finished picture again
on the next vsync. One game frame can therefore be "shown" twice, and the shown picture can briefly tear. Shown >
Game FPS is an artefact of this, not extra frames from the game. It is not fixed in 0.9.0 (a fix touches the display
path and needs its own device test); the overlay now reports the upload time so its effect can be judged.

### 3.3 Low 1 % low

The calculation is correct (mean FPS of the slowest 1 % of frame intervals), but over 17–21 s there are only about
8 such intervals, so two or three long stalls dominate it. Min 26–28 FPS on a whole second means there were real
stalls of roughly 150–200 ms. 0.9.0 adds frame-time p95/p99/max and counts of hitches over 50 ms and over 100 ms
(last 60 s), which separate "a few long stalls" from "generally uneven". Candidate causes: Box64 translating new
code, framebuffer writeback, the single pinned core being shared with other work.

### 3.4 RAM trend

+212–220 MB/min measured in the first 20 s after start is mostly loading. Whether there is a real leak needs the
trend after 10+ minutes; the benchmark log records RAM every minute.

### 3.5 Overlay accuracy and cost

Game FPS comes from X DAMAGE reports of the X screen; CI agreement with a test program's own frame counter was
519/519, 526/526 and 518/518 frames (0.7.0). The overlay now measures its own CPU time (its two threads' ticks) and
shows it as "Overlay cost x ms CPU/s", so its overhead is visible instead of assumed.

## 4. What 0.9.0 adds

* Detailed overlay: frame time mean/p95/p99/max; average, median and minimum FPS with sample length; hitches over
  50 ms and 100 ms; busiest threads with CPU % and core; the game's allowed CPUs; cluster clocks; Xvfb storage
  writes, major faults, Dirty/Writeback; upload ms; overlay cost; active experiments. Compact mode warns
  "Game on 1 core".
* Settings → Performance experiments (all **off** by default; with all off the launch is byte-identical to 0.8.0):

  | Switch | Exactly one change | Risk |
  |---|---|---|
  | Use all CPU cores | cnc-ddraw `singlecpu=false` | possible game instability if it relies on one core |
  | Box64 CALLRET | `BOX64_DYNAREC_CALLRET=1` (documented Box64 option) | rare crashes in code that manipulates return addresses |
  | Box64 BIGBLOCK 3 | `BOX64_DYNAREC_BIGBLOCK=3` (documented Box64 option) | longer translation pauses |
  | No frame limiter | cnc-ddraw `maxfps=0` | uneven pacing, more heat; diagnostic only |

  "All experiments off" resets them. Runtime r6 files, Box64, Wine, glibc and cnc-ddraw binaries are unchanged; the
  switches only change the per-launch ddraw.ini values and environment variables that the app already writes.
* Benchmark log (Settings → Performance, off by default): one CSV line per minute after the first 50 s, to
  `logs/benchmark.csv` in the app's storage: time, app version, experiments, X screen, scaling, minutes since start,
  avg/median/min/1 % low FPS, frame time mean/p95/p99/max, hitches, shown, CPU, busiest thread and its core, game's
  allowed CPUs, RAM, battery temperature, thermal status, sound, underruns, overlay cost. Report → Copy includes the
  last 30 lines.

## 5. CI evidence (qemu-aarch64 runner; not a phone)

Run [47229197618](https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android/actions/runs/47229197618)
(attempt 1), qemu step 4d, test program drawing through cnc-ddraw → Wine → Xvfb, 20 s each, runner with 4 CPUs.
"Allowed CPUs" is read from `Cpus_allowed_list` of every thread of the processes whose command line contains the
test program (`DisplayCli gameAffinity`), i.e. the same reading the overlay does on the phone.

| Case (1024×768 unless stated) | ini / environment | Threads by allowed CPUs | Frames counted (DAMAGE) | Result |
|---|---|---|---|---|
| Baseline (1280×960, 1600×720, stretch cases) | `singlecpu=true maxfps=60` | **2 threads only CPU 0**, 3 threads 0-3 | 16.5–17.1 fps | PASS |
| Use all CPU cores | `singlecpu=false maxfps=60` | **all 5 threads 0-3** | 17.1 fps | PASS |
| Box64 CALLRET | `singlecpu=true`, `BOX64_DYNAREC_CALLRET=1` | 2 only CPU 0, 3 0-3 | 17.3 fps | PASS |
| Box64 BIGBLOCK 3 | `singlecpu=true`, `BOX64_DYNAREC_BIGBLOCK=3` | 2 only CPU 0, 3 0-3 | 17.4 fps | PASS |
| No frame limiter | `singlecpu=true maxfps=0` | 2 only CPU 0, 3 0-3 | 17.4 fps | PASS |

What this shows:

* `singlecpu=true` really pins game threads to CPU 0 through Box64 + Wine on arm64, and `singlecpu=false` removes the
  pin. This confirms the mechanism of hypothesis 3.1. Whether the phone's CPU 0 is a slow core, and whether the game
  gets faster without the pin, is only answerable on the phone (overlay "Game CPUs allowed", "Core MHz", threads).
* Every experiment starts cnc-ddraw and the test program, draws the right picture in the right shape and keeps touch
  mapping correct (same checks as the baseline cases).
* The FPS differences (16.5–17.4) are within run-to-run noise of an emulated CPU and are **not** a performance result.

Regression: all baseline cases of the existing suite passed except `640x480-game-1024x768` in attempt 1: the test
program never drew (Wine logged display-device cache errors, the check waited 1,527 s). This case passed in every
earlier run (24–36 s), its ini is byte-identical to 0.8.0 (unit test), and the new code runs only after that check,
so it is treated as an intermittent qemu/Wine timing fault. Re-run (attempt 2): **all 68 qemu checks PASS**, the
640x480 case included, and the affinity readings were identical in every case (baseline 2 threads only CPU 0,
all-cores all 5 threads 0-3).

Build job: 204 unit tests, lint, APK checks (runtime payload in the APK identical to the pin). Emulator (x86_64,
API 30): first launch, reuse, recovery and repair of the built-in runtime, user data unchanged — PASS.

CI runs on a 4-core x86 runner emulating arm64 with qemu; its FPS says nothing about the phone's FPS. It shows that
each experiment launches cnc-ddraw and the test program correctly and that the affinity reading works.

## 6. Benchmark protocol for the phone

1. Install 0.9.0 (see the release notes for the one-time uninstall). Settings: overlay **detailed**, benchmark log
   **on**, all experiments **off**.
2. Same scene every time: e.g. a saved game loaded at the same castle view, no scrolling for the measured period
   (or the same short scroll pattern). Same X screen size and scaling, brightness, battery saver off.
3. Cold run: start the game from a cool phone (battery under 35 °C), play the scene for 5 minutes.
4. Sustained run: continue to 15 minutes; the log lines after minute 10 are the sustained figures.
5. Three runs per configuration, with the phone cooled back to a similar battery temperature in between.
6. Then one experiment at a time (only that switch on), same steps. Suggested order: Use all CPU cores, then
   CALLRET, then BIGBLOCK 3. "No frame limiter" only as a diagnostic run.
7. Report → Copy after each configuration (includes the last 30 benchmark lines) and send it.

A change becomes a default only if it improves the median of three runs (average and 1 % low / hitches) without new
crashes, sound underruns, visual faults or touch problems.

## 7. Results table (phone) — to be filled only with measured values

| Configuration | Run | Avg FPS | Median | Min | 1 % low | p99 ms | Hitches >100 ms / min | CPU % | Busiest thread core | RAM after 15 min | Battery °C |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Baseline (0.9.0, all off) | 1–3 | pending | | | | | | | | | |
| Use all CPU cores | 1–3 | pending | | | | | | | | | |
| Box64 CALLRET | 1–3 | pending | | | | | | | | | |
| Box64 BIGBLOCK 3 | 1–3 | pending | | | | | | | | | |

## 8. Remaining limitations

* No optimisation is verified on the phone; defaults are unchanged from 0.8.0.
* The framebuffer read is unsynchronised (tearing, Shown > Game FPS); a synchronised path (e.g. MIT-SHM or a
  frame-complete signal) is a separate change.
* GDI rendering through Xvfb means at least two full-frame copies per frame on the CPU; a GPU path would need a
  different display server and is outside this audit (runtime r6 must not change).
* Per-core clocks are read from cpufreq; some devices hide them (shown as N/A).
* Each CI build has a new debug key: updating in place is impossible; uninstall first (deletes the imported game,
  which must be imported again).
