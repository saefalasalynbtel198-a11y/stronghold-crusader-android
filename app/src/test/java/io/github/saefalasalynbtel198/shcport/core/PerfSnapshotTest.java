package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** Overlay text: measured values, N/A for everything unavailable, labels, colour level. */
public class PerfSnapshotTest {

    @Test
    public void nothingMeasuredIsNotAvailable() {
        PerfSnapshot p = new PerfSnapshot();
        String c = String.join("\n", p.compact());
        assertEquals("FPS N/A  N/A ms\nCPU N/A  RAM N/A", c);
        String d = String.join("\n", p.detailed());
        assertFalse(d.matches("(?s).*\\b0 fps.*"));
        for (String l : p.detailed()) assertTrue(l, l.contains("N/A") || l.startsWith("Pipeline") || l.startsWith("Display"));
        assertEquals(PerfSnapshot.Level.NONE, p.level());
    }

    @Test
    public void measuredValues() {
        FrameTimeline t = new FrameTimeline(1024, 768);
        for (int i = 0; i < 300; i++) t.onDamage(i * 40L, 1024, 768);
        PerfSnapshot p = new PerfSnapshot();
        p.frames = t.stats(t.lastServerMs());
        p.cpuPercent = 37.6;
        p.cores = 8;
        p.processes = 6;
        p.ramKiB = 812 * 1024;
        p.peakKiB = 830 * 1024;
        p.trendMbPerMin = 0.2;
        p.refreshHz = 120;
        p.shownPerSecond = 25;
        p.xScreen = "1024x768";
        p.scaling = "Stretch to full screen";
        p.pipeline = "OK";
        p.audio = "OK";
        p.audioStreams = 1;
        p.audioBufferMs = 160;
        p.audioUnderruns = 0;
        p.batteryPercent = 68;
        p.batteryTempC = 34.5;
        p.thermal = "none";
        List<String> c = p.compact();
        assertTrue(c.get(0), c.get(0).startsWith("FPS 2") && c.get(0).contains("40.0 ms"));
        assertEquals("CPU 38%  RAM 812 MB", c.get(1));
        assertEquals(2, c.size());                             // no warnings
        String d = String.join("\n", p.detailed());
        assertTrue(d, d.contains("(frames to display)"));
        assertTrue(d, d.contains("25 new images/s  screen 120 Hz"));
        assertTrue(d, d.contains("38% of 8 cores (game+app, 6 Wine proc)  total N/A"));
        assertTrue(d, d.contains("812 MB  peak 830 MB  steady"));
        assertTrue(d, d.contains("X 1024x768  game N/A  Stretch to full screen"));
        assertTrue(d, d.contains("Audio       OK, 1 stream(s), buffer 160 ms, 0 underruns"));
        assertTrue(d, d.contains("battery 68%  34.5 °C (battery)  thermal none"));
        assertEquals(PerfSnapshot.Level.FAIR, p.level());       // 25 fps
    }

    @Test
    public void warningsInCompactMode() {
        PerfSnapshot p = new PerfSnapshot();
        p.audio = "error: AudioTrack write failed";
        p.audioUnderruns = 3;
        p.thermal = "severe";
        p.throttling = true;
        List<String> c = p.compact();
        assertEquals(3, c.size());
        assertTrue(c.get(2), c.get(2).contains("Audio: error") && c.get(2).contains("Underruns 3") && c.get(2).contains("THERMAL: severe"));
    }

    @Test
    public void fpsUnavailableSaysWhy() {
        PerfSnapshot p = new PerfSnapshot();
        p.fpsUnavailable = "no DAMAGE extension";
        assertTrue(p.detailed().get(0).contains("N/A (no DAMAGE extension)"));
    }

    @Test
    public void levels() {
        assertEquals(PerfSnapshot.Level.GOOD, PerfSnapshot.fpsLevel(30));
        assertEquals(PerfSnapshot.Level.FAIR, PerfSnapshot.fpsLevel(20));
        assertEquals(PerfSnapshot.Level.POOR, PerfSnapshot.fpsLevel(19));
        assertEquals(PerfSnapshot.Level.NONE, PerfSnapshot.fpsLevel(-1));
    }
}
