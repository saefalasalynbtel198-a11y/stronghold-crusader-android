package io.github.saefalasalynbtel198.shcport.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Rules of the performance hint experiment (0.9.1), kept apart from Android so they can be unit-tested.
 *
 * <ul>
 * <li>Threads: the game's busiest threads (at least {@link #MIN_THREAD_PERCENT} % of one core over the last
 * sampling period, at most {@link #MAX_THREADS}) plus the Xvfb thread, because one frame needs all of them in turn.</li>
 * <li>Work duration: the interval between two game frames as the X server saw them (the time one frame took through
 * game, cnc-ddraw, Wine and Xvfb), reported against a target of {@link #TARGET_NANOS} (60 fps). Gaps over
 * {@link #IDLE_MS} are not reported (a menu or pause, not slow frames); reports are capped at {@link #CAP_MS}.</li>
 * <li>Heat: hints stop at Android thermal status SEVERE or worse and start again only at LIGHT or better.</li>
 * </ul>
 */
public final class PerfHintPolicy {
    private PerfHintPolicy() {}

    public static final long TARGET_NANOS = 16_666_667L;
    public static final double MIN_THREAD_PERCENT = 2.0;
    public static final int MAX_THREADS = 6;
    public static final long IDLE_MS = 1000;
    public static final long CAP_MS = 200;
    /** android.os.PowerManager thermal status values. */
    public static final int THERMAL_LIGHT = 1, THERMAL_SEVERE = 3;

    /** A thread and its CPU over the last sampling period (% of one core). */
    public static final class ThreadLoad {
        public final int tid;
        public final double percent;

        public ThreadLoad(int tid, double percent) {
            this.tid = tid;
            this.percent = percent;
        }
    }

    /** The thread ids for the hint session, busiest first, then Xvfb ({@code xvfbTid} &lt;= 0: none); may be empty. */
    public static int[] chooseThreads(List<ThreadLoad> game, int xvfbTid) {
        List<ThreadLoad> l = new ArrayList<>(game);
        l.sort((a, b) -> Double.compare(b.percent, a.percent));
        List<Integer> out = new ArrayList<>();
        for (ThreadLoad t : l) {
            if (out.size() >= MAX_THREADS) break;
            if (t.percent >= MIN_THREAD_PERCENT && t.tid > 0 && !out.contains(t.tid)) out.add(t.tid);
        }
        if (xvfbTid > 0 && !out.contains(xvfbTid)) out.add(xvfbTid);
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    /** True if both hold the same thread ids (order ignored). */
    public static boolean sameThreads(int[] a, int[] b) {
        if (a == null || b == null) return a == b;
        int[] x = a.clone(), y = b.clone();
        Arrays.sort(x);
        Arrays.sort(y);
        return Arrays.equals(x, y);
    }

    /** Nanoseconds to report for a frame interval in ms, or -1 to report nothing. */
    public static long reportNanos(long intervalMs) {
        if (intervalMs <= 0 || intervalMs > IDLE_MS) return -1;
        return Math.min(intervalMs, CAP_MS) * 1_000_000L;
    }

    /** Whether hints may be active, given whether they are now and Android's thermal status (-1 = unknown). */
    public static boolean thermalAllows(boolean activeNow, int thermalStatus) {
        if (thermalStatus < 0) return true;
        return activeNow ? thermalStatus < THERMAL_SEVERE : thermalStatus <= THERMAL_LIGHT;
    }
}
