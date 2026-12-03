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

    /** 0.9.0: frame-time distribution, hitches, threads, affinity warning, pipeline and overlay cost lines. */
    @Test
    public void diagnosticsLines() {
        FrameTimeline t = new FrameTimeline(1024, 768);
        long ms = 0;
        for (int i = 1; i <= 300; i++) {
            ms += i % 100 == 0 ? 150 : 20;
            t.onDamage(ms, 1024, 768);
        }
        PerfSnapshot p = new PerfSnapshot();
        p.frames = t.stats(ms);
        p.topThreads = java.util.Arrays.asList("Stronghold Cr 99% cpu0", "wine64 12% cpu0");
        p.gameAffinity = "0";
        p.pinnedOneCore = true;
        p.coreFreqs = "0-3 1800/2000  4-6 2400/2800  7 3000/3200";
        p.uploadMs = 1.25;
        p.xvfbWriteKiBps = 12;
        p.overlayCostMs = 2.4;
        p.experiments = "baseline";
        String d = String.join("\n", p.detailed());
        assertTrue(d, d.contains("max 150"));
        assertTrue(d, d.contains("Hitches     3 over 50 ms, 3 over 100 ms"));
        assertTrue(d, d.contains("Threads     Stronghold Cr 99% cpu0  wine64 12% cpu0"));
        assertTrue(d, d.contains("Game CPUs   allowed 0  (PINNED TO ONE CORE)"));
        assertTrue(d, d.contains("Core MHz    0-3 1800/2000"));
        assertTrue(d, d.contains("upload 1.3 ms") || d.contains("upload 1.2 ms"));
        assertTrue(d, d.contains("storage writes 12 KB/s, faults N/A"));
        assertTrue(d, d.contains("cost 2.4 ms CPU/s  experiments baseline"));
        assertTrue(String.join("|", p.compact()).contains("Game on 1 core (0)"));
    }
}
