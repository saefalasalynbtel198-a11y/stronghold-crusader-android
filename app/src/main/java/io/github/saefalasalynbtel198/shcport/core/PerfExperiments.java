package io.github.saefalasalynbtel198.shcport.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings → Performance experiments (0.9.0). Each switch changes exactly one documented setting for the game,
 * applied at the next Start Game; all off = the configuration of 0.8.0 (byte-identical ddraw.ini and environment).
 * Nothing here changes runtime files. Defaults change only after measurements on the phone show a gain.
 */
public final class PerfExperiments {
    public enum X {
        /** cnc-ddraw singlecpu=false: no SetProcessAffinityMask(1), so Wine does not pin the game to CPU 0. */
        ALL_CORES("all-cores", "Let the game use all CPU cores", "cnc-ddraw singlecpu=false (default true pins the game to CPU 0)"),
        /** Box64 BOX64_DYNAREC_CALLRET=1: native call/return optimisation of translated code. */
        CALLRET("callret", "Box64: faster calls (CALLRET=1)", "BOX64_DYNAREC_CALLRET=1 (Box64 0.3.8, documented)"),
        /** Box64 BOX64_DYNAREC_BIGBLOCK=3: larger translation blocks. */
        BIGBLOCK("bigblock3", "Box64: bigger code blocks (BIGBLOCK=3)", "BOX64_DYNAREC_BIGBLOCK=3 (Box64 0.3.8, documented)"),
        /** cnc-ddraw maxfps=0: no frame limiter in cnc-ddraw. */
        NO_LIMITER("no-limiter", "cnc-ddraw: no frame limiter", "cnc-ddraw maxfps=0 (default 60)"),
        /**
         * 0.9.1: Android's performance hint API (PerformanceHintManager, Android 12+) for the game's busiest threads and
         * Xvfb, target 16.7 ms per frame, actual frame times reported; only while the game screen is shown. Changes
         * nothing in the game's configuration or environment.
         */
        PERF_HINT("perf-hint", "Android performance hint (CPU speed for the game)",
                "PerformanceHintManager: target 16.7 ms per frame, actual frame times; stops when paused, closed or hot"),
        /**
         * 0.9.1: Box64 DynaCache (BOX64_DYNACACHE=1, documented in Box64 0.3.8): translated code saved in the app's
         * private storage and reused by later sessions; size limit and Clear in Settings.
         */
        DYNACACHE("dynacache", "Box64 translation cache (DynaCache)",
                "BOX64_DYNACACHE=1 + BOX64_DYNACACHE_FOLDER in app storage (Box64 0.3.8, documented); size limit below"),
        /**
         * 0.9.3: the app copies each finished game frame (X DAMAGE report + 3 ms quiet) and draws only whole frames,
         * instead of reading Xvfb's framebuffer at screen refresh (which can catch half a picture: tearing). App side
         * only: the game's configuration and environment are unchanged.
         */
        FRAME_SYNC("frame-sync", "Tear-free presentation (draw only finished frames)",
                "copies each frame after the X server reports it finished (+3 ms quiet), 3 buffers; no game setting changes");

        public final String key, label, detail;

        X(String key, String label, String detail) {
            this.key = key;
            this.label = label;
            this.detail = detail;
        }
    }

    private final Map<X, Boolean> on = new LinkedHashMap<>();

    public PerfExperiments() {
        for (X x : X.values()) on.put(x, false);
    }

    public boolean isOn(X x) { return on.get(x); }

    public PerfExperiments with(X x, boolean v) {
        PerfExperiments p = copy();
        p.on.put(x, v);
        return p;
    }

    private PerfExperiments copy() {
        PerfExperiments p = new PerfExperiments();
        p.on.putAll(on);
        return p;
    }

    public boolean isBaseline() { return !on.containsValue(true); }

    /** "baseline" or the active experiments, e.g. "all-cores+callret" (benchmark lines, reports). */
    public String key() {
        List<String> k = new ArrayList<>();
        for (X x : X.values()) if (on.get(x)) k.add(x.key);
        return k.isEmpty() ? "baseline" : String.join("+", k);
    }

    /**
     * The game's Wine/Box64 environment with the active experiments (other keys untouched). {@code cacheDir}: folder
     * for the translation cache (required when {@link X#DYNACACHE} is on).
     */
    public void applyEnv(Map<String, String> env, String cacheDir) {
        if (on.get(X.CALLRET)) env.put("BOX64_DYNAREC_CALLRET", "1");
        if (on.get(X.BIGBLOCK)) env.put("BOX64_DYNAREC_BIGBLOCK", "3");
        if (on.get(X.DYNACACHE)) {
            if (cacheDir == null) throw new IllegalArgumentException("translation cache needs a folder");
            env.put("BOX64_DYNACACHE", "1");
            env.put("BOX64_DYNACACHE_FOLDER", cacheDir);
        }
    }

    /** Only {@code x} on, every other experiment off (0.9.1: Settings allow one experiment at a time). */
    public static PerfExperiments only(X x) { return new PerfExperiments().with(x, true); }

    /** Number of experiments switched on. */
    public int count() {
        int n = 0;
        for (boolean b : on.values()) if (b) n++;
        return n;
    }

    /** cnc-ddraw settings with the active experiments. */
    public CncDdrawConfig applyIni(CncDdrawConfig c) {
        if (on.get(X.ALL_CORES)) c.set("singlecpu", "false");
        if (on.get(X.NO_LIMITER)) c.set("maxfps", "0");
        return c;
    }

    public Map<String, String> toMap() {
        Map<String, String> m = new LinkedHashMap<>();
        for (X x : X.values()) m.put("x." + x.key, String.valueOf(on.get(x)));
        return m;
    }

    public static PerfExperiments fromMap(Map<String, ?> m) {
        PerfExperiments p = new PerfExperiments();
        for (X x : X.values()) {
            Object v = m.get("x." + x.key);
            p.on.put(x, v instanceof Boolean ? (Boolean) v : "true".equals(String.valueOf(v)));
        }
        return p;
    }
}
