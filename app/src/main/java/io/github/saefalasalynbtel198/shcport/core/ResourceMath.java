package io.github.saefalasalynbtel198.shcport.core;

import java.util.ArrayList;
import java.util.List;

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

    /** One thread from /proc/[pid]/task/[tid]/stat: name, utime+stime ticks, CPU it last ran on. */
    public static final class ThreadStat {
        public final String name;
        public final long ticks;
        public final int cpu;

        ThreadStat(String name, long ticks, int cpu) {
            this.name = name;
            this.ticks = ticks;
            this.cpu = cpu;
        }
    }

    /** Parses a thread's stat line, or null. */
    public static ThreadStat threadFromStat(String stat) {
        if (stat == null) return null;
        int open = stat.indexOf('('), close = stat.lastIndexOf(')');
        if (open < 0 || close < open || close + 2 >= stat.length()) return null;
        String[] f = stat.substring(close + 2).trim().split("\\s+");
        if (f.length < 37) return null;
        try {
            // fields after ")": state(3) ... utime(14)=f[11], stime(15)=f[12], processor(39)=f[36]
            return new ThreadStat(stat.substring(open + 1, close), Long.parseLong(f[11]) + Long.parseLong(f[12]), Integer.parseInt(f[36]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** "Cpus_allowed_list:\t0-3,6" from /proc/[pid]/task/[tid]/status, or null. */
    public static String cpusAllowed(String status) {
        if (status == null) return null;
        for (String l : status.split("\n")) {
            if (l.startsWith("Cpus_allowed_list:")) return l.substring(l.indexOf(':') + 1).trim();
        }
        return null;
    }

    /** Number of CPUs in a list such as "0-3,6", or -1. */
    public static int cpuCount(String list) {
        if (list == null || list.isEmpty()) return -1;
        int n = 0;
        try {
            for (String part : list.split(",")) {
                String[] r = part.trim().split("-");
                n += r.length == 1 ? 1 : Integer.parseInt(r[1]) - Integer.parseInt(r[0]) + 1;
            }
        } catch (NumberFormatException e) {
            return -1;
        }
        return n;
    }

    /** nice (field 19 of /proc/[pid]/stat), or Integer.MIN_VALUE (0.9.1). */
    public static int niceFromStat(String stat) {
        if (stat == null) return Integer.MIN_VALUE;
        int close = stat.lastIndexOf(')');
        if (close < 0 || close + 2 >= stat.length()) return Integer.MIN_VALUE;
        String[] f = stat.substring(close + 2).trim().split("\\s+");
        try {
            return f.length > 16 ? Integer.parseInt(f[16]) : Integer.MIN_VALUE;
        } catch (NumberFormatException e) {
            return Integer.MIN_VALUE;
        }
    }

    /**
     * Short summary of /proc/[pid]/cgroup (0.9.1): the scheduling groups Android uses, e.g. "cpuset /top-app, cpuctl
     * /top-app" (cgroup v1 lines "n:controller:/path"); the unified v2 line ("0::/uid_…/pid_…") is left out because
     * it only records the app's uid and pid. Null if nothing readable.
     */
    public static String cgroupSummary(String cgroup) {
        if (cgroup == null) return null;
        List<String> out = new ArrayList<>();
        for (String l : cgroup.split("\n")) {
            String[] p = l.trim().split(":", 3);
            if (p.length < 3 || p[1].isEmpty() || p[2].isEmpty()) continue;
            if (p[1].contains("cpuset") || p[1].contains("cpu") || p[1].contains("schedtune") || p[1].contains("uclamp")) {
                out.add(p[1] + " " + p[2]);
            }
        }
        return out.isEmpty() ? null : String.join(", ", out);
    }

    /** "write_bytes: N" from /proc/[pid]/io, or -1. */
    public static long ioWriteBytes(String io) {
        if (io == null) return -1;
        for (String l : io.split("\n")) {
            if (l.startsWith("write_bytes:")) {
                try {
                    return Long.parseLong(l.substring(12).trim());
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /** A value in kB from /proc/meminfo ("Dirty:", "Writeback:"), or -1. */
    public static long meminfoKiB(String meminfo, String key) {
        if (meminfo == null) return -1;
        for (String l : meminfo.split("\n")) {
            if (l.startsWith(key + ":")) {
                String[] f = l.substring(key.length() + 1).trim().split("\\s+");
                try {
                    return Long.parseLong(f[0]);
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return -1;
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
