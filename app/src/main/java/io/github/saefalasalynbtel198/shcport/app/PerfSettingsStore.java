package io.github.saefalasalynbtel198.shcport.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.Map;

import io.github.saefalasalynbtel198.shcport.core.PerfExperiments;

/** Settings → Performance (0.9.0): experiments (all off by default), the benchmark log, the cache limit (0.9.1); prefs "perf". */
final class PerfSettingsStore {
    private final SharedPreferences prefs;

    PerfSettingsStore(Context c) {
        prefs = c.getSharedPreferences("perf", Context.MODE_PRIVATE);
    }

    PerfExperiments experiments() { return PerfExperiments.fromMap(prefs.getAll()); }

    void save(PerfExperiments p) {
        SharedPreferences.Editor e = prefs.edit();
        for (Map.Entry<String, String> en : p.toMap().entrySet()) e.putString(en.getKey(), en.getValue());
        e.apply();
    }

    boolean benchmark() { return "true".equals(prefs.getString("benchmark", "false")); }

    void setBenchmark(boolean on) { prefs.edit().putString("benchmark", String.valueOf(on)).apply(); }

    void resetExperiments() {
        SharedPreferences.Editor e = prefs.edit();
        for (String k : new PerfExperiments().toMap().keySet()) e.remove(k);
        e.apply();
    }

    static File benchmarkFile(AppPaths p) { return new File(p.logsDir(), "benchmark.csv"); }

    /** 0.9.1: one line per frame interval over 100 ms, written with the benchmark log. */
    static File hitchFile(AppPaths p) { return new File(p.logsDir(), "hitches.csv"); }

    /** 0.9.1: size limit of the Box64 translation cache experiment, MB. */
    int cacheLimitMb() {
        try {
            return io.github.saefalasalynbtel198.shcport.core.TranslationCache.validLimitMb(Integer.parseInt(prefs.getString("cache_limit_mb", "")));
        } catch (NumberFormatException e) {
            return io.github.saefalasalynbtel198.shcport.core.TranslationCache.DEFAULT_LIMIT_MB;
        }
    }

    void setCacheLimitMb(int mb) { prefs.edit().putString("cache_limit_mb", String.valueOf(mb)).apply(); }
}
