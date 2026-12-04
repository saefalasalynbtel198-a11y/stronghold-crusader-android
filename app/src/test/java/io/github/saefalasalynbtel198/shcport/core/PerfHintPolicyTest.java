package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Performance hint experiment rules (0.9.1). */
public class PerfHintPolicyTest {

    private static PerfHintPolicy.ThreadLoad t(int tid, double pct) { return new PerfHintPolicy.ThreadLoad(tid, pct); }

    @Test
    public void busiestThreadsThenXvfb() {
        List<PerfHintPolicy.ThreadLoad> l = Arrays.asList(t(11, 29), t(10, 49), t(12, 12), t(13, 0.5), t(14, 1.9));
        // idle threads (under 2 % of a core) are left out; Xvfb is always added last
        assertArrayEquals(new int[] {10, 11, 12, 99}, PerfHintPolicy.chooseThreads(l, 99));
        assertArrayEquals(new int[] {10, 11, 12}, PerfHintPolicy.chooseThreads(l, -1));
        assertArrayEquals(new int[] {99}, PerfHintPolicy.chooseThreads(new ArrayList<>(), 99));
        assertEquals(0, PerfHintPolicy.chooseThreads(new ArrayList<>(), 0).length);
    }

    @Test
    public void atMostSixGameThreads() {
        List<PerfHintPolicy.ThreadLoad> l = new ArrayList<>();
        for (int i = 1; i <= 10; i++) l.add(t(i, 10 + i));
        int[] r = PerfHintPolicy.chooseThreads(l, 50);
        assertEquals(PerfHintPolicy.MAX_THREADS + 1, r.length);
        assertArrayEquals(new int[] {10, 9, 8, 7, 6, 5, 50}, r);
        // Xvfb listed among the game threads is not added twice
        assertEquals(1, PerfHintPolicy.chooseThreads(Arrays.asList(t(50, 30)), 50).length);
    }

    @Test
    public void sameThreadsIgnoresOrder() {
        assertTrue(PerfHintPolicy.sameThreads(new int[] {1, 2, 3}, new int[] {3, 1, 2}));
        assertFalse(PerfHintPolicy.sameThreads(new int[] {1, 2}, new int[] {1, 2, 3}));
        assertFalse(PerfHintPolicy.sameThreads(null, new int[0]));
    }

    @Test
    public void reportedDurations() {
        assertEquals(16_000_000L, PerfHintPolicy.reportNanos(16));
        assertEquals(200_000_000L, PerfHintPolicy.reportNanos(434));   // capped
        assertEquals(200_000_000L, PerfHintPolicy.reportNanos(1000));
        assertEquals(-1, PerfHintPolicy.reportNanos(1001));      // a menu or pause, not a slow frame
        assertEquals(-1, PerfHintPolicy.reportNanos(0));
        assertEquals(-1, PerfHintPolicy.reportNanos(-5));
        assertEquals(16_666_667L, PerfHintPolicy.TARGET_NANOS);
    }

    @Test
    public void thermalGatingWithHysteresis() {
        // active: stays on up to MODERATE (2), stops at SEVERE (3) or worse
        assertTrue(PerfHintPolicy.thermalAllows(true, 0));
        assertTrue(PerfHintPolicy.thermalAllows(true, 2));
        assertFalse(PerfHintPolicy.thermalAllows(true, 3));
        assertFalse(PerfHintPolicy.thermalAllows(true, 6));
        // paused: starts again only at LIGHT (1) or better
        assertFalse(PerfHintPolicy.thermalAllows(false, 2));
        assertTrue(PerfHintPolicy.thermalAllows(false, 1));
        assertTrue(PerfHintPolicy.thermalAllows(false, 0));
        // unknown status (older Android): allowed
        assertTrue(PerfHintPolicy.thermalAllows(false, -1));
    }
}
