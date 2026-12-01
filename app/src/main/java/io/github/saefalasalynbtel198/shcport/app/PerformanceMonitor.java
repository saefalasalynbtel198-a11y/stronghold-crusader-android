package io.github.saefalasalynbtel198.shcport.app;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import io.github.saefalasalynbtel198.shcport.core.FrameTimeline;
import io.github.saefalasalynbtel198.shcport.core.PerfSnapshot;
import io.github.saefalasalynbtel198.shcport.core.ResourceMath;
import io.github.saefalasalynbtel198.shcport.core.X11DisplayPlan;
import io.github.saefalasalynbtel198.shcport.core.X11FrameMonitor;

/**
 * Collects the Performance overlay's metrics while it is shown (0.7.0). Two daemon threads, both ended by
 * {@link #stop}:
 * <ul>
 * <li>"perf-frames": an X client reading DAMAGE reports ({@link X11FrameMonitor}); it sleeps until the X server
 * draws, so it costs nothing while the game draws nothing;</li>
 * <li>"perf-sampler": once a second reads /proc for the app's processes (CPU, memory), the renderer's and the sound
 * bridge's existing counters, and every 5 s battery and thermal status; then posts one {@link PerfSnapshot}.</li>
 * </ul>
 * No permission is needed; nothing in the game, display, input or sound path is changed or waited on.
 */
final class PerformanceMonitor {
    private static final long PAGE = Math.max(1, Os.sysconf(OsConstants._SC_PAGESIZE));

    private final Context context;
    private final DisplayTestSession session;
    private final FramebufferRenderer.Stats renderStats;
    private final AudioBridge audio;
    private final boolean soundEnabled;
    private final float refreshHz;
    private final String scaling;
    private final Handler ui;
    private final Consumer<PerfSnapshot> sink;
    private volatile boolean stopped;
    private Thread sampler, framesThread;
    private volatile X11FrameMonitor frames;
    private volatile LocalSocket socket;
    private volatile String fpsUnavailable = "connecting";

    PerformanceMonitor(Context context, DisplayTestSession session, FramebufferRenderer.Stats renderStats, AudioBridge audio,
                       boolean soundEnabled, float refreshHz, Handler ui, Consumer<PerfSnapshot> sink) {
        this.context = context.getApplicationContext();
        this.session = session;
        this.renderStats = renderStats;
        this.audio = audio;
        this.soundEnabled = soundEnabled;
        this.refreshHz = refreshHz;
        this.scaling = session.scaling.label;
        this.ui = ui;
        this.sink = sink;
    }

    void start() {
        framesThread = new Thread(this::frameLoop, "perf-frames");
        framesThread.setDaemon(true);
        framesThread.start();
        sampler = new Thread(this::sampleLoop, "perf-sampler");
        sampler.setDaemon(true);
        sampler.setPriority(Thread.MIN_PRIORITY);
        sampler.start();
    }

    /** Ends both threads and the X connection (also safe to call twice or from the UI thread). */
    void stop() {
        stopped = true;
        X11FrameMonitor m = frames;
        if (m != null) m.close();
        LocalSocket s = socket;
        if (s != null) {
            try {
                s.shutdownInput();
            } catch (Exception ignored) {
                // closing anyway
            }
            try {
                s.close();
            } catch (Exception ignored) {
                // closing anyway
            }
        }
        if (sampler != null) sampler.interrupt();
    }

    boolean isStopped() { return stopped; }

    private void frameLoop() {
        int display = session.display();
        if (display < 0) {
            fpsUnavailable = "no display";
            return;
        }
        try {
            LocalSocket s = new LocalSocket();
            socket = s;
            s.connect(new LocalSocketAddress(X11DisplayPlan.abstractSocketName(display), LocalSocketAddress.Namespace.ABSTRACT));
            if (stopped) return;
            X11FrameMonitor m = X11FrameMonitor.connect(s.getInputStream(), s.getOutputStream());
            frames = m;
            fpsUnavailable = null;
            if (stopped) {
                m.close();
                return;
            }
            m.run();
            if (!stopped) fpsUnavailable = m.status;
        } catch (Exception e) {
            fpsUnavailable = e.getMessage() == null ? "not measurable" : e.getMessage();
        } finally {
            LocalSocket s = socket;
            if (s != null) {
                try {
                    s.close();
                } catch (Exception ignored) {
                    // closing anyway
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- sampler

    private final Map<Integer, Long> lastTicks = new HashMap<>();
    private final ResourceMath.MemoryTrend memory = new ResourceMath.MemoryTrend();
    private List<Integer> pids = new ArrayList<>();
    private int winePids = -1;
    private long lastPidScanMs, lastDeviceMs, lastCpuMs;
    private boolean procStatDenied;
    private long[] lastProcStat;
    private int battery = -1;
    private double batteryTemp = Double.NaN;
    private String thermal;
    private boolean throttling;

    private void sampleLoop() {
        while (!stopped) {
            try {
                PerfSnapshot p = sample();
                if (!stopped) ui.post(() -> { if (!stopped) sink.accept(p); });
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                // a /proc entry disappeared mid-read and the like: try again next second
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }

    private PerfSnapshot sample() {
        long now = SystemClock.uptimeMillis();
        PerfSnapshot p = new PerfSnapshot();
        // game frames
        X11FrameMonitor m = frames;
        if (m != null && fpsUnavailable == null) {
            FrameTimeline t = m.timeline();
            long server = t.lastServerMs();
            long since = m.lastEventNanos > 0 ? (System.nanoTime() - m.lastEventNanos) / 1_000_000 : 0;
            p.frames = t.stats(server < 0 ? 0 : server + since);
        } else {
            p.fpsUnavailable = fpsUnavailable;
        }
        p.shownPerSecond = renderStats.newImagesPerSecond;
        p.refreshHz = refreshHz;
        // processes: the app, Xvfb and Wine/Box64 (the list is refreshed every 5 s)
        if (now - lastPidScanMs >= 5000 || pids.isEmpty()) {
            lastPidScanMs = now;
            List<Integer> found = ProcInfo.find("/x11/Xvfb", "/wine/bin/wine", "wineserver", ".exe", "box64");
            winePids = 0;
            for (int pid : found) if (!ProcInfo.cmdline(pid).contains("/x11/Xvfb")) winePids++;
            found.add(android.os.Process.myPid());
            pids = found;
        }
        long elapsed = lastCpuMs == 0 ? 0 : now - lastCpuMs;
        lastCpuMs = now;
        long delta = 0, rss = 0;
        boolean any = false;
        Map<Integer, Long> seen = new HashMap<>();
        for (int pid : pids) {
            long t = ResourceMath.ticksFromStat(read("/proc/" + pid + "/stat"));
            if (t < 0) continue;
            seen.put(pid, t);
            Long before = lastTicks.get(pid);
            if (before != null && t >= before) {
                delta += t - before;
                any = true;
            }
            long r = ResourceMath.rssKiBFromStatm(read("/proc/" + pid + "/statm"), PAGE);
            if (r > 0) rss += r;
        }
        lastTicks.clear();
        lastTicks.putAll(seen);
        if (any && elapsed > 0) p.cpuPercent = ResourceMath.cpuPercentOfDevice(delta, ProcInfo.CLOCK_TICKS, elapsed, ProcInfo.CPUS);
        p.cores = ProcInfo.CPUS;
        p.processes = winePids;
        if (!procStatDenied) {
            String first = firstLine("/proc/stat");
            long[] cur = ResourceMath.parseProcStat(first);
            if (cur == null) procStatDenied = true;           // Android 8+: not readable by apps; never retried
            else {
                p.totalCpuPercent = ResourceMath.totalCpuPercent(lastProcStat, cur);
                lastProcStat = cur;
            }
        }
        if (rss > 0) memory.add(now, rss);
        p.ramKiB = memory.currentKiB();
        p.peakKiB = memory.peakKiB();
        p.trendMbPerMin = memory.trendMbPerMinute();
        // display
        p.xScreen = session.screenW > 0 ? session.screenW + "x" + session.screenH : null;
        p.gameResolution = null;           // chosen in the game's options; not visible to the app
        p.scaling = scaling;
        String err = renderStats.error;
        p.pipeline = err != null ? "error: " + err
                : renderStats.format.isEmpty() ? "waiting for the framebuffer"
                : "framebuffer mapped, " + (renderStats.framesSinceResume > 0 ? "drawing" : "not drawing (paused)");
        // sound (read-only counters of the existing bridge)
        if (!soundEnabled || audio == null) p.audio = "off";
        else {
            int[] a = new int[3];
            p.audio = audio.overlayState(a);
            p.audioStreams = a[0];
            p.audioBufferMs = a[1];
            p.audioUnderruns = a[2];
        }
        // device, every 5 s
        if (now - lastDeviceMs >= 5000 || lastDeviceMs == 0) {
            lastDeviceMs = now;
            readDevice();
        }
        p.batteryPercent = battery;
        p.batteryTempC = batteryTemp;
        p.thermal = thermal;
        p.throttling = throttling;
        return p;
    }

    private void readDevice() {
        try {
            Intent b = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));   // sticky: no receiver kept
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                battery = level >= 0 && scale > 0 ? level * 100 / scale : -1;
                int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
                batteryTemp = t == Integer.MIN_VALUE ? Double.NaN : t / 10.0;
            }
        } catch (Exception ignored) {
            battery = -1;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                int st = pm.getCurrentThermalStatus();
                thermal = thermalName(st);
                throttling = st >= PowerManager.THERMAL_STATUS_MODERATE;
            }
        }
    }

    static String thermalName(int st) {
        switch (st) {
            case 0: return "none";
            case 1: return "light";
            case 2: return "moderate";
            case 3: return "severe";
            case 4: return "critical";
            case 5: return "emergency";
            case 6: return "shutdown";
            default: return null;
        }
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.US_ASCII);
        } catch (Exception e) {
            return null;
        }
    }

    private static String firstLine(String path) {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(path))) {
            return r.readLine();
        } catch (Exception e) {
            return null;
        }
    }
}
