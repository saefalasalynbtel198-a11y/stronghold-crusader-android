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
    // 0.9.0
    private final String experiments;
    private final File benchmarkFile;     // null = benchmark log off
    private volatile int framesTid = -1;
    // 0.9.1: states of the optional experiments (shown and logged; null = not running), hitch log
    volatile java.util.function.Supplier<String> hintStatus, cacheStatus;
    /**
     * 0.9.3: overlay in detailed mode. In compact mode (and no benchmark log) the detailed-only readings are skipped:
     * per-thread CPU every 5 s instead of every second (for the "Game on 1 core" warning), no Xvfb storage counters,
     * clock speeds or scheduling groups. The compact values (FPS, CPU, RAM, sound, device) are measured as before.
     */
    volatile boolean detailed = true;
    private long lastThreadSampleMs;
    private Map<Integer, String[]> taskLists = new HashMap<>();   // thread ids per game process, refreshed every 5 s
    private final File hitchFile;         // null = off (written with the benchmark log)

    PerformanceMonitor(Context context, DisplayTestSession session, FramebufferRenderer.Stats renderStats, AudioBridge audio,
                       boolean soundEnabled, float refreshHz, Handler ui, Consumer<PerfSnapshot> sink, String experiments,
                       File benchmarkFile) {
        this.experiments = experiments;
        this.benchmarkFile = benchmarkFile;
        this.hitchFile = benchmarkFile == null ? null : new File(benchmarkFile.getParentFile(), "hitches.csv");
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
        framesTid = android.os.Process.myTid();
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
    // 0.9.0 diagnostics state
    private int samplerTid = -1;
    private final Map<String, Long> lastThreadTicks = new HashMap<>();
    private List<Integer> gamePids = new ArrayList<>();
    private int xvfbPid = -1;
    private long lastXvfbWrite = -1, lastXvfbFaults = -1, lastOverlayTicks = -1;
    private long dirtyKiB = -1, writebackKiB = -1;
    private String coreFreqs;
    private long[] maxFreq;
    private int samples;
    private String gameSched;
    private List<String> lastTop;
    private String lastAffinity;
    private boolean lastPinned;
    private long hitchSeen = -1;

    private void sampleLoop() {
        samplerTid = android.os.Process.myTid();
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
            GameProcesses gp = GameProcesses.scan();
            List<Integer> found = new ArrayList<>(gp.all);
            winePids = gp.winePids;
            xvfbPid = gp.xvfb;
            gamePids = gp.game;
            found.add(android.os.Process.myPid());
            pids = found;
            Map<Integer, String[]> tl = new HashMap<>();
            for (int pid : gamePids) {
                String[] tids = new File("/proc/" + pid + "/task").list();
                if (tids != null) tl.put(pid, tids);
            }
            taskLists = tl;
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
                if (pid == android.os.Process.myPid() && elapsed > 0) {
                    p.appCpuPercent = (t - before) * 100.0 / ProcInfo.CLOCK_TICKS / (elapsed / 1000.0);
                }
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
        boolean full = detailed || benchmarkFile != null;
        boolean slow = now - lastDeviceMs >= 5000 || lastDeviceMs == 0;
        if (slow) {
            lastDeviceMs = now;
            readDevice();
            if (full) {
                readFreqAndMeminfo();
                readGameSched();
            }
        }
        if (full || now - lastThreadSampleMs >= 5000 || lastThreadSampleMs == 0) {
            long te = lastThreadSampleMs == 0 ? 0 : now - lastThreadSampleMs;
            lastThreadSampleMs = now;
            sampleThreads(p, te);
            lastTop = p.topThreads;
            lastAffinity = p.gameAffinity;
            lastPinned = p.pinnedOneCore;
        } else {
            p.topThreads = lastTop;                  // compact mode: the reading of the last 5 s
            p.gameAffinity = lastAffinity;
            p.pinnedOneCore = lastPinned;
        }
        if (full) sampleXvfb(p, elapsed);
        else lastXvfbWrite = lastXvfbFaults = -1;   // rates start fresh when detailed mode returns
        p.coreFreqs = coreFreqs;
        p.dirtyKiB = dirtyKiB;
        p.writebackKiB = writebackKiB;
        long up = renderStats.uploadMicros;
        p.uploadMs = up > 0 ? up / 1000.0 : -1;
        p.experiments = experiments;
        p.gameSched = gameSched;
        java.util.function.Supplier<String> hs = hintStatus, cs = cacheStatus;
        p.perfHint = hs == null ? null : hs.get();
        p.translationCache = cs == null ? null : cs.get();
        // the overlay's own cost: CPU of its two threads per second
        long ot = threadTicks(samplerTid) + Math.max(0, threadTicks(framesTid));
        if (lastOverlayTicks >= 0 && elapsed > 0 && ot >= lastOverlayTicks) {
            p.overlayCostMs = (ot - lastOverlayTicks) * 1000.0 / ProcInfo.CLOCK_TICKS / (elapsed / 1000.0);
        }
        lastOverlayTicks = ot;
        samples++;
        if (benchmarkFile != null) {
            p.benchmark = "on (" + benchmarkLines + " lines)";
            if (samples % 60 == 0 && p.frames != null && p.frames.seconds >= 50) writeBenchmark(p, now);
        }
        if (hitchFile != null && m != null && fpsUnavailable == null) writeHitches(m, p, now);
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

    /** nice value and Android scheduling groups of the game's first process (0.9.1; read every 5 s). */
    private void readGameSched() {
        if (gamePids.isEmpty()) {
            gameSched = null;
            return;
        }
        gameSched = GameProcesses.schedSummary(gamePids.get(0));
    }

    private static long threadTicks(int tid) {
        if (tid <= 0) return -1;
        ResourceMath.ThreadStat t = ResourceMath.threadFromStat(read("/proc/self/task/" + tid + "/stat"));
        return t == null ? -1 : t.ticks;
    }

    /** The busiest threads of the game process(es): CPU % of one core, the core each last ran on, allowed CPUs. */
    private void sampleThreads(PerfSnapshot p, long elapsed) {
        Map<String, Long> seen = new HashMap<>();
        List<Object[]> rows = new ArrayList<>();
        Map<Integer, String[]> tl = taskLists;
        for (int pid : gamePids) {
            String[] tids = tl.get(pid);
            if (tids == null) continue;
            for (String tid : tids) {
                ResourceMath.ThreadStat t = ResourceMath.threadFromStat(read("/proc/" + pid + "/task/" + tid + "/stat"));
                if (t == null) continue;
                String key = pid + "/" + tid;
                seen.put(key, t.ticks);
                Long before = lastThreadTicks.get(key);
                if (before != null && elapsed > 0 && t.ticks >= before) {
                    double pct = (t.ticks - before) * 100.0 / ProcInfo.CLOCK_TICKS / (elapsed / 1000.0);
                    rows.add(new Object[] {pct, t, key});
                }
            }
        }
        lastThreadTicks.clear();
        lastThreadTicks.putAll(seen);
        rows.sort((a, b) -> Double.compare((Double) b[0], (Double) a[0]));
        List<String> top = new ArrayList<>();
        for (int i = 0; i < Math.min(3, rows.size()); i++) {
            ResourceMath.ThreadStat t = (ResourceMath.ThreadStat) rows.get(i)[1];
            String allowed = ResourceMath.cpusAllowed(read("/proc/" + rows.get(i)[2].toString().replace("/", "/task/") + "/status"));
            if (i == 0) {
                p.gameAffinity = allowed;
                p.pinnedOneCore = ResourceMath.cpuCount(allowed) == 1 && ProcInfo.CPUS > 1;
            }
            top.add(String.format(java.util.Locale.ROOT, "%s %.0f%% cpu%d", t.name.trim(), (Double) rows.get(i)[0], t.cpu));
        }
        p.topThreads = top;
    }

    private void sampleXvfb(PerfSnapshot p, long elapsed) {
        if (xvfbPid <= 0) return;
        long w = ResourceMath.ioWriteBytes(read("/proc/" + xvfbPid + "/io"));
        long f = majorFaults(read("/proc/" + xvfbPid + "/stat"));
        if (elapsed > 0) {
            if (w >= 0 && lastXvfbWrite >= 0 && w >= lastXvfbWrite) p.xvfbWriteKiBps = (w - lastXvfbWrite) / 1024.0 / (elapsed / 1000.0);
            if (f >= 0 && lastXvfbFaults >= 0 && f >= lastXvfbFaults) p.xvfbFaultsPerSec = (f - lastXvfbFaults) / (elapsed / 1000.0);
        }
        lastXvfbWrite = w;
        lastXvfbFaults = f;
    }

    /** majflt (field 12) from a stat line, or -1. */
    static long majorFaults(String stat) {
        if (stat == null) return -1;
        int c = stat.lastIndexOf(')');
        if (c < 0) return -1;
        String[] f = stat.substring(c + 2).trim().split("\\s+");
        try {
            return f.length > 9 ? Long.parseLong(f[9]) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Per-cluster current/maximum core frequency (if Android lets the app read cpufreq) and dirty page totals. */
    private void readFreqAndMeminfo() {
        String mi = read("/proc/meminfo");
        dirtyKiB = ResourceMath.meminfoKiB(mi, "Dirty");
        writebackKiB = ResourceMath.meminfoKiB(mi, "Writeback");
        int n = ProcInfo.CPUS;
        if (maxFreq == null) {
            maxFreq = new long[n];
            for (int i = 0; i < n; i++) maxFreq[i] = num(read("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq"));
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        boolean any = false;
        while (i < n) {
            int j = i;
            while (j + 1 < n && maxFreq[j + 1] == maxFreq[i]) j++;
            long cur = 0;
            int got = 0;
            for (int k = i; k <= j; k++) {
                long c = num(read("/sys/devices/system/cpu/cpu" + k + "/cpufreq/scaling_cur_freq"));
                if (c > 0) {
                    cur = Math.max(cur, c);
                    got++;
                }
            }
            if (sb.length() > 0) sb.append("  ");
            sb.append(i == j ? String.valueOf(i) : i + "-" + j).append(' ')
                    .append(got == 0 ? "N/A" : String.valueOf(cur / 1000)).append('/')
                    .append(maxFreq[i] > 0 ? String.valueOf(maxFreq[i] / 1000) : "N/A");
            any |= got > 0 || maxFreq[i] > 0;
            i = j + 1;
        }
        coreFreqs = any ? sb.toString() : "N/A (not readable)";
    }

    private static long num(String s) {
        try {
            return s == null ? -1 : Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------------------------------- benchmark

    private int benchmarkLines;
    static final String BENCH_HEADER = "time,app,experiments,x_screen,scaling,minutes_since_start,seconds,avg_fps,median_fps,min_fps,"
            + "low1_fps,mean_ms,p95_ms,p99_ms,max_ms,hitches_50ms,hitches_100ms,shown_per_s,cpu_pct_all_cores,top_thread,"
            + "top_thread_pct,top_thread_cpu,game_cpus_allowed,ram_mb,battery_temp_c,thermal,audio,underruns,overlay_ms_per_s,"
            + "core_mhz,threads,game_sched,perf_hint,translation_cache,app_cpu_pct_of_core,low01_fps";
    static final String HITCH_HEADER = "time,app,experiments,minutes_since_start,hitch_ms,game_fps_now,threads,core_mhz,"
            + "xvfb_faults_per_s,audio_underruns,thermal,perf_hint";

    /** One line per minute: the statistics of the last 60 s and the conditions (benchmark mode, 0.9.0). */
    private void writeBenchmark(PerfSnapshot p, long now) {
        FrameTimeline.Stats f = p.frames;
        String top = "", topPct = "", topCpu = "";
        if (p.topThreads != null && !p.topThreads.isEmpty()) {
            String[] t = p.topThreads.get(0).split(" ");
            top = String.join(" ", java.util.Arrays.copyOf(t, t.length - 2)).replace(",", " ");
            topPct = t[t.length - 2].replace("%", "");
            topCpu = t[t.length - 1].replace("cpu", "");
        }
        long started = session.gameStartedAtMs();
        String line = String.join(",", new SimpleDateFormatHolder().now(), io.github.saefalasalynbtel198.shcport.BuildConfig.VERSION_NAME,
                experiments, String.valueOf(p.xScreen), String.valueOf(p.scaling).replace(",", " "),
                started > 0 ? String.format(java.util.Locale.ROOT, "%.1f", (now - started) / 60000.0) : "",
                String.valueOf(f.seconds), d1(f.avgFps), d1(f.medianFps), String.valueOf(f.minFps), d1(f.low1Fps), d1(f.meanFrameTimeMs),
                d1(f.p95FrameTimeMs), d1(f.p99FrameTimeMs), d1(f.maxFrameTimeMs), String.valueOf(f.spikes50), String.valueOf(f.spikes100),
                String.valueOf(p.shownPerSecond), d1(p.cpuPercent), top, topPct, topCpu, p.gameAffinity == null ? "" : p.gameAffinity.replace(",", ";"),
                p.ramKiB < 0 ? "" : String.valueOf(p.ramKiB / 1024), Double.isNaN(p.batteryTempC) ? "" : d1(p.batteryTempC),
                String.valueOf(p.thermal), String.valueOf(p.audio).replace(",", ";"), String.valueOf(p.audioUnderruns), d1(p.overlayCostMs),
                csv(p.coreFreqs), p.topThreads == null ? "" : csv(String.join("; ", p.topThreads)), csv(p.gameSched),
                csv(p.perfHint), csv(p.translationCache), d1(p.appCpuPercent), p.frames == null ? "" : d1(p.frames.low01Fps));
        if (append(benchmarkFile, BENCH_HEADER, line)) benchmarkLines++;
    }

    /**
     * One line per frame interval over 100 ms (0.9.1), with what was going on in the same second: busiest game threads
     * and their cores, clock speeds (read again for the line), Xvfb faults, sound underruns, thermal status.
     */
    private void writeHitches(X11FrameMonitor m, PerfSnapshot p, long now) {
        FrameTimeline t = m.timeline();
        if (hitchSeen < 0) {
            hitchSeen = t.hitchSequence();      // only hitches from now on
            return;
        }
        List<long[]> h = t.hitchesSince(hitchSeen);
        if (h.isEmpty()) return;
        hitchSeen = t.hitchSequence();
        readFreqAndMeminfo();
        p.coreFreqs = coreFreqs;
        long started = session.gameStartedAtMs();
        long serverNow = t.lastServerMs() + (m.lastEventNanos > 0 ? (System.nanoTime() - m.lastEventNanos) / 1_000_000 : 0);
        for (long[] e : h) {
            long at = System.currentTimeMillis() - Math.max(0, serverNow - e[0]);
            String line = String.join(",", new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.ROOT).format(new java.util.Date(at)),
                    io.github.saefalasalynbtel198.shcport.BuildConfig.VERSION_NAME, experiments,
                    started > 0 ? String.format(java.util.Locale.ROOT, "%.2f", (now - Math.max(0, serverNow - e[0]) - started) / 60000.0) : "",
                    String.valueOf(e[1]), p.frames == null ? "" : String.valueOf(p.frames.fps),
                    p.topThreads == null ? "" : csv(String.join("; ", p.topThreads)), csv(coreFreqs),
                    p.xvfbFaultsPerSec < 0 ? "" : d1(p.xvfbFaultsPerSec), String.valueOf(p.audioUnderruns), String.valueOf(p.thermal), csv(p.perfHint));
            append(hitchFile, HITCH_HEADER, line);
        }
    }

    private static String csv(String s) { return s == null ? "" : s.replace(",", ";").replace("\n", " "); }

    /**
     * Appends a line, writing the header first to a new file; a file with another header (an older version's log) is
     * kept as name-old.csv and a new one started.
     */
    static boolean append(File f, String header, String line) {
        try {
            //noinspection ResultOfMethodCallIgnored
            f.getParentFile().mkdirs();
            if (f.isFile()) {
                String first;
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f))) {
                    first = r.readLine();
                }
                if (first != null && !first.equals(header)) {
                    File old = new File(f.getParentFile(), f.getName().replace(".csv", "-old.csv"));
                    //noinspection ResultOfMethodCallIgnored
                    old.delete();
                    //noinspection ResultOfMethodCallIgnored
                    f.renameTo(old);
                }
            }
            boolean head = !f.isFile();
            try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(f, true), StandardCharsets.UTF_8)) {
                if (head) w.write(header + "\n");
                w.write(line + "\n");
            }
            return true;
        } catch (Exception ignored) {
            return false;                       // the overlay keeps working without the log
        }
    }

    private static String d1(double v) { return v < 0 || Double.isNaN(v) ? "" : String.format(java.util.Locale.ROOT, "%.1f", v); }

    private static final class SimpleDateFormatHolder {
        String now() { return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date()); }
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
