# Game Performance Overlay (0.7.0)

Status: implemented and CI-tested (APK `SHC-Port-0.7.0.apk`, SHA-256
`c46b722a299937e23d4a9e23f97288038b91e07e31e8286b3ab56f2bc8512b99`, run 46759405932). **Not verified on the phone yet.** Recovery points: 0.6.1 (`768cfe9`, CI only),
0.6.0 (`82b0adf`, resolution verified on the phone), 0.5.1 (`6e1ef56`, sound verified on the phone).

## Settings → Game Performance Overlay

| Option | Default |
|---|---|
| Show the overlay while playing | **off** (never forced on) |
| Detailed (all metrics) / compact | compact |
| FPS graph (last 60 s, one bar per second, 30 fps line) | off |
| Position: top left / top right / bottom left / bottom right of the game area | top right |
| Background opacity | 65 % |
| Reset overlay settings | |

* Saved at once (SharedPreferences `overlay`); the game screen applies changes when it is shown again (coming back
  from Settings) — no app restart.
* In the game: **long-press Report** to hide or show the overlay for this game (Settings keep it enabled).
* Shown only while: enabled, not hidden, the game screen is in front and the game session is running. Disappears
  (and all monitoring stops) on exit, restart, a failed or ended game, Home/app switch, or when turned off.

## How game FPS is measured

```
game → cnc-ddraw → Wine (GDI → X11 PutImage) → Xvfb X screen  ← measured here (X DAMAGE)
                                                → framebuffer file → app (GLES upload when changed) → phone screen
```

* The app opens a second, **read-only** X connection (same socket as input, separate client) and asks the X server's
  DAMAGE extension for every rectangle drawn on the root window (`DamageCreate`, level RawRectangles). It sends nothing
  else; the input client and the game are not touched or delayed.
* `FrameTimeline` turns reports into frames: rectangles < 1 % of the screen (cursor, small widgets) are ignored;
  larger ones add up and 40 % of the screen within 250 ms is one frame; further pieces of the same image (within
  4 ms, not more than one screen together) are merged. Times are the X server's millisecond timestamps.
* So **Game FPS = new full images the game (through cnc-ddraw and Wine) delivers to the display**. A game that redraws
  an identical image still counts (it delivered a frame); frames Wine never delivers are not counted.
* Shown separately and labelled differently, never as game FPS:
  * **Shown**: new images the app actually drew on the phone per second (picture changed between two screen
    refreshes; at most the refresh rate; may miss game frames that come faster).
  * **Screen**: the phone's display refresh rate (`Display.getRefreshRate`).
* Statistics: FPS = frames in the last second; frame time = mean interval of the last second's frames; Avg / Min =
  over the whole seconds of the last 60 s; 1 % low = 1000 / mean of the slowest 1 % frame intervals of the last 60 s
  (needs ≥ 100 intervals, else N/A). Before the first frame everything is N/A (not 0).

**Accuracy (CI, qemu, runtime r6 + Wine + Xvfb).** Build run 46759405932 (the 0.7.0 APK): 526 counted vs. 526
numbered frames (26.3 fps); cnc-ddraw path 17.5 vs 17.4, 17.4 vs 17.3, 17.6 vs 17.5 fps. Its first qemu attempt
failed one unrelated pre-existing check (the DirectDraw pre-check at 1600×720 saw no picture within its 10 s under
qemu, while all FPS checks passed); the re-run of that job passed completely. Earlier run 46755172145:
* GDI test program that draws its frame number into each image: overlay counted **519 frames in 20 s; the program's
  own counter advanced 519** (25.95 fps).
* DirectDraw program through cnc-ddraw (as the game): overlay 18.1 fps vs. the program's own 18.0 surface writes/s
  (640×480 screen); 17.3 vs. 17.2 (1024×768, Stretch). Other screen sizes 16.2–16.4 fps.

## Other metrics

| Metric | Source | Notes |
|---|---|---|
| CPU (game + app) | `/proc/<pid>/stat` utime+stime of the app, Xvfb and every Wine/Box64 process, per second | % of **all** cores (100 % = every core busy); "N Wine proc" = Wine/Box64 processes |
| Total device CPU | `/proc/stat` | Android 8+ does not let apps read it → **N/A** (tried once, never retried) |
| RAM | `/proc/<pid>/statm` resident pages of the same processes | now, peak of this overlay session, trend over 30 s (MB/min) |
| X screen | session | the virtual display (Xvfb) size |
| Game resolution | — | **N/A**: chosen in the game's options; cnc-ddraw does not expose it |
| Scaling | session | Stretch / Preserve / Fill / Auto |
| Pipeline | renderer | framebuffer mapped and drawing / paused / error |
| Audio | existing sound bridge counters (read-only) | OK / muted / off / waiting / error; streams, AudioTrack buffer ms, underruns |
| Battery, battery temperature | sticky `ACTION_BATTERY_CHANGED` (no permission, no receiver kept) | battery temperature is **not** CPU temperature |
| Thermal status, throttling | `PowerManager.getCurrentThermalStatus` (Android 10+) | "THROTTLING" at moderate or worse |
| CPU/SoC temperature | — | not available to apps without special permission → not shown |

## Cost and safety

* Threads: `perf-frames` (blocks reading the X socket; wakes only when the X server draws) and `perf-sampler` (once
  a second, minimum priority: a few small `/proc` reads; process list every 5 s; battery/thermal every 5 s).
* No extra drawing loop: one TextView update per second (+ graph redraw when enabled).
* The panel's `dispatchTouchEvent` returns false: it never takes a touch; the game surface below gets every touch
  with unchanged coordinates (CI emulator: taps, a long press and a drag started on the panel reached the game surface).
* Stop closes the X connection (shutdownInput unblocks the reader) and ends both threads; restart creates new ones.
* Changed for this: two read-only counters (`FramebufferRenderer.Stats.newImagesPerSecond`,
  `AudioBridge.overlayState`/`AudioTrackSink.overlayStats`). Runtime r6, Wine/Box64 settings, display and sound
  paths, touch mapping and timing, scaling, game files: unchanged.

## Device test checklist (owner)

1. Install 0.7.0 (uninstall 0.6.x first; re-install runtime r6, re-import the game).
2. Default: no overlay anywhere. Play briefly: controls and sound as before.
3. Settings → Game Performance Overlay → Show: Start Game. Panel top right of the game area; FPS shows a number once
   the game draws (menus may be low or 0 when the image does not change).
4. Tap, long press, drag-select, two-finger scroll and pinch **on top of the panel**: they act on the game below.
5. Long-press Report: panel hides; again: shows.
6. Settings: Detailed, graph, each corner, opacity; back to the game: applied.
7. Home and back: panel returns; Exit: panel gone.
8. Compare with the in-game feel: if FPS looks wrong, send the Report and a screenshot of the Detailed panel.
