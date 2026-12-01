package io.github.saefalasalynbtel198.shcport.core;

/** Arithmetic of the overlay's CPU and memory figures (pure; the app reads /proc). */
public final class ResourceMath {
    private ResourceMath() {}

    /**
     * CPU of a set of processes as a percentage of the whole device (all cores = 100 %), from the change of their
     * utime+stime (clock ticks) over {@code elapsedMs}; -1 if not measurable.
     */
    public static double cpuPercentOfDevice(long deltaTicks, long clockTicksPerSecond, long elapsedMs, int cpus) {
        if (deltaTicks < 0 || clockTicksPerSecond <= 0 || elapsedMs <= 0 || cpus <= 0) return -1;
        double busySeconds = deltaTicks / (double) clockTicksPerSecond;
        return Math.min(100.0, busySeconds / (elapsedMs / 1000.0) / cpus * 100.0);
    }

    /** {busy, total} jiffies from the first ("cpu ") line of /proc/stat, or null if it cannot be parsed. */
    public static long[] parseProcStat(String firstLine) {
        if (firstLine == null || !firstLine.startsWith("cpu ")) return null;
        String[] f = firstLine.trim().split("\\s+");
        if (f.length < 5) return null;
        long total = 0, idle = 0;
        try {
            for (int i = 1; i < f.length && i <= 8; i++) {
                long v = Long.parseLong(f[i]);
                total += v;
                if (i == 4 || i == 5) idle += v;          // idle, iowait
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return new long[] {total - idle, total};
    }

    /** Whole-device CPU % between two /proc/stat samples, or -1. */
    public static double totalCpuPercent(long[] before, long[] after) {
        if (before == null || after == null) return -1;
        long dt = after[1] - before[1];
        if (dt <= 0) return -1;
        return Math.max(0, Math.min(100.0, (after[0] - before[0]) * 100.0 / dt));
    }

    /** Resident set size in KiB from /proc/[pid]/statm ("size resident ..." in pages), or -1. */
    public static long rssKiBFromStatm(String statm, long pageBytes) {
        if (statm == null) return -1;
        String[] f = statm.trim().split("\\s+");
        if (f.length < 2) return -1;
        try {
            return Long.parseLong(f[1]) * pageBytes / 1024;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** utime+stime (ticks) from /proc/[pid]/stat, or -1. */
    public static long ticksFromStat(String stat) {
        if (stat == null) return -1;
        int p = stat.lastIndexOf(')');
        if (p < 0 || p + 2 >= stat.length()) return -1;
        String[] f = stat.substring(p + 2).trim().split("\\s+");
        if (f.length < 13) return -1;
        try {
            return Long.parseLong(f[11]) + Long.parseLong(f[12]);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Memory now, peak and trend over the last 30 s (samples about once a second). */
    public static final class MemoryTrend {
        static final long SPAN_MS = 30_000;
        private final long[] t = new long[64];
        private final long[] kib = new long[64];
        private int head, count;
        private long peak = -1;

        public synchronized void add(long nowMs, long rssKiB) {
            if (rssKiB < 0) return;
            t[head] = nowMs;
            kib[head] = rssKiB;
            head = (head + 1) % t.length;
            if (count < t.length) count++;
            peak = Math.max(peak, rssKiB);
        }

        public synchronized long currentKiB() { return count == 0 ? -1 : kib[(head - 1 + t.length) % t.length]; }

        public synchronized long peakKiB() { return peak; }

        /** MB per minute over up to the last 30 s; NaN until 10 s of samples exist. */
        public synchronized double trendMbPerMinute() {
            if (count < 2) return Double.NaN;
            int last = (head - 1 + t.length) % t.length;
            int first = last;
            for (int i = 2; i <= count; i++) {
                int j = (head - i + t.length) % t.length;
                if (t[last] - t[j] > SPAN_MS) break;
                first = j;
            }
            long dt = t[last] - t[first];
            if (dt < 10_000) return Double.NaN;
            return (kib[last] - kib[first]) / 1024.0 / (dt / 60_000.0);
        }
    }
}
