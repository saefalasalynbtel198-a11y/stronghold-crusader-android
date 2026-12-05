package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Game FPS from X damage reports: frame detection, FPS, frame time, average, minimum, 1 % low. */
public class FrameTimelineTest {

    private static FrameTimeline feed(int fps, int seconds) {
        FrameTimeline t = new FrameTimeline(1024, 768);
        double step = 1000.0 / fps;
        for (int i = 0; i < fps * seconds; i++) t.onDamage(1000 + Math.round(i * step), 1024, 768);
        return t;
    }

    @Test
    public void steadyThirtyFps() {
        FrameTimeline t = feed(30, 20);
        FrameTimeline.Stats s = t.stats(t.lastServerMs());
        assertEquals(600, s.totalFrames);
        assertTrue(s.fps == 30 || s.fps == 31);          // 1 s window inclusive of its end
        assertEquals(33.3, s.frameTimeMs, 0.2);
        assertEquals(30, s.avgFps, 0.6);
        assertTrue(s.minFps >= 29 && s.minFps <= 31);
        assertEquals(30, s.low1Fps, 1.0);
        assertEquals(60, s.history.length);
        assertTrue(s.seconds >= 19);
    }

    @Test
    public void sixtyFpsFrameTime() {
        FrameTimeline t = feed(60, 5);
        FrameTimeline.Stats s = t.stats(t.lastServerMs());
        assertEquals(16.7, s.frameTimeMs, 0.2);
        assertTrue(s.fps >= 59 && s.fps <= 61);
    }

    @Test
    public void onePercentLowSeesStutters() {
        FrameTimeline t = new FrameTimeline(1024, 768);
        long ms = 0;
        for (int i = 0; i < 600; i++) {                  // 40 ms frames with a 200 ms hitch every 100 frames
            ms += (i % 100 == 99) ? 200 : 40;
            t.onDamage(ms, 1024, 768);
        }
        FrameTimeline.Stats s = t.stats(ms);
        assertEquals(5.0, s.low1Fps, 0.01);              // worst 1 % (5 intervals) = 200 ms
        assertTrue(s.avgFps < 25 && s.avgFps > 20);
        assertTrue(s.minFps < 25);
    }

    @Test
    public void oneLowNeedsAHundredIntervals() {
        FrameTimeline t = feed(30, 3);                    // 90 frames
        assertEquals(-1, t.stats(t.lastServerMs()).low1Fps, 0);
    }

    @Test
    public void cursorAndSmallUpdatesAreNotFrames() {
        FrameTimeline t = new FrameTimeline(1024, 768);
        for (int i = 0; i < 500; i++) assertFalse(t.onDamage(i * 5, 32, 32));
        assertEquals(0, t.totalFrames());
        assertEquals(500, t.ignoredRects());
        assertEquals(-1, t.stats(2500).fps);              // no game frame yet: N/A, not 0
    }

    @Test
    public void imageInStripsIsOneFrame() {
        FrameTimeline t = new FrameTimeline(1024, 768);
        int frames = 0;
        for (int f = 0; f < 10; f++) {
            for (int strip = 0; strip < 4; strip++) {   // four 1024x192 strips within 2 ms
                if (t.onDamage(f * 100 + strip / 2, 1024, 192)) frames++;
            }
        }
        assertEquals(10, frames);                          // the 3rd and 4th strip belong to the image counted at the 2nd
        FrameTimeline w = new FrameTimeline(1024, 768);
        int whole = 0;
        for (int f = 0; f < 10; f++) {
            if (w.onDamage(f * 100, 1024, 160)) whole++;  // 20 % strips...
            if (w.onDamage(f * 100, 1024, 160)) whole++;  // ...40 % reached: one frame
        }
        assertEquals(10, whole);
    }

    @Test
    public void letterboxedPictureIsAFrame() {
        FrameTimeline t = new FrameTimeline(2616, 1280);  // Device screen, 4:3 game picture 1706x1280 inside
        assertTrue(t.onDamage(0, 1706, 1280));
    }

    @Test
    public void stallDropsCurrentFpsToZeroButKeepsHistory() {
        FrameTimeline t = feed(30, 10);
        long end = t.lastServerMs();
        FrameTimeline.Stats s = t.stats(end + 3000);
        assertEquals(0, s.fps);
        assertEquals(-1, s.frameTimeMs, 0);
        assertEquals(0, s.minFps);
        assertTrue(s.avgFps > 20);
    }

    @Test
    public void serverTimeWrapsAround() {
        FrameTimeline t = new FrameTimeline(1024, 768);
        long start = 0xffffffffL - 500;
        for (int i = 0; i < 60; i++) t.onDamage((start + i * 33L) & 0xffffffffL, 1024, 768);
        FrameTimeline.Stats s = t.stats(t.lastServerMs());
        assertEquals(60, s.totalFrames);
        assertEquals(33.0, s.frameTimeMs, 0.1);
    }

    @Test
    public void windowForgetsOldFrames() {
        FrameTimeline t = feed(30, 10);
        FrameTimeline.Stats s = t.stats(t.lastServerMs() + FrameTimeline.WINDOW_MS + 2000);
        assertEquals(0, s.fps);
        assertEquals(0, s.minFps);
        assertEquals(0, s.avgFps, 0);
        assertEquals(300, s.totalFrames);
    }

    /** 0.9.0: mean/longest/percentile frame times, hitch counts, median FPS, sample count. */
    @Test
    public void frameTimeDistributionAndHitches() {
        FrameTimeline t = new FrameTimeline(1024, 768);
        long ms = 0;
        for (int i = 1; i <= 1000; i++) {              // 20 ms frames; every 200th frame a 180 ms hitch, every 100th a 70 ms one
            ms += i % 200 == 0 ? 180 : i % 100 == 0 ? 70 : 20;
            t.onDamage(ms, 1024, 768);
        }
        FrameTimeline.Stats s = t.stats(ms);
        assertEquals(1000, s.frames);
        assertEquals(180, s.maxFrameTimeMs, 0);
        assertEquals(10, s.spikes50);                  // 5 x 70 ms + 5 x 180 ms
        assertEquals(5, s.spikes100);
        assertEquals(20, s.p95FrameTimeMs, 0);
        assertEquals(70, s.p99FrameTimeMs, 0);         // the 99th percentile of 999 intervals is the 990th smallest
        assertEquals((ms - 20) / 999.0, s.meanFrameTimeMs, 1e-9);
        assertTrue(s.medianFps >= 45 && s.medianFps <= 50);
        assertTrue(s.low1Fps > 5 && s.low1Fps < 10);   // the slowest 1 % (9 intervals): 5 x 180 + 4 x 70 ms
    }

    @Test
    public void percentileNearestRank() {
        long[] v = {10, 20, 30, 40, 50, 60, 70, 80, 90, 100};
        assertEquals(100, FrameTimeline.percentile(v, 99), 0);
        assertEquals(50, FrameTimeline.percentile(v, 50), 0);
        assertEquals(-1, FrameTimeline.percentile(new long[0], 50), 0);
    }

    /** 0.9.1: frame intervals over 100 ms are recorded with their end time and length. */
    @Test
    public void hitchesRecorded() {
        FrameTimeline t = new FrameTimeline(1024, 768);
        long[] at = {1000, 1017, 1034, 1180, 1197, 1630, 1647};   // 146 ms and 433 ms gaps
        for (long ms : at) assertTrue(t.onDamage(ms, 1024, 768));
        assertEquals(1647, t.lastFrameMs());
        java.util.List<long[]> h = t.hitchesSince(0);
        assertEquals(2, h.size());
        assertArrayEquals(new long[] {1180, 146}, h.get(0));
        assertArrayEquals(new long[] {1630, 433}, h.get(1));
        assertEquals(2, t.hitchSequence());
        assertTrue(t.hitchesSince(2).isEmpty());
        assertTrue(t.onDamage(1748, 1024, 768));                 // 101 ms: a hitch too
        assertEquals(1, t.hitchesSince(2).size());
        assertEquals(-1, new FrameTimeline(1024, 768).lastFrameMs());
    }

    @Test
    public void hitchRingKeepsTheNewest() {
        FrameTimeline t = new FrameTimeline(100, 100);
        long ms = 0;
        for (int i = 0; i < FrameTimeline.HITCH_CAPACITY + 10; i++) {
            ms += 200;
            t.onDamage(ms, 100, 100);
        }
        java.util.List<long[]> h = t.hitchesSince(0);
        assertEquals(FrameTimeline.HITCH_CAPACITY, h.size());
        assertEquals(ms, h.get(h.size() - 1)[0]);
    }

    /** 0.9.3: 0.1 % low only with at least 1000 intervals; the mean of the slowest 0.1 %. */
    @Test
    public void lowPointOnePercent() {
        FrameTimeline t = new FrameTimeline(100, 100);
        long ms = 0;
        for (int i = 0; i < 1500; i++) {
            ms += (i == 700) ? 100 : 16;                 // one 100 ms frame among 1499 intervals
            t.onDamage(ms, 100, 100);
        }
        FrameTimeline.Stats st = t.stats(ms);
        assertTrue(st.intervals >= 1000);
        assertEquals(10.0, st.low01Fps, 0.01);           // slowest 0.1 % = 1 interval of 100 ms
        FrameTimeline few = new FrameTimeline(100, 100);
        for (int i = 1; i <= 500; i++) few.onDamage(i * 16L, 100, 100);
        assertEquals(-1, few.stats(8000).low01Fps, 0);
    }
}
