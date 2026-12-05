package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Performance experiments (0.9.0): baseline identical to 0.8.0; each switch changes exactly one setting. */
public class PerfExperimentsTest {

    static Map<String, String> env(PerfExperiments p) {
        RuntimeLayout rt = new RuntimeLayout(new File("/rt"));
        Map<String, String> e = new LinkedHashMap<>(WineLaunchPlan.build(rt, new File("/p"), new File("/g"), "Stronghold Crusader.exe",
                new File("/t"), 37, java.util.Collections.<String>emptyList()).env);
        p.applyEnv(e, "/data/cache/box64-cache");
        return e;
    }

    static Map<String, String> diff(Map<String, String> a, Map<String, String> b) {
        Map<String, String> d = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : b.entrySet()) if (!e.getValue().equals(a.get(e.getKey()))) d.put(e.getKey(), e.getValue());
        for (String k : a.keySet()) if (!b.containsKey(k)) d.put(k, null);
        return d;
    }

    static String iniDiff(String a, String b) {
        StringBuilder sb = new StringBuilder();
        String[] la = a.split("\r\n"), lb = b.split("\r\n");
        assertEquals(la.length, lb.length);
        for (int i = 0; i < la.length; i++) if (!la[i].equals(lb[i])) sb.append(la[i]).append(" -> ").append(lb[i]);
        return sb.toString();
    }

    @Test
    public void baselineIsUnchanged() {
        PerfExperiments base = new PerfExperiments();
        assertTrue(base.isBaseline());
        assertEquals("baseline", base.key());
        assertEquals(new CncDdrawConfig().toIni(), base.applyIni(new CncDdrawConfig()).toIni());
        assertEquals(new CncDdrawConfig().forScreen(2536, 1280).toIni(),
                base.applyIni(new CncDdrawConfig().forScreen(2536, 1280)).toIni());
        assertTrue(diff(env(new PerfExperiments()), env(base)).isEmpty());
        // the baseline really is singlecpu=true, maxfps=60 and no Box64 tuning (what 0.8.0 runs)
        assertEquals("true", new CncDdrawConfig().get("singlecpu"));
        assertEquals("60", new CncDdrawConfig().get("maxfps"));
        assertFalse(env(base).containsKey("BOX64_DYNAREC_CALLRET"));
        assertFalse(env(base).containsKey("BOX64_DYNAREC_BIGBLOCK"));
        assertFalse(env(base).containsKey("BOX64_DYNACACHE"));
        assertFalse(env(base).containsKey("BOX64_DYNACACHE_FOLDER"));
    }

    /** 0.9.1: the performance hint changes nothing in the game's ini or environment; the cache adds exactly two keys. */
    @Test
    public void newExperimentsChangeOnlyTheirOwnSettings() {
        String base = new CncDdrawConfig().toIni();
        Map<String, String> baseEnv = env(new PerfExperiments());
        PerfExperiments h = PerfExperiments.only(PerfExperiments.X.PERF_HINT);
        assertEquals(base, h.applyIni(new CncDdrawConfig()).toIni());
        assertTrue(diff(baseEnv, env(h)).isEmpty());
        assertEquals("perf-hint", h.key());

        // 0.9.3: tear-free presentation is app side only, like the performance hint
        PerfExperiments fs = PerfExperiments.only(PerfExperiments.X.FRAME_SYNC);
        assertEquals(base, fs.applyIni(new CncDdrawConfig()).toIni());
        assertTrue(diff(baseEnv, env(fs)).isEmpty());
        assertEquals("frame-sync", fs.key());

        PerfExperiments d = PerfExperiments.only(PerfExperiments.X.DYNACACHE);
        assertEquals(base, d.applyIni(new CncDdrawConfig()).toIni());
        assertEquals("{BOX64_DYNACACHE=1, BOX64_DYNACACHE_FOLDER=/data/cache/box64-cache}", diff(baseEnv, env(d)).toString());
        try {
            d.applyEnv(new HashMap<>(), null);
            org.junit.Assert.fail("a cache without a folder must be refused");
        } catch (IllegalArgumentException expected) {
            // Box64 would otherwise write into the home folder
        }
    }

    /** 0.9.1: Settings keep one experiment at a time. */
    @Test
    public void onlyOneAtATime() {
        for (PerfExperiments.X x : PerfExperiments.X.values()) {
            PerfExperiments o = PerfExperiments.only(x);
            assertEquals(1, o.count());
            assertTrue(o.isOn(x));
            assertEquals(x.key, o.key());
        }
        assertEquals(0, new PerfExperiments().count());
    }

    @Test
    public void eachSwitchChangesExactlyOneSetting() {
        String base = new CncDdrawConfig().toIni();
        Map<String, String> baseEnv = env(new PerfExperiments());
        PerfExperiments p = new PerfExperiments();

        PerfExperiments a = p.with(PerfExperiments.X.ALL_CORES, true);
        assertEquals("singlecpu=true -> singlecpu=false", iniDiff(base, a.applyIni(new CncDdrawConfig()).toIni()));
        assertTrue(diff(baseEnv, env(a)).isEmpty());

        PerfExperiments l = p.with(PerfExperiments.X.NO_LIMITER, true);
        assertEquals("maxfps=60 -> maxfps=0", iniDiff(base, l.applyIni(new CncDdrawConfig()).toIni()));
        assertTrue(diff(baseEnv, env(l)).isEmpty());

        PerfExperiments c = p.with(PerfExperiments.X.CALLRET, true);
        assertEquals("{BOX64_DYNAREC_CALLRET=1}", diff(baseEnv, env(c)).toString());
        assertEquals(base, c.applyIni(new CncDdrawConfig()).toIni());

        PerfExperiments b = p.with(PerfExperiments.X.BIGBLOCK, true);
        assertEquals("{BOX64_DYNAREC_BIGBLOCK=3}", diff(baseEnv, env(b)).toString());
        assertEquals(base, b.applyIni(new CncDdrawConfig()).toIni());

        assertFalse(p.isOn(PerfExperiments.X.ALL_CORES));      // with() does not change the original
        assertEquals("all-cores+callret", p.with(PerfExperiments.X.ALL_CORES, true).with(PerfExperiments.X.CALLRET, true).key());
    }

    @Test
    public void roundTrip() {
        PerfExperiments p = new PerfExperiments().with(PerfExperiments.X.BIGBLOCK, true).with(PerfExperiments.X.NO_LIMITER, true);
        PerfExperiments q = PerfExperiments.fromMap(p.toMap());
        assertEquals(p.key(), q.key());
        assertTrue(PerfExperiments.fromMap(new HashMap<>()).isBaseline());
        Map<String, Object> typed = new HashMap<>();
        typed.put("x.all-cores", Boolean.TRUE);
        assertEquals("all-cores", PerfExperiments.fromMap(typed).key());
    }
}
