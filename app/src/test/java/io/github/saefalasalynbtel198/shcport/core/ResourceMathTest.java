package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** CPU and memory arithmetic of the overlay, and unavailable values. */
public class ResourceMathTest {

    @Test
    public void cpuOfDevice() {
        // 2 cores busy for 1 s on an 8-core phone (100 ticks/s): 200 ticks -> 25 %
        assertEquals(25.0, ResourceMath.cpuPercentOfDevice(200, 100, 1000, 8), 1e-9);
        assertEquals(100.0, ResourceMath.cpuPercentOfDevice(5000, 100, 1000, 8), 1e-9);   // clamped
        assertEquals(-1, ResourceMath.cpuPercentOfDevice(-1, 100, 1000, 8), 0);
        assertEquals(-1, ResourceMath.cpuPercentOfDevice(10, 100, 0, 8), 0);
    }

    @Test
    public void procStat() {
        long[] a = ResourceMath.parseProcStat("cpu  100 0 100 700 100 0 0 0 0 0");
        long[] b = ResourceMath.parseProcStat("cpu  200 0 200 1400 200 0 0 0 0 0");
        assertEquals(200, a[0]);
        assertEquals(1000, a[1]);
        assertEquals(20.0, ResourceMath.totalCpuPercent(a, b), 1e-9);
        assertNull(ResourceMath.parseProcStat(null));                         // Android denies /proc/stat
        assertNull(ResourceMath.parseProcStat("intr 1 2 3"));
        assertNull(ResourceMath.parseProcStat("cpu x y z w"));
        assertEquals(-1, ResourceMath.totalCpuPercent(null, b), 0);
    }

    @Test
    public void statAndStatm() {
        String stat = "1234 (wine64 (x) y) S 1 2 3 4 5 6 7 8 9 10 111 222 0 0";
        assertEquals(333, ResourceMath.ticksFromStat(stat));
        assertEquals(-1, ResourceMath.ticksFromStat("garbage"));
        assertEquals(-1, ResourceMath.ticksFromStat(null));
        assertEquals(400 * 4, ResourceMath.rssKiBFromStatm("1000 400 50 1 0 300 0", 4096));
        assertEquals(-1, ResourceMath.rssKiBFromStatm("", 4096));
    }

    @Test
    public void memoryTrendAndPeak() {
        ResourceMath.MemoryTrend m = new ResourceMath.MemoryTrend();
        assertEquals(-1, m.currentKiB());
        assertTrue(Double.isNaN(m.trendMbPerMinute()));
        for (int s = 0; s <= 30; s++) m.add(s * 1000L, 500 * 1024 + s * 1024L);   // +1 MB per second
        assertEquals(530 * 1024, m.currentKiB());
        assertEquals(530 * 1024, m.peakKiB());
        assertEquals(60.0, m.trendMbPerMinute(), 0.01);
        m.add(31_000, 100 * 1024);
        assertEquals(530 * 1024, m.peakKiB());
        m.add(32_000, -1);                                // a process gone: ignored, not zero
        assertEquals(100 * 1024, m.currentKiB());
    }
}
