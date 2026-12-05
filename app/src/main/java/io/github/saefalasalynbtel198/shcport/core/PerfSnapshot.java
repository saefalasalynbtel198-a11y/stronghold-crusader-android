package io.github.saefalasalynbtel198.shcport.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One reading of the Performance overlay's metrics and its text (0.7.0). Every value that is not measurable is
 * negative, NaN or null and is shown as "N/A": nothing is estimated or substituted.
 */
public final class PerfSnapshot {
    public enum Level { GOOD, FAIR, POOR, NONE }

    // game frames (X DAMAGE, see FrameTimeline)
    public FrameTimeline.Stats frames;
    /** Why game FPS is not measurable (no DAMAGE, not connected); null when it is. */
    public String fpsUnavailable;
    // the phone
    public int shownPerSecond = -1;          // new images the app drew on the phone per second
    public float refreshHz = -1;             // the phone's display refresh rate
    // CPU and memory
    public double cpuPercent = -1;           // game + app processes, % of all cores
    public double appCpuPercent = -1;        // 0.9.3: this app's own process alone, % of one core
    public int cores = -1;
    public int processes = -1;               // Wine/Box64 processes
    public double totalCpuPercent = -1;      // whole device, if Android allows reading it
    public long ramKiB = -1, peakKiB = -1;
    public double trendMbPerMin = Double.NaN;
    // display
    public String xScreen;                   // virtual display (Xvfb) size
    public String gameResolution;            // the game's own rendering resolution: not visible to the app
    public String scaling;
    public String pipeline;
    // audio
    public String audio;                     // "OK", "off", "muted", "error …", "waiting for the game"
    public int audioStreams = -1, audioBufferMs = -1, audioUnderruns = -1;
    // device
    public int batteryPercent = -1;
    public double batteryTempC = Double.NaN;
    public String thermal;                   // Android thermal status name, null if not available
    public boolean throttling;
    // 0.9.0 pipeline diagnostics
    public java.util.List<String> topThreads;  // busiest game threads: "name 98% cpu0 [0]"
    public String gameAffinity;              // CPUs the busiest game thread may run on, e.g. "0" or "0-7"
    public boolean pinnedOneCore;
    public String coreFreqs;                 // per cluster: "0-3 1.8/2.0 GHz"
    public double xvfbWriteKiBps = -1, xvfbFaultsPerSec = -1;
    public long dirtyKiB = -1, writebackKiB = -1;
    public double uploadMs = -1;             // app: GPU upload of one new image
    public double overlayCostMs = -1;        // overlay's own CPU, ms per second
    public String experiments;               // "baseline" or the active experiments
    public String benchmark;                 // benchmark log state
    // 0.9.1
    public String gameSched;                 // the game process's nice value and Android scheduling groups
    public String perfHint;                  // performance hint experiment state, null when off
    public String translationCache;          // Box64 translation cache experiment state, null when off

    public static Level fpsLevel(double fps) {
        if (fps < 0) return Level.NONE;
        if (fps >= 30) return Level.GOOD;
        if (fps >= 20) return Level.FAIR;
        return Level.POOR;
    }

    public Level level() { return frames == null ? Level.NONE : fpsLevel(frames.fps); }

    /** Compact: two or three short lines. */
    public List<String> compact() {
        List<String> l = new ArrayList<>();
        l.add("FPS " + fps() + "  " + ms(frames == null ? -1 : frames.frameTimeMs));
        l.add("CPU " + pct(cpuPercent) + "  RAM " + mb(ramKiB));
        String warn = warnings();
        if (!warn.isEmpty()) l.add(warn);
        return l;
    }

    /** Detailed: every metric with its label. */
    public List<String> detailed() {
        List<String> l = new ArrayList<>();
        FrameTimeline.Stats f = frames;
        l.add("Game FPS    " + fps() + (fpsUnavailable != null ? " (" + fpsUnavailable + ")" : "  (frames to display)"));
        l.add("Frame time  " + ms(f == null ? -1 : f.frameTimeMs) + (f != null && f.frames >= 2 ? String.format(Locale.ROOT,
                "  (mean %.1f, p95 %.0f, p99 %.0f, max %.0f)", f.meanFrameTimeMs, f.p95FrameTimeMs, f.p99FrameTimeMs, f.maxFrameTimeMs) : ""));
        l.add("Avg/Med/Min " + num1(f == null ? -1 : f.avgFps) + " / " + num1(f == null ? -1 : f.medianFps) + " / "
                + (f == null || f.minFps < 0 ? "N/A" : String.valueOf(f.minFps))
                + (f != null && f.seconds > 0 ? "  (" + f.seconds + " s, " + f.frames + " frames)" : ""));
        if (f != null && f.frames >= 2) l.add("Hitches     " + f.spikes50 + " over 50 ms, " + f.spikes100 + " over 100 ms (last 60 s)");
        l.add("1% low      " + (f == null || f.low1Fps < 0 ? "N/A" + (f != null && f.totalFrames > 0 ? " (needs 100 frames)" : "") : num1(f.low1Fps))
                + (f != null && f.low01Fps >= 0 ? "  0.1% low " + num1(f.low01Fps) : "")
                + (f != null && f.intervals > 0 ? "  (" + f.intervals + " intervals)" : ""));
        l.add("Shown       " + (shownPerSecond < 0 ? "N/A" : shownPerSecond + " new images/s") + "  screen " + hz(refreshHz));
        l.add("CPU         " + pct(cpuPercent) + (cores > 0 ? " of " + cores + " cores" : "") + " (game+app"
                + (processes >= 0 ? ", " + processes + " Wine proc" : "") + ")  total " + pct(totalCpuPercent)
                + (appCpuPercent >= 0 ? String.format(Locale.ROOT, "  app %.0f%% of 1 core", appCpuPercent) : ""));
        if (topThreads != null && !topThreads.isEmpty()) l.add("Threads     " + String.join("  ", topThreads));
        if (gameAffinity != null) l.add("Game CPUs   allowed " + gameAffinity + (pinnedOneCore ? "  (PINNED TO ONE CORE)" : ""));
        if (coreFreqs != null) l.add("Core MHz    " + coreFreqs);
        if (gameSched != null) l.add("Game sched  " + gameSched);
        l.add("RAM         " + mb(ramKiB) + "  peak " + mb(peakKiB) + "  " + trend());
        l.add("Display     X " + or(xScreen) + "  game " + or(gameResolution) + "  " + or(scaling));
        l.add("Pipeline    " + or(pipeline) + (uploadMs >= 0 ? String.format(Locale.ROOT, ", upload %.1f ms", uploadMs) : ""));
        l.add("Xvfb        storage writes " + (xvfbWriteKiBps < 0 ? "N/A" : String.format(Locale.ROOT, "%.0f KB/s", xvfbWriteKiBps))
                + ", faults " + (xvfbFaultsPerSec < 0 ? "N/A" : String.format(Locale.ROOT, "%.0f/s", xvfbFaultsPerSec))
                + "  dirty " + (dirtyKiB < 0 ? "N/A" : (dirtyKiB / 1024) + " MB") + " writeback " + (writebackKiB < 0 ? "N/A" : (writebackKiB / 1024) + " MB"));
        l.add("Audio       " + or(audio) + (audioStreams >= 0 ? ", " + audioStreams + " stream(s)" : "")
                + (audioBufferMs >= 0 ? ", buffer " + audioBufferMs + " ms" : "")
                + (audioUnderruns >= 0 ? ", " + audioUnderruns + " underruns" : ""));
        l.add("Device      battery " + (batteryPercent < 0 ? "N/A" : batteryPercent + "%") + "  "
                + (Double.isNaN(batteryTempC) ? "N/A" : String.format(Locale.ROOT, "%.1f °C", batteryTempC)) + " (battery)  thermal "
                + or(thermal) + (throttling ? "  THROTTLING" : ""));
        l.add("Overlay     " + (overlayCostMs < 0 ? "cost N/A" : String.format(Locale.ROOT, "cost %.1f ms CPU/s", overlayCostMs))
                + "  experiments " + or(experiments) + (benchmark != null ? "  benchmark " + benchmark : ""));
        if (perfHint != null) l.add("Experiment  " + perfHint);   // performance hint or tear-free presentation state
        if (translationCache != null) l.add("Box64 cache " + translationCache);
        return l;
    }

    private String warnings() {
        StringBuilder b = new StringBuilder();
        if (audio != null && !audio.equals("OK") && !audio.equals("off") && !audio.equals("muted")
                && !audio.startsWith("waiting")) b.append("Audio: ").append(audio).append("  ");
        if (audioUnderruns > 0) b.append("Underruns ").append(audioUnderruns).append("  ");
        if (throttling) b.append("THERMAL: ").append(thermal).append("  ");
        if (pinnedOneCore) b.append("Game on 1 core (").append(gameAffinity).append(")");
        return b.toString().trim();
    }

    private String fps() {
        if (frames == null || frames.fps < 0) return "N/A";
        return String.valueOf(frames.fps);
    }

    static String ms(double v) { return v < 0 ? "N/A ms" : String.format(Locale.ROOT, "%.1f ms", v); }

    static String num1(double v) { return v < 0 ? "N/A" : String.format(Locale.ROOT, "%.1f", v); }

    static String pct(double v) { return v < 0 ? "N/A" : String.format(Locale.ROOT, "%.0f%%", v); }

    static String mb(long kib) { return kib < 0 ? "N/A" : String.format(Locale.ROOT, "%.0f MB", kib / 1024.0); }

    static String hz(float v) { return v <= 0 ? "N/A" : String.format(Locale.ROOT, "%.0f Hz", v); }

    private String trend() {
        if (Double.isNaN(trendMbPerMin)) return "trend N/A";
        if (Math.abs(trendMbPerMin) < 1) return "steady";
        return String.format(Locale.ROOT, "%+.0f MB/min", trendMbPerMin);
    }

    private static String or(String s) { return s == null || s.isEmpty() ? "N/A" : s; }
}
