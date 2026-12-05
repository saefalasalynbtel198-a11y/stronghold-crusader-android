package io.github.saefalasalynbtel198.shcport.core;

import java.util.Arrays;

/**
 * Game frames as they reach the display: built from the X server's DAMAGE reports (rectangles the X server drew, with
 * its millisecond timestamp). One game frame is one full new image that Wine (after the game and cnc-ddraw) puts on
 * the X screen; it may arrive as one rectangle or in several pieces.
 *
 * <p>Rules: rectangles smaller than 1 % of the screen (the cursor, small widgets) are ignored; larger ones add up,
 * and when they cover 40 % of the screen area within 250 ms that is one frame (a full image, even with black bars
 * kept out of it by cnc-ddraw, covers at least ~56 %); further pieces within 4 ms that together with it do not exceed
 * one screen belong to the same image. Statistics use the frames of the last {@link #WINDOW_MS}.
 * Thread-safe (the monitor thread adds, the sampler reads).
 */
public final class FrameTimeline {
    public static final long WINDOW_MS = 60_000;
    static final int CAPACITY = 16384;            // 60 s at up to ~270 fps

    private final long screenArea;
    private final long minRect;
    private final long frameArea;
    private final long[] frames = new long[CAPACITY];
    private int head, count;
    private long total;
    private long acc, accStart = -1;
    private long lastFrameT = -1, lastFrameArea;
    private long lastRaw = -1, unwrapped;
    private long firstFrame = -1;
    private long ignored;
    // 0.9.1: frame intervals over HITCH_MS (end time, length), newest last; sequence number of the next one
    public static final long HITCH_MS = 100;
    static final int HITCH_CAPACITY = 256;
    private final long[] hitchEnd = new long[HITCH_CAPACITY], hitchLen = new long[HITCH_CAPACITY];
    private long hitchSeq;

    public FrameTimeline(int screenWidth, int screenHeight) {
        screenArea = (long) Math.max(1, screenWidth) * Math.max(1, screenHeight);
        minRect = screenArea / 100;
        frameArea = screenArea * 2 / 5;
    }

    /** X server time (CARD32 milliseconds, wraps after ~49 days) to a continuous millisecond count. */
    private long unwrap(long rawMs) {
        long raw = rawMs & 0xffffffffL;
        if (lastRaw < 0) unwrapped = raw;
        else {
            long d = (raw - lastRaw) & 0xffffffffL;
            if (d < 0x80000000L) unwrapped += d;       // older timestamps (reordering) do not move time back
        }
        lastRaw = raw;
        return unwrapped;
    }

    /** One damage rectangle; true if it completed a frame. */
    public synchronized boolean onDamage(long serverMs, int width, int height) {
        long t = unwrap(serverMs);
        long area = (long) Math.max(0, width) * Math.max(0, height);
        if (area < minRect) {
            ignored++;
            return false;
        }
        // the rest of an image that already counted (pieces within 4 ms, together not more than one screen)
        if (lastFrameT >= 0 && accStart < 0 && t - lastFrameT <= 4 && lastFrameArea + area <= screenArea + screenArea / 20) {
            lastFrameArea += area;
            return false;
        }
        if (accStart < 0 || t - accStart > 250) {
            acc = 0;
            accStart = t;
        }
        acc += area;
        if (acc < frameArea) return false;
        lastFrameArea = acc;
        if (count > 0) {
            long prev = frames[(head - 1 + CAPACITY) % CAPACITY];
            if (t - prev > HITCH_MS) {
                int i = (int) (hitchSeq % HITCH_CAPACITY);
                hitchEnd[i] = t;
                hitchLen[i] = t - prev;
                hitchSeq++;
            }
        }
        lastFrameT = t;
        acc = 0;
        accStart = -1;
        frames[head] = t;
        head = (head + 1) % CAPACITY;
        if (count < CAPACITY) count++;
        total++;
        if (firstFrame < 0) firstFrame = t;
        return true;
    }

    /** Server time (continuous ms) of the latest frame, or -1 (0.9.1). */
    public synchronized long lastFrameMs() { return count == 0 ? -1 : frames[(head - 1 + CAPACITY) % CAPACITY]; }

    /** Sequence number after the latest recorded hitch (0.9.1). */
    public synchronized long hitchSequence() { return hitchSeq; }

    /**
     * Hitches (frame intervals over {@link #HITCH_MS}) recorded from sequence number {@code from}: each element is
     * {end server ms, length ms}; older ones than the last {@link #HITCH_CAPACITY} are lost (0.9.1).
     */
    public synchronized java.util.List<long[]> hitchesSince(long from) {
        java.util.List<long[]> out = new java.util.ArrayList<>();
        for (long q = Math.max(from, hitchSeq - HITCH_CAPACITY); q < hitchSeq; q++) {
            int i = (int) (q % HITCH_CAPACITY);
            out.add(new long[] {hitchEnd[i], hitchLen[i]});
        }
        return out;
    }

    /** The latest X server time seen (continuous ms), or -1. */
    public synchronized long lastServerMs() { return lastRaw < 0 ? -1 : unwrapped; }

    public synchronized long totalFrames() { return total; }

    public synchronized long ignoredRects() { return ignored; }

    /** Statistics at server time {@code nowMs} (continuous ms, e.g. {@link #lastServerMs()} plus the time since). */
    public synchronized Stats stats(long nowMs) {
        Stats s = new Stats();
        s.totalFrames = total;
        long from = nowMs - WINDOW_MS;
        // frames of the window, oldest first
        int n = 0;
        long[] w = new long[count];
        for (int i = count; i >= 1; i--) {
            long t = frames[(head - i + CAPACITY) % CAPACITY];
            if (t > from && t <= nowMs) w[n++] = t;
        }
        int last1 = 0;
        long firstOfSecond = -1, lastOfSecond = -1;
        for (int i = 0; i < n; i++) {
            if (w[i] > nowMs - 1000) {
                if (firstOfSecond < 0) firstOfSecond = w[i];
                lastOfSecond = w[i];
                last1++;
            }
        }
        s.fps = firstFrame < 0 ? -1 : last1;
        s.frameTimeMs = last1 >= 2 ? (lastOfSecond - firstOfSecond) / (double) (last1 - 1) : -1;
        // per-second history of the window (index 59 = the last second)
        int secs = (int) (WINDOW_MS / 1000);
        s.history = new int[secs];
        for (int i = 0; i < n; i++) {
            int b = (int) ((nowMs - w[i]) / 1000);
            if (b >= 0 && b < secs) s.history[secs - 1 - b]++;
        }
        s.frames = n;
        if (n >= 2) {
            // frame intervals of the window: mean, longest, percentiles, hitches (0.9.0)
            long[] iv = new long[n - 1];
            for (int i = 1; i < n; i++) iv[i - 1] = w[i] - w[i - 1];
            long[] sorted = iv.clone();
            Arrays.sort(sorted);
            s.meanFrameTimeMs = (w[n - 1] - w[0]) / (double) (n - 1);
            s.maxFrameTimeMs = sorted[sorted.length - 1];
            s.p95FrameTimeMs = percentile(sorted, 95);
            s.p99FrameTimeMs = percentile(sorted, 99);
            for (long v : iv) {
                if (v > 50) s.spikes50++;
                if (v > 100) s.spikes100++;
            }
        }
        if (firstFrame < 0) return s;
        // only whole seconds since the first frame count for average and minimum
        long since = nowMs - Math.max(firstFrame, from);
        int whole = (int) Math.min(secs, since / 1000);
        if (whole >= 1) {
            int sum = 0, min = Integer.MAX_VALUE;
            for (int i = secs - whole; i < secs; i++) {
                sum += s.history[i];
                min = Math.min(min, s.history[i]);
            }
            s.avgFps = sum / (double) whole;
            s.minFps = min;
            s.seconds = whole;
            int[] b = Arrays.copyOfRange(s.history, secs - whole, secs);
            Arrays.sort(b);
            s.medianFps = whole % 2 == 1 ? b[whole / 2] : (b[whole / 2 - 1] + b[whole / 2]) / 2.0;
        }
        // 1 % low: the average frame time of the slowest 1 % of frame intervals, as FPS (needs 100 intervals)
        if (n >= 101) {
            long[] iv = new long[n - 1];
            for (int i = 1; i < n; i++) iv[i - 1] = w[i] - w[i - 1];
            Arrays.sort(iv);
            int k = Math.max(1, iv.length / 100);
            long sum = 0;
            for (int i = iv.length - k; i < iv.length; i++) sum += iv[i];
            double worst = sum / (double) k;
            s.low1Fps = worst > 0 ? 1000.0 / worst : -1;
            s.intervals = iv.length;
            // 0.9.3: 0.1 % low, the same over the slowest 0.1 %, only with at least 1000 intervals (at least 1 frame)
            if (iv.length >= 1000) {
                int k1 = iv.length / 1000;
                long sum1 = 0;
                for (int i = iv.length - k1; i < iv.length; i++) sum1 += iv[i];
                double worst1 = sum1 / (double) k1;
                s.low01Fps = worst1 > 0 ? 1000.0 / worst1 : -1;
            }
        }
        return s;
    }

    /** Values are -1 when not measurable yet. */
    public static final class Stats {
        public long totalFrames;
        /** Frames in the last second. */
        public int fps = -1;
        /** Mean time between the frames of the last second (needs two). */
        public double frameTimeMs = -1;
        /** Mean and lowest per-second count over the whole seconds of the window. */
        public double avgFps = -1;
        public int minFps = -1;
        public int seconds;
        /** 1 % low over the window, from frame intervals. */
        public double low1Fps = -1;
        /** 0.9.3: 0.1 % low (needs 1000 intervals), -1 otherwise. */
        public double low01Fps = -1;
        public int intervals;
        public int[] history = new int[0];
        /** 0.9.0: frames in the window, mean/longest/95th/99th-percentile interval, intervals over 50 and 100 ms. */
        public int frames;
        public double meanFrameTimeMs = -1, maxFrameTimeMs = -1, p95FrameTimeMs = -1, p99FrameTimeMs = -1;
        public int spikes50, spikes100;
        /** Median of the per-second counts over the whole seconds of the window. */
        public double medianFps = -1;
    }

    /** Nearest-rank percentile of sorted values. */
    static double percentile(long[] sorted, int p) {
        if (sorted.length == 0) return -1;
        int rank = (int) Math.ceil(p / 100.0 * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank - 1))];
    }
}
