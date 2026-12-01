package io.github.saefalasalynbtel198.shcport.core;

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
}
