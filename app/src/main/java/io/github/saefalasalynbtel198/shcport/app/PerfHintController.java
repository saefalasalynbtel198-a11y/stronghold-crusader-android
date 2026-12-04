package io.github.saefalasalynbtel198.shcport.app;

import android.annotation.TargetApi;
import android.content.Context;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Build;
import android.os.PerformanceHintManager;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import io.github.saefalasalynbtel198.shcport.core.PerfHintPolicy;
import io.github.saefalasalynbtel198.shcport.core.ResourceMath;
import io.github.saefalasalynbtel198.shcport.core.X11DisplayPlan;
import io.github.saefalasalynbtel198.shcport.core.X11FrameMonitor;

/**
 * Settings → Performance experiments → "Android performance hint" (0.9.1, off by default). While the game screen is
 * shown, asks Android for CPU speed through the public PerformanceHintManager API (Android 12+, no permission): a
 * hint session for the game's busiest threads and Xvfb, target 16.7 ms per frame, and the actual time of every game
 * frame (from the X server's DAMAGE reports, like the overlay's Game FPS). Android decides what to do with it.
 *
 * <p>Never permanent: the session is closed when the screen is paused or left, when the game ends, when the switch is
 * off, and while the phone is hot (thermal status SEVERE or worse; again from LIGHT or better). Nothing in the game's
 * configuration, environment, display, sound or touch path is changed. Two daemon threads, ended by {@link #stop}.
 */
final class PerfHintController {
    private final Context context;
    private final DisplayTestSession session;
    private volatile boolean stopped;
    private Thread framesThread, worker;
    private volatile X11FrameMonitor frames;
    private volatile LocalSocket socket;
    private volatile String status = "starting";
    private final AtomicLong reports = new AtomicLong();
    private volatile long lastFrameMs = -1;
    private final Object lock = new Object();
    private Object hintSession;             // PerformanceHintManager.Session (API 31+), guarded by lock
    private int[] tids = new int[0];
    private boolean failed;                 // Android refused or does not support it: not retried this session
    private boolean thermalPaused;

    PerfHintController(Context context, DisplayTestSession session) {
        this.context = context.getApplicationContext();
        this.session = session;
    }

    String status() { return status; }

    void start() {
        framesThread = new Thread(this::frameLoop, "perf-hint-frames");
        framesThread.setDaemon(true);
        framesThread.start();
        worker = new Thread(this::workLoop, "perf-hint");
        worker.setDaemon(true);
        worker.start();
    }

    /** Closes the hint session and both threads (safe to call twice or from the UI thread). */
    void stop(String why) {
        if (stopped) return;
        stopped = true;
        X11FrameMonitor m = frames;
        if (m != null) m.close();
        LocalSocket s = socket;
        if (s != null) {
            try {
                s.shutdownInput();
                s.close();
            } catch (Exception ignored) {
                // closing anyway
            }
        }
        if (worker != null) worker.interrupt();
        closeSession();
        status = "stopped (" + why + "); " + reports.get() + " frame times reported";
        session.perfHintStatus = status;
        session.log("performance hint: " + status);
    }

    // ------------------------------------------------------------------------------------------------- frames

    private void frameLoop() {
        int display = session.display();
        if (display < 0) return;
        try {
            LocalSocket s = new LocalSocket();
            socket = s;
            s.connect(new LocalSocketAddress(X11DisplayPlan.abstractSocketName(display), LocalSocketAddress.Namespace.ABSTRACT));
            if (stopped) return;
            X11FrameMonitor m = X11FrameMonitor.connect(s.getInputStream(), s.getOutputStream());
            m.frameListener = this::onFrame;
            frames = m;
            if (stopped) {
                m.close();
                return;
            }
            m.run();
        } catch (Exception e) {
            if (!stopped) setStatus("no frame times (" + (e.getMessage() == null ? "display not reachable" : e.getMessage()) + ")");
        }
    }

    private void onFrame(long serverMs) {
        long prev = lastFrameMs;
        lastFrameMs = serverMs;
        if (prev < 0) return;
        long ns = PerfHintPolicy.reportNanos(serverMs - prev);
        if (ns < 0) return;
        synchronized (lock) {
            if (hintSession != null && Build.VERSION.SDK_INT >= 31) {
                try {
                    Api31.report(hintSession, ns);
                    reports.incrementAndGet();
                } catch (RuntimeException e) {
                    // a thread of the session ended: the worker renews the session within 2 s
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- worker

    private final Map<String, Long> lastTicks = new HashMap<>();
    private long lastSampleMs, lastScanMs;
    private List<Integer> gamePids = new ArrayList<>();
    private int xvfbPid = -1;

    private void workLoop() {
        if (Build.VERSION.SDK_INT < 31) {
            setStatus("not available: needs Android 12 or newer");
            return;
        }
        while (!stopped) {
            try {
                step();
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                setStatus("error: " + e);
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }

    private void step() {
        long now = SystemClock.uptimeMillis();
        if (now - lastScanMs >= 4000 || gamePids.isEmpty()) {
            lastScanMs = now;
            GameProcesses gp = GameProcesses.scan();
            gamePids = gp.game;
            xvfbPid = gp.xvfb;
        }
        List<PerfHintPolicy.ThreadLoad> loads = threadLoads(now);
        if (failed) return;
        int thermal = thermalStatus();
        boolean active;
        synchronized (lock) {
            active = hintSession != null;
        }
        if (!PerfHintPolicy.thermalAllows(active || !thermalPaused, thermal)) {
            if (active) {
                closeSession();
                session.log("performance hint: paused, thermal status " + PerformanceMonitor.thermalName(thermal));
            }
            thermalPaused = true;
            setStatus("paused: phone too warm (thermal " + PerformanceMonitor.thermalName(thermal) + ")");
            return;
        }
        thermalPaused = false;
        int[] want = PerfHintPolicy.chooseThreads(loads, xvfbPid);
        if (want.length == 0) {
            setStatus("waiting for the game's threads");
            return;
        }
        synchronized (lock) {
            if (hintSession == null) create(want);
            else if (!PerfHintPolicy.sameThreads(want, tids)) {
                if (!Api31.setThreads(hintSession, want)) {
                    Api31.close(hintSession);
                    hintSession = null;
                    create(want);
                } else {
                    tids = want;
                }
            }
        }
        if (hintSession != null) {
            setStatus(String.format(Locale.ROOT, "on: %d thread(s), target 16.7 ms, %d frame times reported%s",
                    tids.length, reports.get(), thermal >= 0 ? ", thermal " + PerformanceMonitor.thermalName(thermal) : ""));
        }
    }

    /** Creates the session (lock held); on refusal tells which kinds of thread Android accepts and uses those. */
    @TargetApi(31)
    private void create(int[] want) {
        PerformanceHintManager phm = context.getSystemService(PerformanceHintManager.class);
        if (phm == null || phm.getPreferredUpdateRateNanos() < 0) {
            failed = true;
            setStatus("not supported by this phone (no performance hint service)");
            session.log("performance hint: " + status);
            return;
        }
        String err = null;
        try {
            hintSession = phm.createHintSession(want, PerfHintPolicy.TARGET_NANOS);
        } catch (RuntimeException e) {
            err = e.getClass().getSimpleName() + ": " + e.getMessage();
            hintSession = null;
        }
        if (hintSession != null) {
            tids = want;
            session.log("performance hint: session created for " + want.length + " thread(s) " + java.util.Arrays.toString(want)
                    + ", target 16.7 ms, Android's preferred report interval " + phm.getPreferredUpdateRateNanos() / 1000 + " µs");
            return;
        }
        // which threads does Android accept? (one at a time; the result goes into the report)
        List<Integer> ok = new ArrayList<>();
        StringBuilder which = new StringBuilder();
        for (int t : want) {
            boolean accepted = tryOne(phm, t);
            if (accepted) ok.add(t);
            which.append(t == xvfbPid ? "Xvfb " : "game ").append(t).append(accepted ? " yes, " : " no, ");
        }
        boolean own = tryOne(phm, android.os.Process.myTid());
        session.log("performance hint: Android refused the session (" + (err == null ? "null session" : err) + "); accepted: "
                + which + "this app's own thread " + (own ? "yes" : "no"));
        if (!ok.isEmpty()) {
            int[] sub = new int[ok.size()];
            for (int i = 0; i < sub.length; i++) sub[i] = ok.get(i);
            try {
                hintSession = phm.createHintSession(sub, PerfHintPolicy.TARGET_NANOS);
            } catch (RuntimeException e) {
                hintSession = null;
            }
            if (hintSession != null) {
                tids = sub;
                session.log("performance hint: session created for the accepted thread(s) only " + ok);
                return;
            }
        }
        failed = true;
        setStatus("refused by Android (" + (err == null ? "no session" : err) + "); accepted: " + which
                + "app thread " + (own ? "yes" : "no"));
    }

    @TargetApi(31)
    private static boolean tryOne(PerformanceHintManager phm, int tid) {
        try {
            PerformanceHintManager.Session s = phm.createHintSession(new int[] {tid}, PerfHintPolicy.TARGET_NANOS);
            if (s == null) return false;
            s.close();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void closeSession() {
        synchronized (lock) {
            if (hintSession != null && Build.VERSION.SDK_INT >= 31) Api31.close(hintSession);
            hintSession = null;
            tids = new int[0];
        }
    }

    private int thermalStatus() {
        if (Build.VERSION.SDK_INT < 29) return -1;
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return pm == null ? -1 : pm.getCurrentThermalStatus();
    }

    /** CPU of every thread of the game process(es) since the last call (% of one core). */
    private List<PerfHintPolicy.ThreadLoad> threadLoads(long now) {
        long elapsed = lastSampleMs == 0 ? 0 : now - lastSampleMs;
        lastSampleMs = now;
        List<PerfHintPolicy.ThreadLoad> out = new ArrayList<>();
        Map<String, Long> seen = new HashMap<>();
        for (int pid : gamePids) {
            String[] list = new File("/proc/" + pid + "/task").list();
            if (list == null) continue;
            for (String tid : list) {
                ResourceMath.ThreadStat t = ResourceMath.threadFromStat(read("/proc/" + pid + "/task/" + tid + "/stat"));
                if (t == null) continue;
                String key = pid + "/" + tid;
                seen.put(key, t.ticks);
                Long before = lastTicks.get(key);
                if (before != null && elapsed > 0 && t.ticks >= before) {
                    out.add(new PerfHintPolicy.ThreadLoad(Integer.parseInt(tid),
                            (t.ticks - before) * 100.0 / ProcInfo.CLOCK_TICKS / (elapsed / 1000.0)));
                }
            }
        }
        lastTicks.clear();
        lastTicks.putAll(seen);
        return out;
    }

    private void setStatus(String s) {
        status = s;
        session.perfHintStatus = s;
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.US_ASCII);
        } catch (Exception e) {
            return null;
        }
    }

    /** The API 31+ calls, kept apart so older Android versions never load them. */
    @TargetApi(31)
    private static final class Api31 {
        static void report(Object s, long ns) { ((PerformanceHintManager.Session) s).reportActualWorkDuration(ns); }

        static void close(Object s) {
            try {
                ((PerformanceHintManager.Session) s).close();
            } catch (RuntimeException ignored) {
                // already closed
            }
        }

        /** Android 14+: changes the session's threads; false if not possible (then the session is created again). */
        static boolean setThreads(Object s, int[] tids) {
            if (Build.VERSION.SDK_INT < 34) return false;
            try {
                ((PerformanceHintManager.Session) s).setThreads(tids);
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        }
    }
}
